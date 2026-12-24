package app.zhiwei.chatreview

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Build
import android.os.Debug
import android.util.Log
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.zhiwei.chatreview.core.aidraft.EncryptedAiDraftConfigStore
import app.zhiwei.chatreview.core.aidraft.LlmProviderPreset
import app.zhiwei.chatreview.core.dialogue.DialogueParser
import app.zhiwei.chatreview.core.inference.OnnxInferenceEngine
import app.zhiwei.chatreview.core.inference.StructFeatures
import app.zhiwei.chatreview.core.model.AnalysisRecord
import app.zhiwei.chatreview.core.model.ContactProfile
import app.zhiwei.chatreview.core.model.DialogueTurn
import app.zhiwei.chatreview.core.model.GateReason
import app.zhiwei.chatreview.core.model.InferenceOutput
import app.zhiwei.chatreview.core.model.PatternId
import app.zhiwei.chatreview.core.model.RelationTag
import app.zhiwei.chatreview.core.model.Speaker
import app.zhiwei.chatreview.core.ocr.PpOcrV6Engine
import app.zhiwei.chatreview.core.ocr.WechatOcrPipeline
import app.zhiwei.chatreview.core.rules.ConclusionRuleEngine
import app.zhiwei.chatreview.core.share.IncomingSharePayload
import app.zhiwei.chatreview.core.share.ResultShareGifRenderer
import app.zhiwei.chatreview.core.share.ShareIntentExtractor
import app.zhiwei.chatreview.core.share.ShareParseConfidence
import app.zhiwei.chatreview.core.share.TrendShareGifRenderer
import app.zhiwei.chatreview.core.share.TrendShareModelBuilder
import app.zhiwei.chatreview.core.share.WechatShareTextParser
import app.zhiwei.chatreview.core.storage.SqlCipherArchiveRepository
import app.zhiwei.chatreview.feature.settings.AppUpdateManager
import app.zhiwei.chatreview.feature.settings.UpdateLinks
import app.zhiwei.chatreview.feature.settings.UpdatePackageReplacedReceiver
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@RunWith(AndroidJUnit4::class)
class ZhiweiOnDeviceVerificationTest {

    companion object {
        private const val TAG = "ZhiweiM1Verify"
    }

