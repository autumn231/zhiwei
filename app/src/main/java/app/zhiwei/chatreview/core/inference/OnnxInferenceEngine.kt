package app.zhiwei.chatreview.core.inference

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import app.zhiwei.chatreview.core.model.DialogueTurn
import app.zhiwei.chatreview.core.model.GateReason
import app.zhiwei.chatreview.core.model.InferenceOutput
import app.zhiwei.chatreview.core.model.ModelAssetStatus
import app.zhiwei.chatreview.core.model.Speaker
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlin.math.exp

interface InferenceEngine : AutoCloseable {
    val assetStatus: ModelAssetStatus
    fun encode(turns: List<DialogueTurn>): EncodedDialogue
    fun infer(turns: List<DialogueTurn>): InferenceOutput
    fun inferEncoded(
        encoded: EncodedDialogue,
        structFeatures: FloatArray,
        turnCount: Int,
        otherTurnCount: Int,
    ): InferenceOutput
}

class OnnxInferenceEngine(context: Context) : InferenceEngine {

    companion object {
        const val MODEL_ASSET = "favor-v5-w4a32.onnx"
        const val TOKENIZER_ASSET = "tokenizer.json"
        const val CONFIG_ASSET = "model-config.json"
        private const val MODEL_CACHE_PREFS = "zhiwei_model_meta_cache"
        private const val KEY_SHA_PREFIX = "model_sha256_prefix"
        private const val KEY_FILE_LEN = "model_file_len"
        private const val KEY_FILE_MTIME = "model_file_mtime"
        private val TIER_CENTERS = floatArrayOf(18f, 37f, 52f, 68.5f, 87f)
    }

    private val env: OrtEnvironment
    private val session: OrtSession
    private val tokenizer: WordPieceTokenizer
    private val outputNameMap: Map<String, String>
    private val blendAlpha: Float
    private val maxLength: Int
    private val modelVersion: String

    val copyMs: Double
    val tokMs: Double
    val sessionMs: Double
    val totalInitMs: Double
    val intraOpThreads: Int

    override val assetStatus: ModelAssetStatus

    init {
        val tAll = System.nanoTime()
        val appCtx = context.applicationContext
        val modelFile = File(appCtx.filesDir, MODEL_ASSET)

        val t0 = System.nanoTime()
        val assetSize = appCtx.assets.open(MODEL_ASSET).use { it.available().toLong() }
        if (!modelFile.exists() || modelFile.length() != assetSize) {
            val tmpFile = File(appCtx.filesDir, "$MODEL_ASSET.tmp")
            appCtx.assets.open(MODEL_ASSET).use { input ->
                FileOutputStream(tmpFile).use { output ->
                    val buf = ByteArray(1 shl 20)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                    }
                    output.fd.sync()
                }
            }
            if (modelFile.exists()) modelFile.delete()
            if (!tmpFile.renameTo(modelFile)) {
                throw IOException("模型文件落盘失败")
            }
        }
        copyMs = (System.nanoTime() - t0) / 1e6

        val t1 = System.nanoTime()
        val tokBytes = readAssetBytes(appCtx, TOKENIZER_ASSET)
        val cfgBytes = readAssetBytes(appCtx, CONFIG_ASSET)
        tokenizer = WordPieceTokenizer(tokBytes)
        val cfg = JSONObject(String(cfgBytes, StandardCharsets.UTF_8))
        blendAlpha = cfg.optDouble("blend_alpha", 0.85).toFloat()
        maxLength = cfg.optInt("max_length", 384)
        modelVersion = cfg.optString("version", "v5-w4a32-8k")
        tokMs = (System.nanoTime() - t1) / 1e6

        val t2 = System.nanoTime()
        env = OrtEnvironment.getEnvironment()
        intraOpThreads = maxOf(2, Runtime.getRuntime().availableProcessors() / 2)
        val options = OrtSession.SessionOptions()
        session = try {
            options.setIntraOpNumThreads(intraOpThreads)
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            options.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
            env.createSession(modelFile.absolutePath, options)
        } finally {
            options.close()
        }
        outputNameMap = mapOf(
            "engage_logit" to resolveOutputNameUncached("engage_logit"),
            "tier_logits" to resolveOutputNameUncached("tier_logits"),
            "closing_logit" to resolveOutputNameUncached("closing_logit"),
            "warmth_logit" to resolveOutputNameUncached("warmth_logit"),
            "sarcasm_logit" to resolveOutputNameUncached("sarcasm_logit"),
        )
        sessionMs = (System.nanoTime() - t2) / 1e6
        totalInitMs = (System.nanoTime() - tAll) / 1e6

