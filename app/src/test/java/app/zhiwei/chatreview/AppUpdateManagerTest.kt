package app.zhiwei.chatreview

import app.zhiwei.chatreview.feature.settings.ApkDownloadResult
import app.zhiwei.chatreview.feature.settings.AppUpdateManager
import app.zhiwei.chatreview.feature.settings.UpdateCheckResult
import app.zhiwei.chatreview.feature.settings.UpdateLinks
import app.zhiwei.chatreview.feature.settings.UpdateVersionParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.io.path.createTempDirectory

class AppUpdateManagerTest {

    @Test
    fun semverComparisonHandlesPatchMinorMajorPrereleaseAndInvalid() {
        assertTrue(UpdateVersionParser.isNewerVersion("v1.0.4", "1.0.3"))
        assertTrue(UpdateVersionParser.isNewerVersion("v1.0.10", "1.0.3"))
        assertTrue(UpdateVersionParser.isNewerVersion("v1.1.0", "1.0.9"))
        assertTrue(UpdateVersionParser.isNewerVersion("2.0.0", "1.9.9"))
        assertTrue(UpdateVersionParser.isNewerVersion("v1.0.3", "1.0.3-rc1"))

        assertFalse(UpdateVersionParser.isNewerVersion("v1.0.3", "1.0.3"))
        assertFalse(UpdateVersionParser.isNewerVersion("v1.0.2", "1.0.3"))
        assertFalse(UpdateVersionParser.isNewerVersion("v1.0.3-beta1", "1.0.3"))
        assertFalse(UpdateVersionParser.isNewerVersion("invalid-tag", "1.0.3"))
    }

    @Test
    fun parseLatestReleasePrefersArm64ApkAndValidatesTrustedUrl() {
        val sha = "a".repeat(64)
        val json = """
            {
              "tag_name": "v1.0.4",
              "name": "知微 v1.0.4",
              "body": "修复若干问题",
              "published_at": "2026-12-23T08:00:00Z",
              "assets": [
                {
                  "name": "checksums.txt",
                  "size": 120,
                  "browser_download_url": "https://github.com/autumn231/zhiwei/releases/download/v1.0.4/checksums.txt"
                },
                {
                  "name": "zhiwei-v1.0.4-universal.apk",
                  "size": 50000000,
                  "browser_download_url": "https://github.com/autumn231/zhiwei/releases/download/v1.0.4/zhiwei-v1.0.4-universal.apk"
                },
                {
                  "name": "zhiwei-v1.0.4-arm64-v8a.apk",
                  "size": 43800000,
                  "digest": "sha256:$sha",
                  "browser_download_url": "https://github.com/autumn231/zhiwei/releases/download/v1.0.4/zhiwei-v1.0.4-arm64-v8a.apk"
                }
              ]
            }
        """.trimIndent()

        val info = AppUpdateManager.parseLatestReleaseJson(json)
        assertEquals("v1.0.4", info.tagName)
        assertEquals("1.0.4", info.versionName)
        assertEquals("zhiwei-v1.0.4-arm64-v8a.apk", info.apkAssetName)
        assertEquals(43800000L, info.apkSizeBytes)
        assertEquals(sha, info.expectedSha256)
        assertEquals(
            "https://github.tbit.xin/x/https://github.com/autumn231/zhiwei/releases/download/v1.0.4/zhiwei-v1.0.4-arm64-v8a.apk",
            info.acceleratedDownloadUrl,
        )
    }

