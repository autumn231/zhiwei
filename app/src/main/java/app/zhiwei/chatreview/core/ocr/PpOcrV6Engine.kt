package app.zhiwei.chatreview.core.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStreamReader
import java.nio.FloatBuffer
import java.nio.charset.StandardCharsets
import kotlin.math.max
import kotlin.math.min

data class PpOcrRecognizedLine(
    val text: String,
    val box: BoxRect,
    val detScore: Float,
    val recScore: Float,
    val bubbleRegionId: Int? = null,
)

/**
 * Pure-Kotlin on-device PP-OCRv6 tiny engine reusing the bundled ONNX Runtime 1.22.0:
 * - Assets: `assets/ppocrv6/det.onnx`, `assets/ppocrv6/rec.onnx`, `assets/ppocrv6/dict.txt`
 * - Det: BGR ImageNet normalization, longest side <= 1280 (multiples of 32), official DBPostProcess
 * - Rec: fixed height 48, dynamic width sorted in batches of 6, BGR (v/127.5 - 1), CTCLabelDecode
 * - Implements [AutoCloseable] so callers close sessions right after import to avoid concurrent
 *   memory peaks with the W4A32 favorability inference session.
 */
class PpOcrV6Engine(context: Context) : AutoCloseable {

    companion object {
        const val ASSET_DIR = "ppocrv6"
        const val DET_ASSET = "$ASSET_DIR/det.onnx"
        const val REC_ASSET = "$ASSET_DIR/rec.onnx"
        const val DICT_ASSET = "$ASSET_DIR/dict.txt"

        private const val REC_BATCH_SIZE = 6

        // Det ImageNet mean/std applied to BGR channels (matches official PP-OCRv6 inference.yml)
        private const val DET_MEAN_0 = 0.485f
        private const val DET_MEAN_1 = 0.456f
        private const val DET_MEAN_2 = 0.406f
        private const val DET_STD_0 = 0.229f
        private const val DET_STD_1 = 0.224f
        private const val DET_STD_2 = 0.225f
        private const val DET_SCALE_0 = (1f / 255f) / DET_STD_0
        private const val DET_SCALE_1 = (1f / 255f) / DET_STD_1
        private const val DET_SCALE_2 = (1f / 255f) / DET_STD_2
        private const val DET_BIAS_0 = DET_MEAN_0 / DET_STD_0
        private const val DET_BIAS_1 = DET_MEAN_1 / DET_STD_1
        private const val DET_BIAS_2 = DET_MEAN_2 / DET_STD_2
    }

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val detSession: OrtSession
    private val recSession: OrtSession
    private val detInputName: String
    private val recInputName: String
    private val dict: List<String>

    val sessionInitMs: Double

    init {
        val t0 = System.nanoTime()
        val appCtx = context.applicationContext
        val modelDir = File(appCtx.filesDir, ASSET_DIR).apply { mkdirs() }

        val detFile = ensureAssetCopied(appCtx, DET_ASSET, File(modelDir, "det.onnx"))
        val recFile = ensureAssetCopied(appCtx, REC_ASSET, File(modelDir, "rec.onnx"))
        dict = loadDictionary(appCtx, DICT_ASSET)

        val threads = minOf(4, maxOf(2, Runtime.getRuntime().availableProcessors() / 2))
        val detOpts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val recOpts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        try {
            detSession = env.createSession(detFile.absolutePath, detOpts)
            recSession = env.createSession(recFile.absolutePath, recOpts)
        } finally {
            detOpts.close()
            recOpts.close()
        }
        detInputName = detSession.inputNames.firstOrNull() ?: "x"
        recInputName = recSession.inputNames.firstOrNull() ?: "x"
        sessionInitMs = (System.nanoTime() - t0) / 1e6
    }

    fun detectAndRecognize(
        bitmap: Bitmap,
        bubbleRegions: List<DetectedBubbleRegion> = emptyList(),
    ): List<PpOcrRecognizedLine> {
        val detectedBoxes = detectTextBoxes(bitmap)
        if (detectedBoxes.isEmpty()) return emptyList()
        return recognizeDetectedBoxes(bitmap, detectedBoxes, bubbleRegions)
    }

