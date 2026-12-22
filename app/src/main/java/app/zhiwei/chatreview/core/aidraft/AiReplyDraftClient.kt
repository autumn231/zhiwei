package app.zhiwei.chatreview.core.aidraft

import app.zhiwei.chatreview.core.model.DialogueTurn
import app.zhiwei.chatreview.core.model.InferenceOutput
import app.zhiwei.chatreview.core.model.ReviewConclusion
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.UnknownHostException
import java.util.Locale

sealed interface AiDraftResult {
    data class Success(val draftText: String) : AiDraftResult
    data class Failure(val userMessage: String) : AiDraftResult
}

/**
 * Lightweight OpenAI-compatible Chat Completions client using standard HttpURLConnection.
 * Security guarantees:
 * - Enforces HTTPS in production (cleartext rejected).
 * - Never logs API keys, authorization headers, or raw chat payloads.
 * - Never echoes API keys into error messages.
 */
class AiReplyDraftClient(
    private val requireHttps: Boolean = true,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    companion object {
        private const val CONNECT_TIMEOUT_MS = 12_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val MAX_RESPONSE_BYTES = 256 * 1024

        fun resolveCompletionsEndpoint(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/')
            return when {
                trimmed.endsWith("/chat/completions", ignoreCase = true) -> trimmed
                else -> "$trimmed/chat/completions"
            }
        }

        internal fun cleanGeneratedDraft(raw: String): String {
            var text = raw.trim()
            // Strip optional markdown code fences if a model wraps output
            if (text.startsWith("```") && text.endsWith("```") && text.length >= 6) {
                text = text.removePrefix("```").removeSuffix("```").trim()
                val firstNewline = text.indexOf('\n')
                if (firstNewline in 1..12 && text.substring(0, firstNewline).all { it.isLetterOrDigit() }) {
                    text = text.substring(firstNewline + 1).trim()
                }
            }
            // Strip matching outer quotes
            val quotePairs = listOf('"' to '"', '“' to '”', '「' to '」', '\'' to '\'')
            for ((open, close) in quotePairs) {
                if (text.length >= 2 && text.first() == open && text.last() == close) {
                    val inner = text.substring(1, text.length - 1).trim()
                    if (inner.isNotEmpty()) {
                        text = inner
                        break
                    }
                }
            }
            return text.trim()
        }
    }

    suspend fun generateReplyDraft(
        baseUrl: String,
        modelName: String,
        apiKey: String,
        output: InferenceOutput,
        conclusion: ReviewConclusion,
        turns: List<DialogueTurn>,
        style: ReplyDraftStyle = ReplyDraftStyle.FOLLOW_STANCE,
    ): AiDraftResult = withContext(ioDispatcher) {
        val cleanKey = apiKey.trim()
        val cleanModel = modelName.trim()
        val endpoint = resolveCompletionsEndpoint(baseUrl)

        if (cleanKey.isEmpty()) {
            return@withContext AiDraftResult.Failure("请先在设置中填入自备 LLM API Key")
        }
        if (cleanModel.isEmpty()) {
            return@withContext AiDraftResult.Failure("请先在设置中填写模型名称")
        }
        val urlError = validateEndpointUrl(endpoint)
        if (urlError != null) {
            return@withContext AiDraftResult.Failure(urlError)
        }

        val userPrompt = AiReplyPromptBuilder.buildUserPrompt(
            output = output,
            conclusion = conclusion,
            turns = turns,
            style = style,
        )

        val requestPayload = JSONObject().apply {
            put("model", cleanModel)
            put(
                "messages",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("role", "system")
                            put("content", AiReplyPromptBuilder.SYSTEM_PROMPT)
                        },
                    )
                    put(
                        JSONObject().apply {
                            put("role", "user")
                            put("content", userPrompt)
                        },
                    )
                },
            )
            put("temperature", 0.7)
            put("max_tokens", 256)
            put("stream", false)
        }.toString()

        var conn: HttpURLConnection? = null
        try {
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "POST"
                doOutput = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Authorization", "Bearer $cleanKey")
            }

            conn.outputStream.use { os ->
                os.write(requestPayload.toByteArray(Charsets.UTF_8))
                os.flush()
            }

            val statusCode = conn.responseCode
            if (statusCode != HttpURLConnection.HTTP_OK) {
                return@withContext AiDraftResult.Failure(mapHttpError(statusCode))
            }

            val body = readBoundedResponse(conn)
            val draft = extractDraftFromResponse(body)
                ?: return@withContext AiDraftResult.Failure("模型未返回可用草稿内容，请重试")

            AiDraftResult.Success(draft)
        } catch (ex: kotlinx.coroutines.CancellationException) {
            throw ex
        } catch (ex: Exception) {
            AiDraftResult.Failure(mapException(ex))
        } finally {
            conn?.disconnect()
        }
    }

    private fun validateEndpointUrl(endpoint: String): String? {
        val uri = runCatching { URI(endpoint) }.getOrNull()
            ?: return "接口地址格式无效，请检查设置"
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        val host = uri.host
        if (host.isNullOrBlank()) {
            return "接口地址缺少域名，请检查设置"
        }
        if (requireHttps && scheme != "https") {
            return "为保护密钥安全，接口地址必须使用 https://"
        }
        if (!requireHttps && scheme != "https" && scheme != "http") {
            return "接口地址协议不受支持"
        }
        return null
    }

    private fun readBoundedResponse(conn: HttpURLConnection): String {
        val bytes = conn.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > MAX_RESPONSE_BYTES) {
                    throw IOException("Response too large")
                }
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
        return bytes.toString(Charsets.UTF_8)
    }

    private fun extractDraftFromResponse(jsonText: String): String? {
        val root = JSONObject(jsonText)
        val choices = root.optJSONArray("choices") ?: return null
        if (choices.length() == 0) return null
        val first = choices.optJSONObject(0) ?: return null
        val msg = first.optJSONObject("message")
        val content = msg?.optString("content")?.takeIf { it.isNotBlank() }
            ?: first.optString("text").takeIf { it.isNotBlank() }
            ?: return null
        return cleanGeneratedDraft(content).takeIf { it.isNotEmpty() }
    }

    private fun mapHttpError(statusCode: Int): String = when (statusCode) {
        HttpURLConnection.HTTP_UNAUTHORIZED,
        HttpURLConnection.HTTP_FORBIDDEN,
        -> "API Key 无效或无权限（HTTP $statusCode），请检查密钥配置"
        HttpURLConnection.HTTP_NOT_FOUND ->
            "接口地址或模型名不存在（HTTP 404），请检查 Base URL 与模型名称"
        429 -> "接口限流或额度不足（HTTP 429），请稍后重试"
        in 400..499 -> "请求参数不被接口接受（HTTP $statusCode），请检查模型名称"
        in 500..599 -> "模型服务暂时不可用（HTTP $statusCode），请稍后重试"
        else -> "生成失败（HTTP $statusCode），请稍后重试"
    }

    private fun mapException(ex: Exception): String = when (ex) {
        is UnknownHostException -> "无法连接接口域名，请检查网络或 Base URL"
        is SocketTimeoutException -> "模型响应超时，请稍后重试"
        is IOException -> "网络请求中断，请检查网络后重试"
        else -> "生成回复草稿失败，请检查配置后重试"
    }
}