        val shaPrefix = readOrComputeSha256Prefix(appCtx, modelFile)
        assetStatus = ModelAssetStatus(
            version = modelVersion,
            modelFileName = MODEL_ASSET,
            modelSizeBytes = modelFile.length(),
            vocabSize = tokenizer.vocabSize,
            sha256Prefix = shaPrefix,
            isReady = true,
            initMs = totalInitMs,
            intraOpThreads = intraOpThreads,
        )
    }

    override fun encode(turns: List<DialogueTurn>): EncodedDialogue =
        tokenizer.encode(turns, maxLength = maxLength)

    override fun infer(turns: List<DialogueTurn>): InferenceOutput {
        val encoded = encode(turns)
        val sf = StructFeatures.extract(turns)
        val otherCount = turns.count { it.speaker != Speaker.ME }
        return inferEncoded(encoded, sf, turns.size, otherCount)
    }

    override fun inferEncoded(
        encoded: EncodedDialogue,
        structFeatures: FloatArray,
        turnCount: Int,
        otherTurnCount: Int,
    ): InferenceOutput {
        val t0 = System.nanoTime()
        val tensors = HashMap<String, OnnxTensor>(5)
        try {
            tensors["input_ids"] = OnnxTensor.createTensor(env, arrayOf(encoded.inputIds))
            tensors["token_type_ids"] = OnnxTensor.createTensor(env, arrayOf(encoded.tokenTypeIds))
            tensors["target_mask"] = OnnxTensor.createTensor(env, arrayOf(encoded.targetMask))
            tensors["last_target_mask"] = OnnxTensor.createTensor(env, arrayOf(encoded.lastTargetMask))
            tensors["struct_features"] = OnnxTensor.createTensor(env, arrayOf(structFeatures))

            session.run(tensors).use { result ->
                val eng = sigmoid(extractVector(result, "engage_logit")[0])
                val closing = sigmoid(extractVector(result, "closing_logit")[0])
                val warmth = sigmoid(extractVector(result, "warmth_logit")[0]) * 100f
                val sarcasm = sigmoid(extractVector(result, "sarcasm_logit")[0])
                val tierProbs = softmax(extractVector(result, "tier_logits"))
                if (tierProbs.size != TIER_CENTERS.size) {
                    throw IllegalStateException("tier 输出维度异常：${tierProbs.size}")
                }
                var tierExpected = 0f
                for (i in TIER_CENTERS.indices) {
                    tierExpected += tierProbs[i] * TIER_CENTERS[i]
                }

                val preGateScore = (blendAlpha * eng * 100f + (1f - blendAlpha) * tierExpected).coerceIn(0f, 100f)
                var gatedScore = preGateScore
                var closingGated = false
                var sarcasmGated = false

                if (closing >= 0.65f) {
                    val cap = 41f - 10f * ((closing - 0.65f) / 0.35f).coerceIn(0f, 1f)
                    if (gatedScore > cap) {
                        gatedScore = cap
                        closingGated = true
                    }
                } else if (closing >= 0.50f) {
                    val cap = 44f - 3f * (closing - 0.50f) / 0.15f
                    if (gatedScore > cap) {
                        gatedScore = cap
                        closingGated = true
                    }
                }

                if (sarcasm >= 0.65f) {
                    if (gatedScore > 39f) {
                        gatedScore = 39f
                        sarcasmGated = true
                    }
                }

                val gateReason = when {
                    closingGated && sarcasmGated -> GateReason.BOTH
                    closingGated -> GateReason.CLOSING
                    sarcasmGated -> GateReason.SARCASM
                    else -> GateReason.NONE
                }

                val finalScore = gatedScore.coerceIn(0f, 100f)
                val inferMs = (System.nanoTime() - t0) / 1e6

                return InferenceOutput(
                    engagementScore = finalScore,
                    warmthScore = warmth.coerceIn(0f, 100f),
                    closingProb = closing.coerceIn(0f, 1f),
                    sarcasmProb = sarcasm.coerceIn(0f, 1f),
                    rawPreGateScore = preGateScore,
                    gateReason = gateReason,
                    turnCount = turnCount,
                    otherTurnCount = otherTurnCount,
                    tokenCount = encoded.inputIds.size,
                    inferenceMs = inferMs,
                    modelVersion = modelVersion,
                )
            }
        } finally {
            tensors.values.forEach { it.close() }
        }
    }

    fun diagnosticsSummary(): String =
        "输入：${session.inputNames}\n输出：${session.outputNames}\n词表：${tokenizer.vocabSize} · 线程：$intraOpThreads · 拷贝：${"%.1f".format(copyMs)}ms · Session：${"%.1f".format(sessionMs)}ms"

    private fun extractVector(result: OrtSession.Result, canonicalName: String): FloatArray {
        val mapped = resolveOutputName(canonicalName)
        val raw = result.get(mapped)
            .orElseThrow { IllegalStateException("缺少模型输出：$canonicalName") }
            .value
        return when (raw) {
            is FloatArray -> raw
            is Array<*> -> {
                val first = raw.firstOrNull() as? FloatArray
                    ?: throw IllegalStateException("模型输出维度异常：$canonicalName")
                first
            }
            else -> throw IllegalStateException("不支持的输出类型：$canonicalName / ${raw?.javaClass?.simpleName}")
        }
    }

    private fun resolveOutputName(canonical: String): String =
        outputNameMap[canonical] ?: resolveOutputNameUncached(canonical)

    private fun resolveOutputNameUncached(canonical: String): String {
        val prefix = when (canonical) {
            "engage_logit" -> "engage_logit_sq_"
            "tier_logits" -> "tier_head_bias_"
            "closing_logit" -> "closing_logit_sq_"
            "warmth_logit" -> "warmth_logit_sq_"
            "sarcasm_logit" -> "sarcasm_logit_sq_"
            else -> canonical
        }
        return session.outputNames.firstOrNull { it == canonical || it.startsWith(prefix) }
            ?: throw IllegalStateException("模型输出映射失败：$canonical")
    }

    override fun close() {
        runCatching { session.close() }
    }

    private fun readAssetBytes(context: Context, name: String): ByteArray =
        context.assets.open(name).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }

    private fun readOrComputeSha256Prefix(context: Context, file: File): String {
        val fileLen = file.length()
        val fileMtime = file.lastModified()
        val prefs = context.getSharedPreferences(MODEL_CACHE_PREFS, Context.MODE_PRIVATE)
        val cachedLen = prefs.getLong(KEY_FILE_LEN, -1L)
        val cachedMtime = prefs.getLong(KEY_FILE_MTIME, -1L)
        val cachedSha = prefs.getString(KEY_SHA_PREFIX, null)
        if (cachedLen == fileLen && cachedMtime == fileMtime && !cachedSha.isNullOrEmpty()) {
            return cachedSha
        }
        val computed = computeSha256Prefix(file)
        prefs.edit()
            .putLong(KEY_FILE_LEN, fileLen)
            .putLong(KEY_FILE_MTIME, fileMtime)
            .putString(KEY_SHA_PREFIX, computed)
            .apply()
        return computed
    }

    private fun computeSha256Prefix(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(65536)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().take(6).joinToString("") { "%02x".format(it) }
    }

    private fun sigmoid(x: Float): Float {
        val clamped = x.toDouble().coerceIn(-80.0, 80.0)
        return (1.0 / (1.0 + exp(-clamped))).toFloat()
    }

    private fun softmax(logits: FloatArray): FloatArray {
        val maxVal = logits.maxOrNull() ?: 0f
        val probs = FloatArray(logits.size)
        var sum = 0f
        for (i in logits.indices) {
            val v = exp((logits[i] - maxVal).toDouble()).toFloat()
            probs[i] = v
            sum += v
        }
        if (sum > 0f) {
            for (i in probs.indices) probs[i] /= sum
        }
        return probs
    }
}
