package app.zhiwei.chatreview

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.zhiwei.chatreview.core.aidraft.AiDraftResult
import app.zhiwei.chatreview.core.aidraft.AiReplyDraftClient
import app.zhiwei.chatreview.core.aidraft.AiReplyPromptBuilder
import app.zhiwei.chatreview.core.aidraft.ApiKeyCipher
import app.zhiwei.chatreview.core.aidraft.EncryptedAiDraftConfigStore
import app.zhiwei.chatreview.core.aidraft.EncryptedBlob
import app.zhiwei.chatreview.core.aidraft.LlmProviderPreset
import app.zhiwei.chatreview.core.aidraft.ReplyDraftStyle
import app.zhiwei.chatreview.core.model.DialogueTurn
import app.zhiwei.chatreview.core.model.GateReason
import app.zhiwei.chatreview.core.model.InferenceOutput
import app.zhiwei.chatreview.core.model.Speaker
import app.zhiwei.chatreview.core.rules.ConclusionRuleEngine
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AiReplyDraftTest {

    private class JvmAesGcmCipher : ApiKeyCipher {
        private var key: SecretKey = generateKey()

        private fun generateKey(): SecretKey =
            KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

        override fun encrypt(plaintext: ByteArray): EncryptedBlob {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            return EncryptedBlob(ciphertext = cipher.doFinal(plaintext), iv = cipher.iv)
        }

        override fun decrypt(blob: EncryptedBlob): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob.iv))
            return cipher.doFinal(blob.ciphertext)
        }

        override fun deleteKey() {
            key = generateKey()
        }
    }

    private data class CapturedHttpRequest(
        val requestLine: String,
        val headers: Map<String, String>,
        val body: String,
    )

    private fun startOneShotHttpServer(
        statusLine: String,
        responseBody: String,
    ): Pair<ServerSocket, () -> CapturedHttpRequest?> {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        var captured: CapturedHttpRequest? = null
        val thread = Thread {
            runCatching {
                server.accept().use { socket ->
                    val input = BufferedInputStream(socket.getInputStream())
                    val headerBuf = StringBuilder()
                    var prev = -1
                    while (true) {
                        val b = input.read()
                        if (b == -1) break
                        headerBuf.append(b.toChar())
                        val len = headerBuf.length
                        if (len >= 4 &&
                            headerBuf[len - 4] == '\r' &&
                            headerBuf[len - 3] == '\n' &&
                            headerBuf[len - 2] == '\r' &&
                            headerBuf[len - 1] == '\n'
                        ) {
                            break
                        }
                        prev = b
                    }
                    val lines = headerBuf.toString().split("\r\n").filter { it.isNotEmpty() }
                    val requestLine = lines.firstOrNull().orEmpty()
                    val headers = mutableMapOf<String, String>()
                    for (line in lines.drop(1)) {
                        val colon = line.indexOf(':')
                        if (colon > 0) {
                            headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                        }
                    }
                    val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
                    val bodyBytes = ByteArray(contentLength)
                    var read = 0
                    while (read < contentLength) {
                        val n = input.read(bodyBytes, read, contentLength - read)
                        if (n <= 0) break
                        read += n
                    }
                    captured = CapturedHttpRequest(
                        requestLine = requestLine,
                        headers = headers,
                        body = String(bodyBytes, 0, read, Charsets.UTF_8),
                    )

                    val respBytes = responseBody.toByteArray(Charsets.UTF_8)
                    val out = socket.getOutputStream()
                    val respHeader = buildString {
                        append("HTTP/1.1 ").append(statusLine).append("\r\n")
                        append("Content-Type: application/json; charset=utf-8\r\n")
                        append("Content-Length: ").append(respBytes.size).append("\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    out.write(respHeader.toByteArray(Charsets.US_ASCII))
                    out.write(respBytes)
                    out.flush()
                }
            }
        }.apply { isDaemon = true; start() }
        return server to {
            thread.join(2000)
            captured
        }
    }

    @Test
    fun defaultConfigIsDisabledWithNoKey() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = EncryptedAiDraftConfigStore(ctx, JvmAesGcmCipher())
        store.wipeAll()

        val cfg = store.config.value
        assertFalse("AI draft must default to OFF", cfg.enabled)
        assertFalse("No API key by default", cfg.hasApiKey)
        assertFalse("Not ready to generate by default", cfg.isReadyToGenerate)
        assertNull(store.readDecryptedApiKey())
    }

    @Test
    fun encryptedStoreEncryptsKeyAtRestAndNeverStoresPlaintext() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val cipher = JvmAesGcmCipher()
        val store = EncryptedAiDraftConfigStore(ctx, cipher)
        store.wipeAll()

        val sentinelKey = "sk-zhiwei-test-secret-9988776655"
        store.setEnabled(true)
        store.saveProviderConfig(
            preset = LlmProviderPreset.OPENAI,
            baseUrl = LlmProviderPreset.OPENAI.defaultBaseUrl,
            modelName = "gpt-4o-mini",
            newApiKey = sentinelKey,
        )

        val cfg = store.config.value
        assertTrue(cfg.enabled)
        assertTrue(cfg.hasApiKey)
        assertTrue(cfg.isReadyToGenerate)
        assertEquals(LlmProviderPreset.OPENAI, cfg.providerPreset)
        assertEquals("gpt-4o-mini", cfg.modelName)
        assertFalse("AiDraftConfig toString must never contain secret", cfg.toString().contains(sentinelKey))

        val vaultPrefs = ctx.getSharedPreferences(EncryptedAiDraftConfigStore.VAULT_PREFS_NAME, Context.MODE_PRIVATE)
        val rawVaultDump = vaultPrefs.all.entries.joinToString("\n") { "${it.key}=${it.value}" }
        assertTrue("Ciphertext must be written", rawVaultDump.isNotBlank())
        assertFalse("Plaintext API key must never appear in vault prefs", rawVaultDump.contains(sentinelKey))

        assertEquals(sentinelKey, store.readDecryptedApiKey())

        store.clearApiKey()
        assertFalse(store.config.value.hasApiKey)
        assertNull(store.readDecryptedApiKey())

        store.wipeAll()
        assertFalse(store.config.value.enabled)
        assertFalse(store.config.value.hasApiKey)
    }

    @Test
    fun promptBuilderIsConciseAndIncorporatesStanceAndRisk() {
        assertTrue(
            "System prompt should stay concise (<= 220 chars), got ${AiReplyPromptBuilder.SYSTEM_PROMPT.length}",
            AiReplyPromptBuilder.SYSTEM_PROMPT.length <= 220,
        )

        val riskOut = InferenceOutput(
            engagementScore = 30.8f,
            warmthScore = 73.6f,
            closingProb = 0.72f,
            sarcasmProb = 0.08f,
            rawPreGateScore = 54.0f,
            gateReason = GateReason.CLOSING,
            turnCount = 16,
            otherTurnCount = 8,
            tokenCount = 210,
            inferenceMs = 45.0,
            modelVersion = "v5-w4a32-8k",
        )
        val turns = (1..16).map { i ->
            DialogueTurn(
                id = "t$i",
                speaker = if (i % 2 == 1) Speaker.ME else Speaker.OTHER,
                text = "第${i}句聊天内容测试",
            )
        }
        val conclusion = ConclusionRuleEngine.evaluate(riskOut, turns)
        val prompt = AiReplyPromptBuilder.buildUserPrompt(
            output = riskOut,
            conclusion = conclusion,
            turns = turns,
            style = ReplyDraftStyle.CONCISE,
        )

        assertTrue(prompt.contains("客气地想结束"))
        assertTrue(prompt.contains(conclusion.recommendedStance))
        assertTrue(prompt.contains(conclusion.pitfallReminder))
        assertTrue(prompt.contains("关门/边界"))
        assertTrue(prompt.contains("第16句聊天内容测试"))
        assertFalse("Should cap earlier turns beyond 12", prompt.contains("第1句聊天内容测试"))
    }

    @Test
    fun clientGeneratesAndCleansDraftViaMockServer() = runTest {
        val (server, getCaptured) = startOneShotHttpServer(
            statusLine = "200 OK",
            responseBody = """{"choices":[{"message":{"role":"assistant","content":"「好的，那你先忙，回头有空再聊。」"}}]}""",
        )

        try {
            val port = server.localPort
            val client = AiReplyDraftClient(requireHttps = false)
            val out = InferenceOutput(68.2f, 53.0f, 0.09f, 0.05f, 68.2f, GateReason.NONE, 4, 2, 88, 32.0, "v5")
            val turns = listOf(
                DialogueTurn("1", Speaker.OTHER, "刚开完会，手机一直静音"),
                DialogueTurn("2", Speaker.ME, "辛苦啦，晚饭吃了吗"),
            )
            val conclusion = ConclusionRuleEngine.evaluate(out, turns)

            val result = client.generateReplyDraft(
                baseUrl = "http://127.0.0.1:$port/v1",
                modelName = "deepseek-chat",
                apiKey = "sk-mock-secret-key-123",
                output = out,
                conclusion = conclusion,
                turns = turns,
            )

            assertTrue("Expected success, got $result", result is AiDraftResult.Success)
            val draft = (result as AiDraftResult.Success).draftText
            assertEquals("好的，那你先忙，回头有空再聊。", draft)

            val req = requireNotNull(getCaptured())
            assertTrue(req.requestLine.startsWith("POST /v1/chat/completions "))
            assertEquals("Bearer sk-mock-secret-key-123", req.headers["authorization"])

            val reqJson = JSONObject(req.body)
            assertEquals("deepseek-chat", reqJson.getString("model"))
            assertEquals(2, reqJson.getJSONArray("messages").length())
        } finally {
            server.close()
        }
    }

    @Test
    fun clientRejectsCleartextHttpsAndNeverLeaksKeyOnError() = runTest {
        val secret = "sk-must-never-leak-445566"
        val out = InferenceOutput(55f, 55f, 0.1f, 0.05f, 55f, GateReason.NONE, 4, 2, 60, 20.0, "v5")
        val conclusion = ConclusionRuleEngine.evaluate(out)

        // 1. Default requireHttps = true rejects http://
        val strictClient = AiReplyDraftClient(requireHttps = true)
        val cleartextRes = strictClient.generateReplyDraft(
            baseUrl = "http://api.example.com/v1",
            modelName = "gpt-4o-mini",
            apiKey = secret,
            output = out,
            conclusion = conclusion,
            turns = emptyList(),
        )
        assertTrue(cleartextRes is AiDraftResult.Failure)
        val cleartextMsg = (cleartextRes as AiDraftResult.Failure).userMessage
        assertTrue(cleartextMsg.contains("https://"))
        assertFalse(cleartextMsg.contains(secret))

        // 2. HTTP 401 returns clear Chinese error without key
        val (server, _) = startOneShotHttpServer(
            statusLine = "401 Unauthorized",
            responseBody = """{"error":{"message":"Invalid API key"}}""",
        )
        try {
            val testClient = AiReplyDraftClient(requireHttps = false)
            val errRes = testClient.generateReplyDraft(
                baseUrl = "http://127.0.0.1:${server.localPort}/v1",
                modelName = "deepseek-chat",
                apiKey = secret,
                output = out,
                conclusion = conclusion,
                turns = emptyList(),
            )
            assertTrue(errRes is AiDraftResult.Failure)
            val errMsg = (errRes as AiDraftResult.Failure).userMessage
            assertTrue(errMsg.contains("401"))
            assertFalse("Error message must never echo API key", errMsg.contains(secret))
        } finally {
            server.close()
        }
    }
}