    @Test
    fun verifyMinimalUpdatePermissionsAndNoContacts() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val pkgInfo = ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS)
        val requested = pkgInfo.requestedPermissions?.toList().orEmpty()
        Log.i(TAG, "REQUESTED_PERMISSIONS=$requested")
        assertTrue("Must request INTERNET for manual in-app update", requested.contains("android.permission.INTERNET"))
        assertTrue(
            "Must request REQUEST_INSTALL_PACKAGES for in-app APK install",
            requested.contains("android.permission.REQUEST_INSTALL_PACKAGES"),
        )
        assertFalse("Must NOT request ACCESS_NETWORK_STATE", requested.contains("android.permission.ACCESS_NETWORK_STATE"))
        assertFalse("Must NOT request READ_CONTACTS", requested.contains("android.permission.READ_CONTACTS"))
        assertFalse("Must NOT request READ_EXTERNAL_STORAGE", requested.contains("android.permission.READ_EXTERNAL_STORAGE"))
        assertFalse("Must NOT request READ_MEDIA_IMAGES", requested.contains("android.permission.READ_MEDIA_IMAGES"))
        assertFalse("Must NOT request CAMERA", requested.contains("android.permission.CAMERA"))
        assertFalse("Must NOT request RECORD_AUDIO", requested.contains("android.permission.RECORD_AUDIO"))
        assertFalse("Must NOT request ACCESS_FINE_LOCATION", requested.contains("android.permission.ACCESS_FINE_LOCATION"))
    }

    @Test
    fun verifyInAppUpdateConfigAndFileProviderUri() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(
            "https://github.tbit.xin/x/https://api.github.com/repos/autumn231/zhiwei/releases/latest",
            UpdateLinks.LATEST_RELEASE_MIRROR_API_URL,
        )

        val updatesDir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        val dummyApk = File(updatesDir, "verify_install_probe.apk")
        try {
            dummyApk.writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x00))
            val installIntent = AppUpdateManager.buildInstallIntent(ctx, dummyApk)
            assertEquals(Intent.ACTION_VIEW, installIntent.action)
            assertEquals("application/vnd.android.package-archive", installIntent.type)
            assertTrue(
                "Install intent must grant read URI permission",
                (installIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0,
            )
            val uriStr = installIntent.data?.toString().orEmpty()
            Log.i(TAG, "INAPP_UPDATE_FILEPROVIDER_URI=$uriStr")
            assertTrue(
                "FileProvider URI must point to apk_updates cache path: $uriStr",
                uriStr.startsWith("content://${ctx.packageName}.fileprovider/apk_updates/"),
            )

            val settingsIntent = AppUpdateManager.buildUnknownSourcesSettingsIntent(ctx)
            assertEquals("package:${ctx.packageName}", settingsIntent.data?.toString())
        } finally {
            dummyApk.delete()
        }
    }

    @Test
    fun verifySqlCipherWholeDbEncryptionAndPrivacyGates() {
        runBlocking {
            val ctx = InstrumentationRegistry.getInstrumentation().targetContext
            val repo = SqlCipherArchiveRepository(ctx)
            repo.wipeAllData()

            // 1. Lazy DB creation invariant: no archive action => 0 DB files on disk
            assertFalse("DB must not exist before user archives", repo.hasDatabaseOnDisk())

            val sentinelName = "SENTINEL_CONTACT_XYZ99"
            val sentinelChat = "SENTINEL_SECRET_CHAT_8877"
            val sentinelMemo = "SENTINEL_MEMO_5544"

            val contact = repo.createContact(sentinelName, RelationTag.CRUSH, avatarColorIndex = 0)
            assertTrue("DB must exist after explicit createContact", repo.hasDatabaseOnDisk())

            val turnsJson = DialogueParser.toJson(listOf(DialogueTurn("t1", Speaker.OTHER, sentinelChat)))
            repo.insertRecord(
                AnalysisRecord(
                    id = "rec_sec_1",
                    contactId = contact.id,
                    happenedAtMs = System.currentTimeMillis(),
                    createdAtMs = System.currentTimeMillis(),
                    engagementScore = 68.5f,
                    warmthScore = 54.0f,
                    closingProb = 0.08f,
                    sarcasmProb = 0.04f,
                    gateApplied = false,
                    patternId = PatternId.RESTRAINED_CARE,
                    turnCount = 6,
                    otherTurnCount = 3,
                    isShortDialogue = false,
                    modelVersion = "v5-w4a32-8k",
                    memo = sentinelMemo,
                    dialogueTurnsJson = turnsJson,
                ),
            )

            // 2. Binary plaintext scan on disk .db file: 0 sentinel hits
            val dbBytes = repo.dbFile().readBytes()
            assertTrue("Encrypted DB must be non-empty", dbBytes.size > 4096)
            val rawAscii = String(dbBytes, Charsets.ISO_8859_1)
            val rawUtf8 = String(dbBytes, Charsets.UTF_8)
            assertFalse("Contact name leaked in plaintext DB", rawAscii.contains(sentinelName) || rawUtf8.contains(sentinelName))
            assertFalse("Chat text leaked in plaintext DB", rawAscii.contains(sentinelChat) || rawUtf8.contains(sentinelChat))
            assertFalse("Memo leaked in plaintext DB", rawAscii.contains(sentinelMemo) || rawUtf8.contains(sentinelMemo))
            assertFalse("SQLite plaintext header must not appear", rawAscii.startsWith("SQLite format 3"))

            // 3. Rename preserves old name in aliases
            val renamed = repo.updateContact(contact.id, "NEW_NAME_ABC", RelationTag.PARTNER, emptyList(), null)
            assertTrue("Old display name must become alias", renamed?.aliases?.contains(sentinelName) == true)

            // 4. Delete contact cascades to records with 0 orphans
            repo.deleteContact(contact.id)
            assertTrue(repo.getRecordsForContact(contact.id).isEmpty())
            assertTrue(repo.allRecords.value.isEmpty())

            // 5. Full wipe removes DB file completely
            repo.wipeAllData()
            assertFalse("DB file must be removed after wipeAllData", repo.hasDatabaseOnDisk())
            Log.i(TAG, "SQLCIPHER_PRIVACY_GATE=PASSED dbBytes=${dbBytes.size}")
        }
    }

    @Test
    fun verifyHistorySelectiveDeleteAndUpdateApkImmediateCleanupOnArm64() {
        runBlocking {
            val ctx = InstrumentationRegistry.getInstrumentation().targetContext
            val repo = SqlCipherArchiveRepository(ctx)
            repo.wipeAllData()

            val now = System.currentTimeMillis()
            val c1 = repo.createContact("林夏", RelationTag.CRUSH, avatarColorIndex = 0)
            val c2 = repo.createContact("陈叙", RelationTag.FRIEND, avatarColorIndex = 1)
            val c3 = repo.createContact("周明远", RelationTag.DATING, avatarColorIndex = 2)

            fun mkRec(id: String, cid: String, score: Float) = AnalysisRecord(
                id = id,
                contactId = cid,
                happenedAtMs = now,
                createdAtMs = now,
                engagementScore = score,
                warmthScore = 56f,
                closingProb = 0.08f,
                sarcasmProb = 0.04f,
                gateApplied = false,
                patternId = PatternId.POSITIVE_MOMENTUM,
                turnCount = 6,
                otherTurnCount = 3,
                isShortDialogue = false,
                modelVersion = "v5-w4a32-8k",
            )

            repo.insertRecord(mkRec("r1", c1.id, 62f))
            repo.insertRecord(mkRec("r2", c1.id, 70f))
            repo.insertRecord(mkRec("r3", c2.id, 55f))
            repo.insertRecord(mkRec("r4", c2.id, 60f))
            repo.insertRecord(mkRec("r5", c3.id, 44f))
            assertEquals(5, repo.allRecords.value.size)

            // 1. Single-record delete removes only the targeted record
            repo.deleteRecord("r1")
            assertEquals(listOf("r2"), repo.getRecordsForContact(c1.id).map { it.id })
            assertEquals(4, repo.allRecords.value.size)

            // 2. Delete all records for a contact while preserving contact profile
            val clearedCount = repo.deleteRecordsForContact(c2.id)
            assertEquals(2, clearedCount)
            assertTrue(repo.getRecordsForContact(c2.id).isEmpty())
            assertTrue("Contact profile c2 must remain after clearing records", repo.getContactById(c2.id) != null)
            assertEquals(2, repo.allRecords.value.size)

            // 3. Delete contact profile cascades its records without affecting remaining contacts
            repo.deleteContact(c3.id)
            assertTrue(repo.getContactById(c3.id) == null)
            assertTrue(repo.getRecordsForContact(c3.id).isEmpty())
            assertEquals(listOf("r2"), repo.allRecords.value.map { it.id })

            // 4. One-click wipe-all still removes DB file completely
            repo.wipeAllData()
            assertFalse("DB file must be removed after wipeAllData", repo.hasDatabaseOnDisk())

            // 5. Verify UpdatePackageReplacedReceiver manifest registration (non-exported) & immediate APK cleanup
            val pm = ctx.packageManager
            val receiverInfo = pm.getReceiverInfo(
                ComponentName(ctx, UpdatePackageReplacedReceiver::class.java),
                0,
            )
            assertFalse("UpdatePackageReplacedReceiver must not be exported", receiverInfo.exported)
            val resolved = pm.queryBroadcastReceivers(
                Intent(Intent.ACTION_MY_PACKAGE_REPLACED).setPackage(ctx.packageName),
                0,
            )
            assertTrue(
                "MY_PACKAGE_REPLACED must resolve to UpdatePackageReplacedReceiver",
                resolved.any { it.activityInfo.name == UpdatePackageReplacedReceiver::class.java.name },
            )

            val updatesDir = File(ctx.cacheDir, "updates").apply { mkdirs() }
            val probeApk = File(updatesDir, "zhiwei-v1.2.2-probe.apk").apply {
                writeBytes(ByteArray(4096) { 0x50 })
            }
            val probePart = File(updatesDir, "zhiwei-v1.2.2-probe.apk.part").apply {
                writeBytes(ByteArray(512) { 0x4B })
            }
            try {
                UpdatePackageReplacedReceiver().onReceive(ctx, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
                assertFalse("Probe APK must be deleted immediately by receiver", probeApk.exists())
                assertFalse("Probe .part must be deleted immediately by receiver", probePart.exists())

                val probeApk2 = File(updatesDir, "zhiwei-v1.2.2-probe2.apk").apply {
                    writeBytes(ByteArray(2048) { 0x33 })
                }
                val mgr = AppUpdateManager.createDefault(ctx)
                val cleanupRes = mgr.cleanupAfterInstall(
                    apkFile = probeApk2,
                    targetVersionName = "1.2.2",
                    installedVersionName = "1.2.1",
                    installSucceeded = true,
                )
                assertEquals(1, cleanupRes.deletedFiles)
                assertEquals(2048L, cleanupRes.freedBytes)
                assertFalse("Probe APK2 must be deleted immediately on install success", probeApk2.exists())
            } finally {
                probeApk.delete()
                probePart.delete()
            }

            Log.i(TAG, "V122_CLEANUP_GATE=PASSED singleDelete=ok contactClear=2 contactDelete=ok wipeAll=ok apkCleanup=ok")
        }
    }

    @Test
    fun verifyUpdateApkCancelPreserveAndInstalledVersionCleanupOnArm64() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val updatesDir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        val mgr = AppUpdateManager.createDefault(ctx)
        mgr.cleanupCachedApks()

        val probeApk = File(updatesDir, "zhiwei-v1.2.3-cancel-probe.apk").apply {
            writeBytes(ByteArray(3072) { 0x5A })
        }
        val probePart = File(updatesDir, "zhiwei-v1.2.3-cancel-probe.apk.part").apply {
            writeBytes(ByteArray(512) { 0x2B })
        }
        val unrelatedFile = File(updatesDir, "keep-note.txt").apply {
            writeText("keep")
        }
        val probeIntentApk = File(updatesDir, "zhiwei-v1.2.3-intent-probe.apk")

        try {
            // 1. User cancels install (target 1.2.3 > installed 1.2.2, installSucceeded=false) -> preserve cached APK & .part
            val cancelRes = mgr.cleanupAfterInstall(
                apkFile = probeApk,
                targetVersionName = "1.2.3",
                installedVersionName = "1.2.2",
                installSucceeded = false,
            )
            assertEquals("Cancel install must not delete any files", 0, cancelRes.deletedFiles)
            assertEquals("Cancel install must not free any bytes", 0L, cancelRes.freedBytes)
            assertTrue("Cached APK must be preserved on install cancel", probeApk.exists())
            assertTrue("Cached .part must be preserved on install cancel", probePart.exists())
            assertTrue("Unrelated file must be preserved on install cancel", unrelatedFile.exists())

            // 2. Unrelated broadcast action must not delete cached APK
            UpdatePackageReplacedReceiver().onReceive(ctx, Intent(Intent.ACTION_BOOT_COMPLETED))
            assertTrue("Cached APK must remain after unrelated broadcast", probeApk.exists())
            assertTrue("Cached .part must remain after unrelated broadcast", probePart.exists())

            // 3. Installed version already >= targetVersion -> immediate cleanup even when installSucceeded=false
            val sameVerRes = mgr.cleanupAfterInstall(
                apkFile = probeApk,
                targetVersionName = "1.2.2",
                installedVersionName = "1.2.2",
                installSucceeded = false,
            )
            assertEquals(2, sameVerRes.deletedFiles)
            assertEquals(3584L, sameVerRes.freedBytes)
            assertFalse("Cached APK must be deleted when installed >= target", probeApk.exists())
            assertFalse("Cached .part must be deleted when installed >= target", probePart.exists())
            assertTrue("Unrelated file must never be deleted by APK cleanup", unrelatedFile.exists())

            // 4. Verify StartActivityForResult install intent contract (no NEW_TASK) & lastUpdateTime probe
            probeIntentApk.writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x00))
            val forResultIntent = AppUpdateManager.buildInstallIntent(
                context = ctx,
                apkFile = probeIntentApk,
                addNewTaskFlag = false,
            )
            assertEquals(0, forResultIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
            assertTrue(
                "For-result install intent must grant read URI permission",
                (forResultIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0,
            )
            val lastUpdateTime = AppUpdateManager.readInstalledPackageLastUpdateTime(ctx)
            assertTrue("Installed package lastUpdateTime must be positive", lastUpdateTime > 0L)

            Log.i(
                TAG,
                "V122_CANCEL_PRESERVE_GATE=PASSED cancelPreserved=ok unrelatedBroadcastIgnored=ok sameVersionCleaned=${sameVerRes.deletedFiles} lastUpdateTime=$lastUpdateTime",
            )
        } finally {
            probeApk.delete()
            probePart.delete()
            unrelatedFile.delete()
            probeIntentApk.delete()
        }
    }

    @Test
    fun verifyAiKeyVaultEncryptionAndAnimatedGifExportOnArm64() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext

        // 1. Real AndroidKeyStore AES-256-GCM encryption for BYOK LLM API key
        val aiStore = EncryptedAiDraftConfigStore(ctx)
        aiStore.wipeAll()
        assertFalse("AI draft must default OFF", aiStore.config.value.enabled)
        assertFalse("No API key before user input", aiStore.config.value.hasApiKey)

        val sentinelKey = "sk-arm64-ondevice-sentinel-77339911"
        aiStore.saveProviderConfig(
            preset = LlmProviderPreset.DEEPSEEK,
            baseUrl = LlmProviderPreset.DEEPSEEK.defaultBaseUrl,
            modelName = LlmProviderPreset.DEEPSEEK.defaultModel,
            newApiKey = sentinelKey,
        )
        assertTrue(aiStore.config.value.hasApiKey)
        assertEquals(sentinelKey, aiStore.readDecryptedApiKey())

        // Scan raw shared_prefs XML on disk to confirm zero plaintext leakage
        val sharedPrefsDir = File(ctx.applicationInfo.dataDir, "shared_prefs")
        val vaultXml = File(sharedPrefsDir, "${EncryptedAiDraftConfigStore.VAULT_PREFS_NAME}.xml")
        if (vaultXml.exists()) {
            val rawXml = vaultXml.readText(Charsets.UTF_8)
            assertFalse("Plaintext LLM API key leaked in vault XML!", rawXml.contains(sentinelKey))
        }
        aiStore.wipeAll()
        assertFalse(aiStore.config.value.hasApiKey)

        // 2. Animated GIF export for both Trend and Result cards + FileProvider + ImageDecoder check
        val now = System.currentTimeMillis()
        val contact = ContactProfile(
            id = "c_gif",
            displayName = "林夏",
            aliases = emptyList(),
            relationTag = RelationTag.CRUSH,
            avatarColorIndex = 0,
            createdAtMs = now - 86_400_000L * 10,
            updatedAtMs = now,
        )
        val records = listOf(
            AnalysisRecord("g1", "c_gif", now - 86_400_000L * 8, now, 52f, 54f, 0.12f, 0.04f, false, PatternId.POLITE_STEADY, 6, 3, false, "v5-w4a32-8k"),
            AnalysisRecord("g2", "c_gif", now - 86_400_000L * 4, now, 64f, 56f, 0.08f, 0.04f, false, PatternId.POSITIVE_MOMENTUM, 8, 4, false, "v5-w4a32-8k"),
            AnalysisRecord("g3", "c_gif", now, now, 72f, 62f, 0.06f, 0.03f, false, PatternId.POSITIVE_MOMENTUM, 10, 5, false, "v5-w4a32-8k"),
        )
        val trendModel = TrendShareModelBuilder.build(contact, records)
        val t0 = System.nanoTime()
        val trendUri = TrendShareGifRenderer.exportToShareUri(ctx, trendModel, hideRealName = true, useRelativeDays = true)
        val trendMs = (System.nanoTime() - t0) / 1e6
        assertTrue(
            "Trend GIF URI must use share_exports FileProvider: $trendUri",
            trendUri.toString().startsWith("content://${ctx.packageName}.fileprovider/share_exports/"),
        )
        val trendFile = File(ctx.cacheDir, "share").listFiles()?.firstOrNull { it.name.endsWith(".gif") }
        assertTrue("Trend GIF file must exist", trendFile != null && trendFile.length() > 10_000L)
        assertEquals("GIF89a", String(trendFile!!.readBytes(), 0, 6, Charsets.US_ASCII))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(trendFile))
            assertTrue("Trend GIF must decode as AnimatedImageDrawable", drawable is AnimatedImageDrawable)
            assertEquals(TrendShareGifRenderer.WIDTH, drawable.intrinsicWidth)
            assertEquals(TrendShareGifRenderer.HEIGHT, drawable.intrinsicHeight)
        }
        val trendBytes = trendFile.length()

        val sampleOut = InferenceOutput(68.2f, 53.0f, 0.09f, 0.05f, 68.2f, GateReason.NONE, 8, 4, 142, 48.0, "v5-w4a32-8k")
        val sampleConclusion = ConclusionRuleEngine.evaluate(sampleOut)
        val t1 = System.nanoTime()
        val resultUri = ResultShareGifRenderer.exportToShareUri(ctx, sampleOut, sampleConclusion)
        val resultMs = (System.nanoTime() - t1) / 1e6
        assertTrue(
            "Result GIF URI must use share_exports FileProvider: $resultUri",
            resultUri.toString().startsWith("content://${ctx.packageName}.fileprovider/share_exports/"),
        )
        val resultFile = File(ctx.cacheDir, "share").listFiles()?.firstOrNull { it.name.endsWith(".gif") }
        assertTrue("Result GIF file must exist", resultFile != null && resultFile.length() > 10_000L)
        assertEquals("GIF89a", String(resultFile!!.readBytes(), 0, 6, Charsets.US_ASCII))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(resultFile))
            assertTrue("Result GIF must decode as AnimatedImageDrawable", drawable is AnimatedImageDrawable)
            assertEquals(ResultShareGifRenderer.WIDTH, drawable.intrinsicWidth)
            assertEquals(ResultShareGifRenderer.HEIGHT, drawable.intrinsicHeight)
        }
        val resultBytes = resultFile.length()
        resultFile.delete()

        Log.i(
            TAG,
            String.format(
                Locale.US,
                "V11_GATE=PASSED keyVaultEncrypted=true trendGif=%dB(%.1fms) resultGif=%dB(%.1fms)",
                trendBytes,
                trendMs,
                resultBytes,
                resultMs,
            ),
        )
    }

    @Test
    fun verifyWechatTextShareIntentFilterAndParsingEndToEndOnArm64() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val pm = ctx.packageManager

        // 1. Verify ACTION_SEND & ACTION_SEND_MULTIPLE text/* intent filters resolve to MainActivity
        val sendText = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            `package` = ctx.packageName
        }
        val sendMultiText = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "text/plain"
            `package` = ctx.packageName
        }
        val sendImage = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            `package` = ctx.packageName
        }
        assertTrue(
            "ACTION_SEND text/plain must resolve to MainActivity",
            pm.queryIntentActivities(sendText, PackageManager.MATCH_DEFAULT_ONLY)
                .any { it.activityInfo.name.endsWith("MainActivity") },
        )
        assertTrue(
            "ACTION_SEND_MULTIPLE text/plain must resolve to MainActivity",
            pm.queryIntentActivities(sendMultiText, PackageManager.MATCH_DEFAULT_ONLY)
                .any { it.activityInfo.name.endsWith("MainActivity") },
        )
        assertTrue(
            "ACTION_SEND image/* must remain intact",
            pm.queryIntentActivities(sendImage, PackageManager.MATCH_DEFAULT_ONLY)
                .any { it.activityInfo.name.endsWith("MainActivity") },
        )

        // 2. End-to-end WeChat merged-forward parse -> self speaker mapping -> ONNX W4 scoring -> ConclusionRuleEngine
        val forwarded = """
            林夏和阿明的聊天记录
            —————  2026-12-22  —————

            林夏  20:15
            刚开完会，手机一直静音

            阿明  20:16
            没事，你先喘口气，晚饭吃了吗？

            林夏  20:18
            还没，一会儿楼下买点。周末那个插画展还开吗？

            阿明  20:19
            开的，想去的话我提前帮你预约，下午三点左右方便吗？

            林夏  20:20
            好呀，三点半挺合适，晚点我也找找附近安静点的地方吃饭
        """.trimIndent()

        val parsed = WechatShareTextParser.parse(forwarded)
        assertEquals(ShareParseConfidence.AMBIGUOUS, parsed.confidence)
        assertEquals(listOf("林夏", "阿明"), parsed.detectedSpeakers)
        assertEquals(5, parsed.turns.size)

        val (resolvedTurns, inferredHeader) = WechatShareTextParser.assignSelfSpeaker(
            turns = parsed.turns,
            selfSpeakerName = "阿明",
            currentHeaderTitle = parsed.detectedHeaderTitle,
            isLikelyGroupChat = parsed.isLikelyGroupChat,
        )
        assertEquals("林夏", inferredHeader)
        assertTrue(resolvedTurns.none { it.needsConfirmation || it.speaker == Speaker.UNKNOWN })

        val engine = OnnxInferenceEngine(ctx)
        try {
            val out = engine.infer(resolvedTurns)
            val conclusion = ConclusionRuleEngine.evaluate(out, resolvedTurns)
            assertTrue("Score must be finite in [0, 100], got ${out.engagementScore}", out.engagementScore in 0f..100f)
            assertEquals(5, out.turnCount)
            assertEquals(3, out.otherTurnCount)
            assertTrue("Conclusion headline must not be blank", conclusion.headline.isNotBlank())

            // 3. Degraded fallback check
            val degraded = WechatShareTextParser.parse("今天开会挺久\n晚点再聊\n好的早点休息")
            assertEquals(ShareParseConfidence.DEGRADED, degraded.confidence)
            assertEquals(3, degraded.turns.size)
            assertTrue(degraded.turns.all { it.speaker == Speaker.UNKNOWN && it.needsConfirmation })

            Log.i(
                TAG,
                String.format(
                    Locale.US,
                    "V12_SHARE_GATE=PASSED resolvedHeader=%s turns=%d score=%.2f pattern=%s degradedTurns=%d",
                    inferredHeader,
                    resolvedTurns.size,
                    out.engagementScore,
                    conclusion.pattern.name,
                    degraded.turns.size,
                ),
            )
        } finally {
            engine.close()
        }
    }

    @Test
    fun verifyWechatNativeZipShareEndToEndScoringOnArm64() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val pm = ctx.packageManager

        // 1. Verify ACTION_SEND & ACTION_SEND_MULTIPLE resolve application/zip & application/octet-stream
        for (action in listOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) {
            for (mime in listOf("application/zip", "application/octet-stream", "text/plain")) {
                val queryIntent = Intent(action).apply {
                    type = mime
                    `package` = ctx.packageName
                }
                assertTrue(
                    "MainActivity must resolve $action $mime",
                    pm.queryIntentActivities(queryIntent, PackageManager.MATCH_DEFAULT_ONLY)
                        .any { it.activityInfo.name.endsWith("MainActivity") },
                )
            }
        }

        // 2. Synthesize WeChat native forwarded ZIP with GBK filenames, media attachments & [图片] placeholder
        val nativeTxt = """
            ·林夏
            2026年12月22日 20:15
            刚开完会，手机一直静音

            ·阿明
            2026年12月22日 20:16
            没事，你先喘口气，晚饭吃了吗？

            ·林夏
            2026年12月22日 20:17
            [图片] 现场照片_01.jpg

            ·林夏
            2026年12月22日 20:18
            还没，一会儿楼下买点。周末那个插画展还开吗？

            ·阿明
            2026年12月22日 20:19
            开的，想去的话我提前帮你预约，下午三点左右方便吗？

            ·林夏
            2026年12月22日 20:20
            好呀，三点半挺合适，晚点我也找找附近安静点的地方吃饭
        """.trimIndent()

        val shareDir = File(ctx.cacheDir, "share").apply { mkdirs() }
        val syntheticZipFile = File(shareDir, "wechat_native_gbk_verify.zip")
        try {
            val gbk = Charset.forName("GBK")
            syntheticZipFile.outputStream().use { fos ->
                ZipOutputStream(fos, gbk).use { zos ->
                    zos.putNextEntry(ZipEntry("林夏和阿明的聊天记录.txt"))
                    zos.write(nativeTxt.toByteArray(StandardCharsets.UTF_8))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("附件/现场照片_01.jpg"))
                    zos.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("语音_01.amr"))
                    zos.write("#!AMR\nfake-audio".toByteArray(StandardCharsets.US_ASCII))
                    zos.closeEntry()
                }
            }

            val contentUri = FileProvider.getUriForFile(
                ctx,
                "${ctx.packageName}.fileprovider",
                syntheticZipFile,
            )

            // 3. Extract via ShareIntentExtractor (application/zip & application/octet-stream)
            val zipIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, contentUri)
            }
            val payload = ShareIntentExtractor.extract(ctx, zipIntent) as IncomingSharePayload.Text
            assertTrue("Must recognize WeChat ZIP payload", payload.isFromWechatZip)
            assertEquals(2, payload.ignoredAttachmentCount)
            assertEquals("林夏和阿明的聊天记录", payload.subject)

            val octetIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/octet-stream"
                putExtra(Intent.EXTRA_STREAM, contentUri)
            }
            val octetPayload = ShareIntentExtractor.extract(ctx, octetIntent) as IncomingSharePayload.Text
            assertTrue(octetPayload.isFromWechatZip)
            assertEquals(payload.text, octetPayload.text)

            // 4. Parse native TXT -> confirm self speaker pick required -> assign "阿明" as ME
            val parsed = WechatShareTextParser.parse(payload.text, payload.subject)
            assertEquals(ShareParseConfidence.AMBIGUOUS, parsed.confidence)
            assertTrue("Native WeChat ZIP TXT must require user self-speaker confirmation", parsed.needsSpeakerRolePick)
            assertEquals(listOf("林夏", "阿明"), parsed.detectedSpeakers)
            assertEquals(6, parsed.turns.size)
            assertTrue(parsed.turns[2].isImagePlaceholder)
            assertEquals("[图片]", parsed.turns[2].text)

            val (resolvedTurns, inferredHeader) = WechatShareTextParser.assignSelfSpeaker(
                turns = parsed.turns,
                selfSpeakerName = "阿明",
                currentHeaderTitle = parsed.detectedHeaderTitle,
                isLikelyGroupChat = parsed.isLikelyGroupChat,
            )
            assertEquals("林夏", inferredHeader)
            assertTrue(resolvedTurns.none { it.needsConfirmation || it.speaker == Speaker.UNKNOWN })

            // 5. Run end-to-end ARM64 W4A32 ONNX inference + 9-tier conclusion rule engine
            val engine = OnnxInferenceEngine(ctx)
            try {
                val out = engine.infer(resolvedTurns)
                val conclusion = ConclusionRuleEngine.evaluate(out, resolvedTurns)
                assertTrue("Score must be in [0, 100], got ${out.engagementScore}", out.engagementScore in 0f..100f)
                assertEquals(6, out.turnCount)
                assertEquals(4, out.otherTurnCount)
                assertTrue("Conclusion headline must not be blank", conclusion.headline.isNotBlank())

                Log.i(
                    TAG,
                    String.format(
                        Locale.US,
                        "V121_ZIP_SHARE_GATE=PASSED subject=%s ignored=%d header=%s turns=%d score=%.2f pattern=%s",
                        payload.subject,
                        payload.ignoredAttachmentCount,
                        inferredHeader,
                        resolvedTurns.size,
                        out.engagementScore,
                        conclusion.pattern.name,
                    ),
                )
            } finally {
                engine.close()
            }
        } finally {
            syntheticZipFile.delete()
        }
    }

    @Test
    fun verifyFull464W4ParityOnArm64() {
        val appCtx = InstrumentationRegistry.getInstrumentation().targetContext
        val testCtx = InstrumentationRegistry.getInstrumentation().context

        val cachedModel = File(appCtx.filesDir, OnnxInferenceEngine.MODEL_ASSET)
        if (cachedModel.exists()) cachedModel.delete()

        val engine = OnnxInferenceEngine(appCtx)
        try {
            val fixtureBytes = testCtx.assets.open("eval464_w4_fixture.json").use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16384)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
            val cases = JSONObject(String(fixtureBytes, StandardCharsets.UTF_8)).getJSONArray("cases")
            assertEquals(464, cases.length())

            var tokMis = 0
            var tierMis = 0
            var maxScoreDiff = 0.0
            var maxWarmDiff = 0.0
            var maxCloseDiff = 0.0
            var maxSarcDiff = 0.0
            var sumScoreDiff = 0.0

            val t0 = System.nanoTime()
            for (i in 0 until cases.length()) {
                val c = cases.getJSONObject(i)
                val turnsArr = c.getJSONArray("turns")
                val turns = List(turnsArr.length()) { j ->
                    val t = turnsArr.getJSONObject(j)
                    DialogueTurn("$i-$j", Speaker.fromCode(t.getString("s")), t.getString("t"))
                }
                val enc = engine.encode(turns)
                val expIds = c.getJSONArray("ids")
                if (enc.inputIds.size != expIds.length() ||
                    (0 until expIds.length()).any { enc.inputIds[it] != expIds.getLong(it) }
                ) {
                    tokMis++
                }
                val sf = StructFeatures.extract(turns)
                val otherCount = turns.count { it.speaker != Speaker.ME }
                val res = engine.inferEncoded(enc, sf, turns.size, otherCount)

                val sd = abs(res.engagementScore - c.getDouble("score"))
                val wd = abs(res.warmthScore - c.getDouble("warmth"))
                val cd = abs(res.closingProb - c.getDouble("closing"))
                val xd = abs(res.sarcasmProb - c.getDouble("sarcasm"))
                sumScoreDiff += sd
                if (sd > maxScoreDiff) maxScoreDiff = sd
                if (wd > maxWarmDiff) maxWarmDiff = wd
                if (cd > maxCloseDiff) maxCloseDiff = cd
                if (xd > maxSarcDiff) maxSarcDiff = xd
                if (res.tier != c.getInt("tier")) tierMis++
            }
            val elapsedSec = (System.nanoTime() - t0) / 1e9
            val mae = sumScoreDiff / 464.0
            val mi = Debug.MemoryInfo()
            Debug.getMemoryInfo(mi)

            val summary = String.format(
                Locale.US,
                "DEVICE=%s %s SDK=%d COLD_MS=%.1f 464_SEC=%.2f TOK_MIS=%d TIER_MIS=%d MAE=%.6f MAX=%.6f WARM_MAX=%.6f CLOSE_MAX=%.6f SARC_MAX=%.6f TOTAL_PSS=%.1fMiB NATIVE_PSS=%.1fMiB",
                Build.MANUFACTURER,
                Build.MODEL,
                Build.VERSION.SDK_INT,
                engine.totalInitMs,
                elapsedSec,
                tokMis,
                tierMis,
                mae,
                maxScoreDiff,
                maxWarmDiff,
                maxCloseDiff,
                maxSarcDiff,
                mi.totalPss / 1024.0,
                mi.nativePss / 1024.0,
            )
            Log.i(TAG, "PARITY_464_SUMMARY=$summary")

            assertEquals("Token mismatches must be 0", 0, tokMis)
            assertEquals("Tier mismatches must be 0", 0, tierMis)
            assertTrue("MAE <= 0.10 failed: $mae", mae <= 0.10)
            assertTrue("Max score diff <= 0.50 failed: $maxScoreDiff", maxScoreDiff <= 0.50)
            assertTrue("Max warmth diff <= 0.50 failed: $maxWarmDiff", maxWarmDiff <= 0.50)
            assertTrue("Max closing diff <= 0.005 failed: $maxCloseDiff", maxCloseDiff <= 0.005)
            assertTrue("Max sarcasm diff <= 0.005 failed: $maxSarcDiff", maxSarcDiff <= 0.005)
        } finally {
            engine.close()
        }
    }

    @Test
    fun verifyPpOcrV6AndBubbleAnchorSegmentationOnArm64() {
        runBlocking {
            val appCtx = InstrumentationRegistry.getInstrumentation().targetContext
            val pipeline = WechatOcrPipeline(appCtx)

            // Cold-start timing + warmup
            val ocrEngine = PpOcrV6Engine(appCtx)
            try {
                Log.i(TAG, String.format(Locale.US, "PPOCR_SESSION_INIT_MS=%.1f", ocrEngine.sessionInitMs))

                var totalChars = 0
                var totalEdits = 0
                var totalExpectedBubbles = 0
                var totalMatchedBubbles = 0
                var totalPipeArtifacts = 0
                val sampleTimesMs = mutableListOf<Double>()

                // Five synthetic stress samples covering dark/light, multi-line right-green short
                // tail lines, low-contrast JPEG compression, 2px borders, leading "一", and image bubble
                val samples = buildSyntheticBenchmarkSamples()
                // Warmup pass on first synthetic sample
                pipeline.recognizeBitmapWithEngine(samples.first().bitmap, ocrEngine)

                try {
                    for (sample in samples) {
                        val t0 = System.nanoTime()
                        val res = pipeline.recognizeBitmapWithEngine(sample.bitmap, ocrEngine)
                        val ms = (System.nanoTime() - t0) / 1e6
                        sampleTimesMs.add(ms)

                        val summary = res.turns.joinToString(" | ") { "${it.speaker.label}:${it.text}" }
                        var sampleEdits = editDistance(sample.expectedHeader, res.detectedHeaderTitle.orEmpty())
                        var sampleChars = sample.expectedHeader.length
                        var matched = 0

                        val maxCount = max(sample.expectedTurns.size, res.turns.size)
                        for (i in 0 until min(sample.expectedTurns.size, res.turns.size)) {
                            val (expSpeaker, expText) = sample.expectedTurns[i]
                            val act = res.turns[i]
                            if (act.text.contains('|')) totalPipeArtifacts++
                            if (expText == "[图片]") {
                                if (act.isImagePlaceholder && act.speaker == expSpeaker) matched++
                            } else {
                                sampleChars += expText.length
                                val ed = editDistance(expText, act.text)
                                sampleEdits += ed
                                val sim = 1.0 - ed.toDouble() / max(1, max(expText.length, act.text.length)).toDouble()
                                if (!act.isImagePlaceholder && act.speaker == expSpeaker && sim >= 0.85) {
                                    matched++
                                }
                            }
                        }

                        totalChars += sampleChars
                        totalEdits += sampleEdits
                        totalExpectedBubbles += maxCount
                        totalMatchedBubbles += matched

                        Log.i(
                            TAG,
                            String.format(
                                Locale.US,
                                "PPOCR_%s ms=%.1f header=%s(exp=%s) bubbles=%d/%d matched=%d edits=%d/%d turns=%s",
                                sample.name,
                                ms,
                                res.detectedHeaderTitle,
                                sample.expectedHeader,
                                res.turns.size,
                                sample.expectedTurns.size,
                                matched,
                                sampleEdits,
                                sampleChars,
                                summary,
                            ),
                        )

                        assertEquals("${sample.name} header exact match", sample.expectedHeader, res.detectedHeaderTitle)
                        assertEquals("${sample.name} bubble count exact match", sample.expectedTurns.size, res.turns.size)
                        sample.expectedTurns.forEachIndexed { idx, (expSpeaker, expText) ->
                            val act = res.turns[idx]
                            assertEquals("${sample.name} turn $idx speaker", expSpeaker, act.speaker)
                            assertFalse("${sample.name} turn $idx must not be UNKNOWN", act.speaker == Speaker.UNKNOWN)
                            assertFalse("${sample.name} turn $idx must not contain pipe artifact", act.text.contains('|'))
                            if (expText == "[图片]") {
                                assertTrue("${sample.name} turn $idx must be image", act.isImagePlaceholder)
                            }
                        }
                        val allText = res.turns.joinToString(" ") { it.text }
                        assertFalse("${sample.name} must not misread 错 as 锚", allText.contains("锚"))
                    }
                } finally {
                    samples.forEach { if (!it.bitmap.isRecycled) it.bitmap.recycle() }
                }

                val mi = Debug.MemoryInfo()
                Debug.getMemoryInfo(mi)
                val avgMs = sampleTimesMs.average()
                val segAcc = if (totalExpectedBubbles > 0) 100.0 * totalMatchedBubbles / totalExpectedBubbles else 0.0
                val cer = if (totalChars > 0) 100.0 * totalEdits / totalChars else 0.0

                Log.i(
                    TAG,
                    String.format(
                        Locale.US,
                        "PPOCR_BENCH_SUMMARY samples=%d avgMs=%.1f totalEdits=%d/%d(CER=%.2f%%) segMatched=%d/%d(%.1f%%) pipes=%d TOTAL_PSS=%.1fMiB NATIVE_PSS=%.1fMiB",
                        sampleTimesMs.size,
                        avgMs,
                        totalEdits,
                        totalChars,
                        cer,
                        totalMatchedBubbles,
                        totalExpectedBubbles,
                        segAcc,
                        totalPipeArtifacts,
                        mi.totalPss / 1024.0,
                        mi.nativePss / 1024.0,
                    ),
                )

                assertEquals("Must produce 0 leading/spurious pipe artifacts", 0, totalPipeArtifacts)
                assertTrue("Total edit distance must be <= 4 across full benchmark, got $totalEdits", totalEdits <= 4)
                assertTrue("Strict bubble segmentation accuracy must be >= 95%, got $segAcc%", segAcc >= 95.0)
            } finally {
                ocrEngine.close()
            }
        }
    }

    private data class SyntheticSample(
        val name: String,
        val bitmap: Bitmap,
        val expectedHeader: String,
        val expectedTurns: List<Pair<Speaker, String>>,
    )

    private fun buildSyntheticBenchmarkSamples(): List<SyntheticSample> = listOf(
        renderChatSample(
            name = "S2_dark_realistic",
            width = 1080,
            height = 2400,
            isDark = true,
            header = "林夏",
            textSizePx = 38f,
            leftTextHex = "#D6D6D6",
            jpegQuality = 78,
            drawLeftBorder = false,
            items = listOf(
                ChatRenderItem.Timestamp("昨天 21:30"),
                ChatRenderItem.Text(Speaker.OTHER, listOf("今天那个展真不错，灯光氛围", "特别舒服")),
                ChatRenderItem.Text(Speaker.ME, listOf("我也觉得挺好看的，下次周末", "我们可以约上朋友再一起去逛", "一逛")),
                ChatRenderItem.SystemNotice("对方撤回了一条消息"),
                ChatRenderItem.Text(Speaker.OTHER, listOf("刚才时间搞错了抱歉")),
                ChatRenderItem.Text(Speaker.ME, listOf("没事，别错过下周那场呀")),
                ChatRenderItem.Text(Speaker.OTHER, listOf("好的，到时候提前叫你")),
                ChatRenderItem.Text(Speaker.ME, listOf("一言为定")),
            ),
        ),
        renderChatSample(
            name = "S3_dark_hard",
            width = 900,
            height = 2000,
            isDark = true,
            header = "顾清欢",
            textSizePx = 30f,
            leftTextHex = "#BDBDBD",
            jpegQuality = 68,
            drawLeftBorder = false,
            items = listOf(
                ChatRenderItem.Text(Speaker.OTHER, listOf("方案我又改了一遍，感觉节奏", "比之前顺了很多")),
                ChatRenderItem.Text(Speaker.ME, listOf("一个版本比一个版本更清晰了")),
                ChatRenderItem.Text(Speaker.OTHER, listOf("哈哈谢谢提醒，差点漏掉最后", "两页数据")),
                ChatRenderItem.Text(Speaker.ME, listOf("辛苦啦，早点休息别熬夜")),
                ChatRenderItem.Text(Speaker.OTHER, listOf("马上收尾，明天两点准时对")),
                ChatRenderItem.Text(Speaker.ME, listOf("收到，明天见")),
            ),
        ),
        renderChatSample(
            name = "S4_dark_edge_traps",
            width = 1080,
            height = 2400,
            isDark = true,
            header = "陈思瑶",
            textSizePx = 38f,
            leftTextHex = "#D8D8D8",
            jpegQuality = 75,
            drawLeftBorder = true,
            items = listOf(
                ChatRenderItem.Text(Speaker.OTHER, listOf("下午三点半在万象城B1见面吧", "坐2号线过去应该挺快的，我", "提前十分钟到门口等你，记得", "带伞")),
                ChatRenderItem.Text(Speaker.ME, listOf("没问题，顺便帮你买一杯冰美", "式或者热拿铁，你平时喜欢哪", "一种口味，不着急慢慢选", "就行")),
                ChatRenderItem.Text(Speaker.OTHER, listOf("热拿铁就好，谢谢你呀")),
                ChatRenderItem.Text(Speaker.ME, listOf("OK，一会儿见")),
                ChatRenderItem.Text(Speaker.OTHER, listOf("我刚出地铁站，马上到")),
                ChatRenderItem.Text(Speaker.ME, listOf("好，我在咖啡店门口")),
            ),
        ),
        renderChatSample(
            name = "S5_light_multiline",
            width = 1080,
            height = 2400,
            isDark = false,
            header = "周明轩",
            textSizePx = 38f,
            leftTextHex = "#111111",
            jpegQuality = 80,
            drawLeftBorder = false,
            items = listOf(
                ChatRenderItem.Text(Speaker.OTHER, listOf("前面那部电影的细节处理得很", "细腻，导演节奏稳")),
                ChatRenderItem.Text(Speaker.ME, listOf("另一部口碑也不错，周末有空", "的话我来订票，顺便去吃那家", "拉面")),
                ChatRenderItem.Text(Speaker.OTHER, listOf("听起来太棒了，我随时可以")),
                ChatRenderItem.Text(Speaker.ME, listOf("那我选周六下午四点那场")),
                ChatRenderItem.Text(Speaker.OTHER, listOf("行，座位选中间偏后一点")),
                ChatRenderItem.Text(Speaker.ME, listOf("已经买好啦")),
            ),
        ),
        renderChatSample(
            name = "S6_light_dense_names",
            width = 900,
            height = 2000,
            isDark = false,
            header = "沈知微",
            textSizePx = 34f,
            leftTextHex = "#111111",
            jpegQuality = 72,
            drawLeftBorder = false,
            items = listOf(
                ChatRenderItem.Text(Speaker.OTHER, listOf("这家杨枝甘露味道真不错")),
                ChatRenderItem.Image(Speaker.OTHER),
                ChatRenderItem.Text(Speaker.ME, listOf("多少钱一份，下次请我吃拉面")),
                ChatRenderItem.Text(Speaker.OTHER, listOf("必须回请你，不许推辞")),
                ChatRenderItem.Text(Speaker.ME, listOf("一言为定")),
                ChatRenderItem.Text(Speaker.OTHER, listOf("好呀，周末见")),
            ),
        ),
    )

    private sealed interface ChatRenderItem {
        data class Timestamp(val text: String) : ChatRenderItem
        data class SystemNotice(val text: String) : ChatRenderItem
        data class Text(val speaker: Speaker, val lines: List<String>) : ChatRenderItem
        data class Image(val speaker: Speaker) : ChatRenderItem
    }

    private fun renderChatSample(
        name: String,
        width: Int,
        height: Int,
        isDark: Boolean,
        header: String,
        textSizePx: Float,
        leftTextHex: String,
        jpegQuality: Int,
        drawLeftBorder: Boolean,
        items: List<ChatRenderItem>,
    ): SyntheticSample {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.parseColor(if (isDark) "#111111" else "#EDEDED"))

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val headerH = (height * 0.105f)
        paint.color = Color.parseColor(if (isDark) "#191919" else "#EDEDED")
        canvas.drawRect(0f, 0f, width.toFloat(), headerH, paint)

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(if (isDark) "#E5E5E5" else "#111111")
            textSize = width * 0.044f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        canvas.drawText(header, width / 2f, headerH * 0.72f, headerPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = textSizePx
            typeface = Typeface.DEFAULT
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(if (isDark) "#7A7A7A" else "#9A9A9A")
            textSize = textSizePx * 0.72f
            textAlign = Paint.Align.CENTER
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.parseColor("#424242")
        }

        val avatarSize = width * 0.088f
        val leftAvatarX = width * 0.032f
        val rightAvatarX = width - leftAvatarX - avatarSize
        val leftBubbleX = leftAvatarX + avatarSize + width * 0.028f
        val rightBubbleRight = rightAvatarX - width * 0.028f
        val padX = width * 0.028f
        val padY = textSizePx * 0.62f
        val lineStep = textSizePx * 1.38f

        var curY = height * 0.145f
        val expectedTurns = mutableListOf<Pair<Speaker, String>>()

        for (item in items) {
            when (item) {
                is ChatRenderItem.Timestamp -> {
                    canvas.drawText(item.text, width / 2f, curY + textSizePx * 0.8f, metaPaint)
                    curY += textSizePx * 1.8f
                }
                is ChatRenderItem.SystemNotice -> {
                    canvas.drawText(item.text, width / 2f, curY + textSizePx * 0.8f, metaPaint)
                    curY += textSizePx * 1.8f
                }
                is ChatRenderItem.Image -> {
                    val imgW = width * 0.30f
                    val imgH = height * 0.085f
                    val rect = if (item.speaker == Speaker.OTHER) {
                        RectF(leftBubbleX, curY, leftBubbleX + imgW, curY + imgH)
                    } else {
                        RectF(rightBubbleRight - imgW, curY, rightBubbleRight, curY + imgH)
                    }
                    // Draw colorful high-variance synthetic photo thumbnail
                    val cols = 6
                    val rows = 4
                    val cw = imgW / cols
                    val ch = imgH / rows
                    val palette = intArrayOf(
                        Color.rgb(35, 95, 165),
                        Color.rgb(225, 165, 55),
                        Color.rgb(45, 145, 95),
                        Color.rgb(210, 75, 85),
                        Color.rgb(245, 240, 225),
                        Color.rgb(30, 35, 48),
                    )
                    for (r in 0 until rows) {
                        for (c in 0 until cols) {
                            paint.color = palette[(r * 3 + c) % palette.size]
                            canvas.drawRect(
                                rect.left + c * cw,
                                rect.top + r * ch,
                                rect.left + (c + 1) * cw,
                                rect.top + (r + 1) * ch,
                                paint,
                            )
                        }
                    }
                    expectedTurns.add(item.speaker to "[图片]")
                    curY += imgH + height * 0.022f
                }
                is ChatRenderItem.Text -> {
                    val maxLineW = item.lines.maxOf { textPaint.measureText(it) }
                    val bw = (maxLineW + padX * 2).coerceAtMost(width * 0.66f)
                    val bh = padY * 2 + lineStep * item.lines.size - (lineStep - textSizePx)
                    val rect = if (item.speaker == Speaker.OTHER) {
                        // Avatar
                        paint.color = Color.parseColor(if (isDark) "#3A4E6C" else "#6E88A8")
                        canvas.drawRoundRect(RectF(leftAvatarX, curY, leftAvatarX + avatarSize, curY + avatarSize), 10f, 10f, paint)
                        RectF(leftBubbleX, curY, leftBubbleX + bw, curY + bh)
                    } else {
                        paint.color = Color.parseColor(if (isDark) "#6C4E3A" else "#A8886E")
                        canvas.drawRoundRect(RectF(rightAvatarX, curY, rightAvatarX + avatarSize, curY + avatarSize), 10f, 10f, paint)
                        RectF(rightBubbleRight - bw, curY, rightBubbleRight, curY + bh)
                    }

                    paint.color = when {
                        item.speaker == Speaker.ME && isDark -> Color.parseColor("#3EB575")
                        item.speaker == Speaker.ME -> Color.parseColor("#95EC69")
                        isDark -> Color.parseColor("#2C2C2C")
                        else -> Color.parseColor("#FFFFFF")
                    }
                    canvas.drawRoundRect(rect, 14f, 14f, paint)
                    if (drawLeftBorder && item.speaker == Speaker.OTHER) {
                        canvas.drawRoundRect(rect, 14f, 14f, borderPaint)
                    }

                    textPaint.color = if (item.speaker == Speaker.ME) {
                        Color.parseColor("#111111")
                    } else {
                        Color.parseColor(leftTextHex)
                    }
                    item.lines.forEachIndexed { lineIdx, lineStr ->
                        val baselineY = rect.top + padY + textSizePx * 0.88f + lineIdx * lineStep
                        canvas.drawText(lineStr, rect.left + padX, baselineY, textPaint)
                    }

                    expectedTurns.add(item.speaker to item.lines.joinToString(""))
                    curY += bh + height * 0.022f
                }
            }
        }

        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, jpegQuality, baos)
        bmp.recycle()
        val bytes = baos.toByteArray()
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        return SyntheticSample(name = name, bitmap = decoded, expectedHeader = header, expectedTurns = expectedTurns)
    }

    private fun editDistance(a: String, b: String): Int {
        val m = a.length
        val n = b.length
        if (m == 0) return n
        if (n == 0) return m
        var prev = IntArray(n + 1) { it }
        var curr = IntArray(n + 1)
        for (i in 1..m) {
            curr[0] = i
            val ca = a[i - 1]
            for (j in 1..n) {
                val cost = if (ca == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[n]
    }
}