    fun detectTextBoxes(bitmap: Bitmap): List<DetectedTextBox> {
        val origW = bitmap.width
        val origH = bitmap.height
        if (origW <= 0 || origH <= 0) return emptyList()

        val (resizeW, resizeH) = PpOcrV6PostProcessor.computeDetResizeDimensions(origW, origH)
        val scaled = if (resizeW == origW && resizeH == origH) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, resizeW, resizeH, true)
        }

        val pixelCount = resizeW * resizeH
        val pixels = IntArray(pixelCount)
        try {
            scaled.getPixels(pixels, 0, resizeW, 0, 0, resizeW, resizeH)
        } finally {
            if (scaled !== bitmap && !scaled.isRecycled) {
                scaled.recycle()
            }
        }

        val inputData = FloatArray(3 * pixelCount)
        val plane1 = pixelCount
        val plane2 = 2 * pixelCount

        for (i in 0 until pixelCount) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            // BGR channel order using precomputed FMA constants
            inputData[i] = b * DET_SCALE_0 - DET_BIAS_0
            inputData[plane1 + i] = g * DET_SCALE_1 - DET_BIAS_1
            inputData[plane2 + i] = r * DET_SCALE_2 - DET_BIAS_2
        }

        val shape = longArrayOf(1L, 3L, resizeH.toLong(), resizeW.toLong())
        val probMap: FloatArray = OnnxTensor.createTensor(env, FloatBuffer.wrap(inputData), shape).use { tensor ->
            detSession.run(mapOf(detInputName to tensor)).use { result ->
                val outTensor = result[0] as OnnxTensor
                val fb = outTensor.floatBuffer
                val arr = FloatArray(fb.remaining())
                fb.get(arr)
                arr
            }
        }

        return PpOcrV6PostProcessor.extractDetBoxes(
            probMap = probMap,
            mapWidth = resizeW,
            mapHeight = resizeH,
            origWidth = origW,
            origHeight = origH,
        )
    }

    private fun recognizeDetectedBoxes(
        bitmap: Bitmap,
        detectedBoxes: List<DetectedTextBox>,
        bubbleRegions: List<DetectedBubbleRegion>,
    ): List<PpOcrRecognizedLine> {
        val w = bitmap.width
        val h = bitmap.height
        val recH = PpOcrV6PostProcessor.REC_INPUT_HEIGHT

        data class RecJob(
            val det: DetectedTextBox,
            val cropBox: BoxRect,
            val targetW: Int,
            val bubbleRegionId: Int?,
        )

        val jobs = detectedBoxes.map { det ->
            val containing = WechatBubbleRegionDetector.findContainingBubble(det.box, bubbleRegions)
            val cropBox = PpOcrV6PostProcessor.computeSafeRecCropBox(
                detBox = det.box,
                imageWidth = w,
                imageHeight = h,
                safeBubbleInnerBox = containing?.safeInnerBox,
            )
            val targetW = PpOcrV6PostProcessor.computeRecTargetWidth(cropBox.width, cropBox.height)
            RecJob(
                det = det,
                cropBox = cropBox,
                targetW = targetW,
                bubbleRegionId = containing?.id,
            )
        }.sortedBy { it.targetW }

        val recognized = ArrayList<PpOcrRecognizedLine>(jobs.size)
        val cropPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        val srcRect = Rect()
        val dstRect = Rect()
        var reusableCropPixels = IntArray(0)
        var start = 0
        while (start < jobs.size) {
            val end = min(start + REC_BATCH_SIZE, jobs.size)
            val batch = jobs.subList(start, end)
            val batchSize = batch.size
            val batchW = max(16, batch.maxOf { it.targetW })
            val planeSize = recH * batchW
            val singleImageSize = 3 * planeSize
            val batchInput = FloatArray(batchSize * singleImageSize)
            if (reusableCropPixels.size < planeSize) {
                reusableCropPixels = IntArray(planeSize)
            }

            for (bIdx in batch.indices) {
                val job = batch[bIdx]
                val cb = job.cropBox
                val resizedCrop = Bitmap.createBitmap(job.targetW, recH, Bitmap.Config.ARGB_8888)
                try {
                    srcRect.set(cb.left, cb.top, cb.right, cb.bottom)
                    dstRect.set(0, 0, job.targetW, recH)
                    Canvas(resizedCrop).drawBitmap(bitmap, srcRect, dstRect, cropPaint)
                    resizedCrop.getPixels(reusableCropPixels, 0, job.targetW, 0, 0, job.targetW, recH)
                } finally {
                    if (!resizedCrop.isRecycled) resizedCrop.recycle()
                }

                val imgOff = bIdx * singleImageSize
                val plane1 = imgOff + planeSize
                val plane2 = imgOff + 2 * planeSize
                val inv1275 = 1f / 127.5f

                for (y in 0 until recH) {
                    val srcRow = y * job.targetW
                    val dstRow = y * batchW
                    for (x in 0 until job.targetW) {
                        val c = reusableCropPixels[srcRow + x]
                        val r = ((c shr 16) and 0xFF) * inv1275 - 1f
                        val g = ((c shr 8) and 0xFF) * inv1275 - 1f
                        val b = (c and 0xFF) * inv1275 - 1f
                        val dst = dstRow + x
                        batchInput[imgOff + dst] = b
                        batchInput[plane1 + dst] = g
                        batchInput[plane2 + dst] = r
                    }
                }
            }

            val shape = longArrayOf(batchSize.toLong(), 3L, recH.toLong(), batchW.toLong())
            OnnxTensor.createTensor(env, FloatBuffer.wrap(batchInput), shape).use { tensor ->
                recSession.run(mapOf(recInputName to tensor)).use { result ->
                    val outTensor = result[0] as OnnxTensor
                    val outShape = outTensor.info.shape
                    val timeSteps = outShape[1].toInt()
                    val numClasses = outShape[2].toInt()
                    val fb = outTensor.floatBuffer
                    val outArr = FloatArray(fb.remaining())
                    fb.get(outArr)

                    val stridePerBatch = timeSteps * numClasses
                    for (bIdx in batch.indices) {
                        val decoded = PpOcrV6PostProcessor.decodeCtc(
                            probs = outArr,
                            batchOffset = bIdx * stridePerBatch,
                            timeSteps = timeSteps,
                            numClasses = numClasses,
                            dict = dict,
                        )
                        if (decoded.text.isNotEmpty() && decoded.confidence >= PpOcrV6PostProcessor.REC_MIN_CONFIDENCE) {
                            val job = batch[bIdx]
                            recognized.add(
                                PpOcrRecognizedLine(
                                    text = decoded.text,
                                    box = job.det.box,
                                    detScore = job.det.detScore,
                                    recScore = decoded.confidence,
                                    bubbleRegionId = job.bubbleRegionId,
                                ),
                            )
                        }
                    }
                }
            }

            start = end
        }

        recognized.sortWith(compareBy<PpOcrRecognizedLine> { it.box.top }.thenBy { it.box.left })
        return recognized
    }

    override fun close() {
        runCatching { detSession.close() }
        runCatching { recSession.close() }
    }

    private fun ensureAssetCopied(context: Context, assetPath: String, destFile: File): File {
        val assetSize = context.assets.open(assetPath).use { it.available().toLong() }
        if (destFile.exists() && destFile.length() == assetSize && assetSize > 0L) {
            return destFile
        }
        val tmpFile = File(destFile.parentFile, "${destFile.name}.tmp")
        context.assets.open(assetPath).use { input ->
            FileOutputStream(tmpFile).use { output ->
                val buf = ByteArray(1 shl 18)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                }
                output.fd.sync()
            }
        }
        if (destFile.exists()) destFile.delete()
        if (!tmpFile.renameTo(destFile)) {
            throw IOException("OCR 模型落盘失败：$assetPath")
        }
        return destFile
    }

    private fun loadDictionary(context: Context, assetPath: String): List<String> {
        val list = ArrayList<String>(7000)
        context.assets.open(assetPath).use { input ->
            BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    list.add(line)
                }
            }
        }
        if (list.isEmpty()) {
            throw IOException("OCR 字典为空：$assetPath")
        }
        return list
    }
}
