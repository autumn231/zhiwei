package app.zhiwei.chatreview.core.ocr

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class DetectedTextBox(
    val box: BoxRect,
    val detScore: Float,
)

data class DecodedTextLine(
    val text: String,
    val confidence: Float,
)

/**
 * Pure-Kotlin preprocessing geometry, DBPostProcess, Rec crop refinement, and CTCLabelDecode
 * aligned with official PaddlePaddle PP-OCRv6 tiny (`inference.yml`).
 */
object PpOcrV6PostProcessor {

    const val DEFAULT_MAX_SIDE = 1280
    const val DEFAULT_DB_THRESH = 0.2f
    const val DEFAULT_BOX_THRESH = 0.4f
    const val DEFAULT_UNCLIP_RATIO = 1.4f
    const val DEFAULT_MAX_CANDIDATES = 3000
    const val REC_INPUT_HEIGHT = 48
    const val REC_MAX_WIDTH = 1600
    const val REC_MIN_CONFIDENCE = 0.45f

    /**
     * Computes Det input dimensions (multiples of 32, longest side <= [maxSide]).
     */
    fun computeDetResizeDimensions(
        width: Int,
        height: Int,
        maxSide: Int = DEFAULT_MAX_SIDE,
    ): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 32 to 32
        val maxDim = max(width, height)
        val ratio = if (maxDim > maxSide) maxSide.toFloat() / maxDim.toFloat() else 1f
        val rw = ((width * ratio) / 32f).roundToInt().coerceAtLeast(1) * 32
        val rh = ((height * ratio) / 32f).roundToInt().coerceAtLeast(1) * 32
        return rw to rh
    }

    /**
     * Computes Rec dynamic width for fixed height 48, clamped to [16, maxWidth].
     */
    fun computeRecTargetWidth(cropWidth: Int, cropHeight: Int, maxWidth: Int = REC_MAX_WIDTH): Int {
        if (cropWidth <= 0 || cropHeight <= 0) return 16
        val ratio = cropWidth.toFloat() / cropHeight.toFloat()
        return ceil(ratio * REC_INPUT_HEIGHT).toInt().coerceIn(16, maxWidth)
    }

    /**
     * Extracts axis-aligned text boxes from DBNet probability map using 4-connected components,
     * box mean-score filtering, and DBNet unclip expansion (`distance = area * ratio / perimeter`).
     */
    fun extractDetBoxes(
        probMap: FloatArray,
        mapWidth: Int,
        mapHeight: Int,
        origWidth: Int,
        origHeight: Int,
        thresh: Float = DEFAULT_DB_THRESH,
        boxThresh: Float = DEFAULT_BOX_THRESH,
        unclipRatio: Float = DEFAULT_UNCLIP_RATIO,
        maxCandidates: Int = DEFAULT_MAX_CANDIDATES,
    ): List<DetectedTextBox> {
        val total = mapWidth * mapHeight
        if (mapWidth <= 0 || mapHeight <= 0 || probMap.size < total) return emptyList()

        val visited = BooleanArray(total)
        val queue = IntArray(total)
        val candidates = ArrayList<DetectedTextBox>(64)

        val scaleX = origWidth.toFloat() / mapWidth.toFloat()
        val scaleY = origHeight.toFloat() / mapHeight.toFloat()

        for (y in 0 until mapHeight) {
            val rowOff = y * mapWidth
            for (x in 0 until mapWidth) {
                val startIdx = rowOff + x
                if (visited[startIdx] || probMap[startIdx] <= thresh) continue

                var qHead = 0
                var qTail = 0
                queue[qTail++] = startIdx
                visited[startIdx] = true

                var minX = x
                var maxX = x
                var minY = y
                var maxY = y
                var areaPixels = 0

                while (qHead < qTail) {
                    val cur = queue[qHead++]
                    val cy = cur / mapWidth
                    val cx = cur - cy * mapWidth
                    areaPixels++

                    if (cx < minX) minX = cx
                    if (cx > maxX) maxX = cx
                    if (cy < minY) minY = cy
                    if (cy > maxY) maxY = cy

                    if (cx > 0) {
                        val n = cur - 1
                        if (!visited[n] && probMap[n] > thresh) {
                            visited[n] = true
                            queue[qTail++] = n
                        }
                    }
                    if (cx + 1 < mapWidth) {
                        val n = cur + 1
                        if (!visited[n] && probMap[n] > thresh) {
                            visited[n] = true
                            queue[qTail++] = n
                        }
                    }
                    if (cy > 0) {
                        val n = cur - mapWidth
                        if (!visited[n] && probMap[n] > thresh) {
                            visited[n] = true
                            queue[qTail++] = n
                        }
                    }
                    if (cy + 1 < mapHeight) {
                        val n = cur + mapWidth
                        if (!visited[n] && probMap[n] > thresh) {
                            visited[n] = true
                            queue[qTail++] = n
                        }
                    }
                }

                val bw = maxX - minX + 1
                val bh = maxY - minY + 1
                if (bw < 2 || bh < 2 || areaPixels < 4) continue

                // Fast axis-aligned box score (matches PaddleOCR DBPostProcess.box_score_fast)
                var scoreSum = 0f
                for (sy in minY..maxY) {
                    val sRow = sy * mapWidth
                    for (sx in minX..maxX) {
                        scoreSum += probMap[sRow + sx]
                    }
                }
                val boxScore = scoreSum / (bw * bh).toFloat()
                if (boxScore < boxThresh) continue

                val area = (bw * bh).toFloat()
                val perimeter = 2f * (bw + bh).toFloat()
                val distance = (area * unclipRatio) / max(1f, perimeter)

                val ux0 = floor((minX - distance) * scaleX).toInt().coerceIn(0, origWidth - 1)
                val uy0 = floor((minY - distance) * scaleY).toInt().coerceIn(0, origHeight - 1)
                val ux1 = ceil((maxX + 1 + distance) * scaleX).toInt().coerceIn(ux0 + 1, origWidth)
                val uy1 = ceil((maxY + 1 + distance) * scaleY).toInt().coerceIn(uy0 + 1, origHeight)

                val box = BoxRect(ux0, uy0, ux1, uy1)
                if (box.width < 6 || box.height < 6) continue

                candidates.add(DetectedTextBox(box = box, detScore = boxScore))
                if (candidates.size >= maxCandidates) break
            }
            if (candidates.size >= maxCandidates) break
        }

        candidates.sortWith(compareBy<DetectedTextBox> { it.box.top }.thenBy { it.box.left })
        return candidates
    }

    /**
     * Expands a Det text box slightly before Rec cropping to preserve leading thin horizontal
     * strokes (such as line-leading CJK "一"), while strictly clamping inside [safeBubbleInnerBox]
     * when available so bubble borders/tails never enter the crop.
     */
    fun computeSafeRecCropBox(
        detBox: BoxRect,
        imageWidth: Int,
        imageHeight: Int,
        safeBubbleInnerBox: BoxRect? = null,
    ): BoxRect {
        val lineH = max(8, detBox.height)
        val extraLeft = (lineH * 0.35f).roundToInt().coerceIn(4, 24)
        val extraRight = (lineH * 0.16f).roundToInt().coerceIn(2, 16)
        val extraTop = (lineH * 0.08f).roundToInt().coerceIn(1, 8)
        val extraBottom = (lineH * 0.10f).roundToInt().coerceIn(1, 8)

        var left = (detBox.left - extraLeft).coerceIn(0, imageWidth - 1)
        var top = (detBox.top - extraTop).coerceIn(0, imageHeight - 1)
        var right = (detBox.right + extraRight).coerceIn(left + 1, imageWidth)
        var bottom = (detBox.bottom + extraBottom).coerceIn(top + 1, imageHeight)

        if (safeBubbleInnerBox != null) {
            val clampedLeft = max(left, safeBubbleInnerBox.left)
            val clampedRight = min(right, safeBubbleInnerBox.right)
            val clampedTop = max(top, safeBubbleInnerBox.top)
            val clampedBottom = min(bottom, safeBubbleInnerBox.bottom)
            if (clampedRight - clampedLeft >= 8 && clampedBottom - clampedTop >= 8) {
                left = clampedLeft
                right = clampedRight
                top = clampedTop
                bottom = clampedBottom
            }
        }

        return BoxRect(
            left = left.coerceIn(0, imageWidth - 1),
            top = top.coerceIn(0, imageHeight - 1),
            right = right.coerceIn(left + 1, imageWidth),
            bottom = bottom.coerceIn(top + 1, imageHeight),
        )
    }

    /**
     * Standard PaddleOCR CTCLabelDecode on softmax probabilities `[T, numClasses]`:
     * - index 0: CTC blank
     * - index 1..dict.size: character_dict[idx - 1]
     * - index dict.size + 1: space character (' ')
     */
    fun decodeCtc(
        probs: FloatArray,
        batchOffset: Int,
        timeSteps: Int,
        numClasses: Int,
        dict: List<String>,
    ): DecodedTextLine {
        val sb = StringBuilder(timeSteps)
        var prevIdx = -1
        var confSum = 0f
        var charCount = 0
        val spaceIdx = dict.size + 1

        for (t in 0 until timeSteps) {
            val rowOff = batchOffset + t * numClasses
            var bestIdx = 0
            var bestProb = probs[rowOff]
            for (c in 1 until numClasses) {
                val p = probs[rowOff + c]
                if (p > bestProb) {
                    bestProb = p
                    bestIdx = c
                }
            }
            if (bestIdx != prevIdx && bestIdx != 0) {
                when {
                    bestIdx in 1..dict.size -> {
                        sb.append(dict[bestIdx - 1])
                        confSum += bestProb
                        charCount++
                    }
                    bestIdx == spaceIdx -> {
                        sb.append(' ')
                        confSum += bestProb
                        charCount++
                    }
                }
            }
            prevIdx = bestIdx
        }

        val text = sb.toString().trim()
        val avgConf = if (charCount > 0) confSum / charCount.toFloat() else 0f
        return DecodedTextLine(text = text, confidence = avgConf)
    }
}