    @Test
    fun parseLatestReleaseRejectsUntrustedAssetHost() {
        val maliciousJson = """
            {
              "tag_name": "v1.0.4",
              "assets": [
                {
                  "name": "zhiwei-v1.0.4.apk",
                  "size": 1000000,
                  "browser_download_url": "https://evil.example.com/zhiwei-v1.0.4.apk"
                }
              ]
            }
        """.trimIndent()

        var threw = false
        try {
            AppUpdateManager.parseLatestReleaseJson(maliciousJson, enforceTrustedAssetUrl = true)
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue("Untrusted asset URL must be rejected", threw)
    }

    @Test
    fun updateLinksRejectsNonGithubOrWhitespaceUrls() {
        assertEquals(
            "https://github.tbit.xin/x/https://api.github.com/repos/autumn231/zhiwei/releases/latest",
            UpdateLinks.LATEST_RELEASE_MIRROR_API_URL,
        )
        var rejectedHttp = false
        try {
            UpdateLinks.buildAcceleratedUrl("http://github.com/autumn231/zhiwei")
        } catch (_: IllegalArgumentException) {
            rejectedHttp = true
        }
        assertTrue(rejectedHttp)

        var rejectedWhitespace = false
        try {
            UpdateLinks.buildAcceleratedUrl("https://github.com/autumn231/zhiwei\nInjected: 1")
        } catch (_: IllegalArgumentException) {
            rejectedWhitespace = true
        }
        assertTrue(rejectedWhitespace)
    }

    @Test
    fun endToEndCheckDownloadSha256VerifyAndCorruptionRejection() = runBlocking {
        val fakeApkBytes = ByteArray(4096) { idx -> (idx % 251).toByte() }.apply {
            this[0] = 0x50 // 'P'
            this[1] = 0x4B // 'K'
            this[2] = 0x03
            this[3] = 0x04
        }
        val expectedSha256 = MessageDigest.getInstance("SHA-256")
            .digest(fakeApkBytes)
            .joinToString("") { "%02x".format(it) }

        val serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val port = serverSocket.localPort
        val baseUrl = "http://127.0.0.1:$port"

        val releaseJsonBytes = """
            {
              "tag_name": "v1.0.4",
              "name": "知微 v1.0.4",
              "body": "应用内更新测试版",
              "assets": [
                {
                  "name": "zhiwei-v1.0.4.apk",
                  "size": ${fakeApkBytes.size},
                  "digest": "sha256:$expectedSha256",
                  "browser_download_url": "$baseUrl/mirror/zhiwei-v1.0.4.apk"
                }
              ]
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val htmlBytes = "<html>429 rate limited</html>".repeat(100).toByteArray(Charsets.UTF_8)

        val executor = Executors.newCachedThreadPool()
        executor.execute {
            while (!serverSocket.isClosed) {
                val client = runCatching { serverSocket.accept() }.getOrNull() ?: break
                executor.execute {
                    client.use { sock ->
                        val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                        val requestLine = reader.readLine() ?: return@use
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val path = requestLine.split(" ").getOrNull(1).orEmpty()
                        val (status, contentType, body) = when (path) {
                            "/releases/latest" -> Triple("200 OK", "application/json", releaseJsonBytes)
                            "/mirror/zhiwei-v1.0.4.apk" -> Triple("200 OK", "application/octet-stream", fakeApkBytes)
                            "/mirror/bad-html.apk" -> Triple("200 OK", "text/html", htmlBytes)
                            "/releases/404" -> Triple("404 Not Found", "application/json", ByteArray(0))
                            "/releases/429" -> Triple("429 Too Many Requests", "text/plain", ByteArray(0))
                            else -> Triple("404 Not Found", "text/plain", ByteArray(0))
                        }
                        val header = buildString {
                            append("HTTP/1.1 $status\r\n")
                            append("Content-Type: $contentType\r\n")
                            append("Content-Length: ${body.size}\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        val out = sock.getOutputStream()
                        out.write(header.toByteArray(Charsets.US_ASCII))
                        if (body.isNotEmpty()) out.write(body)
                        out.flush()
                    }
                }
            }
        }

        val tempDir = createTempDirectory("zhiwei-update-test").toFile()
        try {
            val manager = AppUpdateManager(
                updateCacheDir = tempDir,
                currentVersionName = "1.0.3",
                primaryReleaseApiUrl = "$baseUrl/releases/latest",
                fallbackReleaseApiUrl = null,
                downloadUrlTransform = { it },
                requireHttpsAndTrustedHosts = false,
            )

            // 1. Check finds v1.0.4 > v1.0.3
            val checkRes = manager.checkForUpdate()
            assertTrue("Expected UpdateAvailable, got $checkRes", checkRes is UpdateCheckResult.UpdateAvailable)
            val release = (checkRes as UpdateCheckResult.UpdateAvailable).release
            assertEquals("v1.0.4", release.tagName)

            // 2. Fallback works when primary mirror returns 429
            val fallbackMgr = AppUpdateManager(
                updateCacheDir = tempDir,
                currentVersionName = "1.0.3",
                primaryReleaseApiUrl = "$baseUrl/releases/429",
                fallbackReleaseApiUrl = "$baseUrl/releases/latest",
                downloadUrlTransform = { it },
                requireHttpsAndTrustedHosts = false,
            )
            val fallbackRes = fallbackMgr.checkForUpdate()
            assertTrue("Expected fallback UpdateAvailable, got $fallbackRes", fallbackRes is UpdateCheckResult.UpdateAvailable)

            // 3. Download succeeds, reports progress, passes PK magic + SHA-256 verification
            val progressEvents = mutableListOf<Pair<Long, Long>>()
            val dlRes = manager.downloadApk(release) { done, total -> progressEvents.add(done to total) }
            assertTrue("Expected Success, got $dlRes", dlRes is ApkDownloadResult.Success)
            val apkFile = (dlRes as ApkDownloadResult.Success).apkFile
            assertTrue(apkFile.exists())
            assertEquals(fakeApkBytes.size.toLong(), apkFile.length())
            assertTrue(progressEvents.isNotEmpty())
            assertEquals(fakeApkBytes.size.toLong(), progressEvents.last().first)

            // 4. Up-to-date check when currentVersion == 1.0.4
            val upToDateMgr = AppUpdateManager(
                updateCacheDir = tempDir,
                currentVersionName = "1.0.4",
                primaryReleaseApiUrl = "$baseUrl/releases/latest",
                fallbackReleaseApiUrl = null,
                downloadUrlTransform = { it },
                requireHttpsAndTrustedHosts = false,
            )
            assertTrue(upToDateMgr.checkForUpdate() is UpdateCheckResult.UpToDate)

            // 5. Rejects non-APK HTML page masquerading as 200 OK
            val badMagicRes = manager.downloadApk(
                release.copy(acceleratedDownloadUrl = "$baseUrl/mirror/bad-html.apk", expectedSha256 = null),
            ) { _, _ -> }
            assertTrue("Expected Failure on HTML response", badMagicRes is ApkDownloadResult.Failure)

            // 6. Rejects SHA-256 mismatch
            val badShaRes = manager.downloadApk(
                release.copy(expectedSha256 = "0".repeat(64)),
            ) { _, _ -> }
            assertTrue("Expected Failure on SHA-256 mismatch", badShaRes is ApkDownloadResult.Failure)

            // 7. Maps HTTP 404 to user-friendly Chinese message
            val notFoundMgr = AppUpdateManager(
                updateCacheDir = tempDir,
                currentVersionName = "1.0.3",
                primaryReleaseApiUrl = "$baseUrl/releases/404",
                fallbackReleaseApiUrl = null,
                downloadUrlTransform = { it },
                requireHttpsAndTrustedHosts = false,
            )
            val notFoundRes = notFoundMgr.checkForUpdate()
            assertTrue(notFoundRes is UpdateCheckResult.Failure)
            assertTrue((notFoundRes as UpdateCheckResult.Failure).userMessage.contains("Release"))
        } finally {
            serverSocket.close()
            executor.shutdownNow()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun cleanupAfterInstallDeletesCachedApkImmediatelyWhenInstalledAndPreservesOnCancel() {
        val tempDir = createTempDirectory("zhiwei-update-cleanup").toFile()
        try {
            val apkFile = tempDir.resolve("zhiwei-v1.2.2.apk").apply {
                writeBytes(ByteArray(2048) { 0x5A })
            }
            val partFile = tempDir.resolve("zhiwei-v1.2.2.apk.part").apply {
                writeBytes(ByteArray(512) { 0x2B })
            }
            val keepFile = tempDir.resolve("readme.txt").apply {
                writeText("keep")
            }

            val mgrBeforeUpgrade = AppUpdateManager(
                updateCacheDir = tempDir,
                currentVersionName = "1.2.1",
            )

            // User cancels installer before upgrade -> keep APK for quick retry
            val cancelCleanup = mgrBeforeUpgrade.cleanupAfterInstall(
                apkFile = apkFile,
                targetVersionName = "1.2.2",
                installedVersionName = "1.2.1",
                installSucceeded = false,
            )
            assertEquals(0, cancelCleanup.deletedFiles)
            assertEquals(0L, cancelCleanup.freedBytes)
            assertTrue("APK must remain when install was cancelled", apkFile.exists())

            // Installer reports success -> delete APK & .part immediately
            val successCleanup = mgrBeforeUpgrade.cleanupAfterInstall(
                apkFile = apkFile,
                targetVersionName = "1.2.2",
                installedVersionName = "1.2.1",
                installSucceeded = true,
            )
            assertEquals(2, successCleanup.deletedFiles)
            assertEquals(2560L, successCleanup.freedBytes)
            assertFalse("APK must be deleted immediately after install", apkFile.exists())
            assertFalse("Part file must be deleted immediately after install", partFile.exists())
            assertTrue("Unrelated files must not be deleted", keepFile.exists())

            // Installed version already >= targetVersion -> immediate cleanup even without RESULT_OK
            val apk2 = tempDir.resolve("zhiwei-v1.2.2.apk").apply {
                writeBytes(ByteArray(1024) { 0x11 })
            }
            val upgradedCleanup = mgrBeforeUpgrade.cleanupAfterInstall(
                apkFile = apk2,
                targetVersionName = "1.2.2",
                installedVersionName = "1.2.2",
                installSucceeded = false,
            )
            assertEquals(1, upgradedCleanup.deletedFiles)
            assertEquals(1024L, upgradedCleanup.freedBytes)
            assertFalse("APK matching installed version must be deleted immediately", apk2.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
