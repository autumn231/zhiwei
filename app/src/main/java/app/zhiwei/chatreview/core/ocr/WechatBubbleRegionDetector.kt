package app.zhiwei.chatreview.core.ocr

import android.graphics.Bitmap
import app.zhiwei.chatreview.core.model.Speaker
import kotlin.math.max
import kotlin.math.min

data class DetectedBubbleRegion(
    val id: Int,
    val box: BoxRect,
    val safeInnerBox: BoxRect,
    val speaker: Speaker,
)

/**
 * Fast color-mask WeChat chat-bubble detector supporting light and dark themes.
 * Uses strided row-batch pixel scanning (2px stride) to keep post-processing fast (<25ms on ARM64)
 * while producing accurate bubble bounding boxes for bubble-anchored multi-line segmentation and
 * border-safe Rec cropping.
 */
object WechatBubbleRegionDetector {

    private const val MASK_OTHER: Byte = 1
    private const val MASK_ME: Byte = 2

    fun detect(
        bitmap: Bitmap,
        profile: ScreenshotThemeProfile,
        clipTopBar: Boolean = true,
        clipBottomBar: Boolean = true,
    ): List<DetectedBubbleRegion> {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 120 || h < 200) return emptyList()

        val chatTop = if (clipTopBar) (h * 0.115f).toInt().coerceIn(0, h - 1) else 0
        val chatBottom = if (clipBottomBar) (h * 0.895f).toInt().coerceIn(chatTop + 1, h) else h
        // Exclude left/right avatar columns (13.5% .. 86.5%)
        val xStart = (w * 0.135f).toInt().coerceIn(0, w - 1)
        val xEnd = (w * 0.865f).toInt().coerceIn(xStart + 1, w)

        val stride = if (w >= 720) 2 else 1
        val gridW = (xEnd - xStart + stride - 1) / stride
        val gridH = (chatBottom - chatTop + stride - 1) / stride
        if (gridW <= 4 || gridH <= 4) return emptyList()

        val mask = ByteArray(gridW * gridH)
        val rowBuf = IntArray(xEnd - xStart)
        val isDark = profile.isDarkMode
        val darkMinLum = (profile.canvasLuminance + 10).coerceAtLeast(24)

        for (gy in 0 until gridH) {
            val py = (chatTop + gy * stride).coerceAtMost(chatBottom - 1)
            bitmap.getPixels(rowBuf, 0, xEnd - xStart, xStart, py, xEnd - xStart, 1)
            val maskRowOff = gy * gridW
            for (gx in 0 until gridW) {
                val pxOff = (gx * stride).coerceAtMost(rowBuf.size - 1)
                val c = rowBuf[pxOff]
                if (OcrImagePreprocessor.isWechatGreenPixel(c, isDark)) {
                    mask[maskRowOff + gx] = MASK_ME
                } else {
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    val isOtherBubble = if (!isDark) {
                        r >= 242 && g >= 242 && b >= 242
                    } else {
                        val lum = (299 * r + 587 * g + 114 * b) / 1000
                        val chroma = max(r, max(g, b)) - min(r, min(g, b))
                        chroma <= 18 && lum in darkMinLum..88
                    }
                    if (isOtherBubble) {
                        mask[maskRowOff + gx] = MASK_OTHER
                    }
                }
            }
        }

        // Fill short horizontal text-stroke gaps inside bubbles on the coarse grid so dark/light
        // glyphs inside a bubble never fragment a single bubble into multiple components.
        val maxGapGrid = max(4, (w * 0.032f / stride).toInt())
        for (gy in 0 until gridH) {
            val rowOff = gy * gridW
            fillHorizontalGaps(mask, rowOff, gridW, MASK_ME, maxGapGrid)
            fillHorizontalGaps(mask, rowOff, gridW, MASK_OTHER, maxGapGrid)
        }

        val total = gridW * gridH
        val visited = BooleanArray(total)
        val queue = IntArray(total)
        val regions = ArrayList<DetectedBubbleRegion>(16)

        val minBubbleW = max(44, (w * 0.055f).toInt())
        val minBubbleH = max(36, (h * 0.018f).toInt())
        val maxBubbleW = (w * 0.74f).toInt()
        val insetX = max(6, (w * 0.008f).toInt())
        val insetY = max(4, (h * 0.0025f).toInt())
        var nextId = 1

        for (gy in 0 until gridH) {
            val rowOff = gy * gridW
            for (gx in 0 until gridW) {
                val startIdx = rowOff + gx
                val label = mask[startIdx]
                if (label == 0.toByte() || visited[startIdx]) continue

                var qHead = 0
                var qTail = 0
                queue[qTail++] = startIdx
                visited[startIdx] = true

                var minGx = gx
                var maxGx = gx
                var minGy = gy
                var maxGy = gy
                var count = 0

                while (qHead < qTail) {
                    val cur = queue[qHead++]
                    val cy = cur / gridW
                    val cx = cur - cy * gridW
                    count++

                    if (cx < minGx) minGx = cx
                    if (cx > maxGx) maxGx = cx
                    if (cy < minGy) minGy = cy
                    if (cy > maxGy) maxGy = cy

                    if (cx > 0) {
                        val n = cur - 1
                        if (!visited[n] && mask[n] == label) {
                            visited[n] = true
                            queue[qTail++] = n
                        }
                    }
                    if (cx + 1 < gridW) {
                        val n = cur + 1
                        if (!visited[n] && mask[n] == label) {
                            visited[n] = true
                            queue[qTail++] = n
                        }
                    }
                    if (cy > 0) {
                        val n = cur - gridW
                        if (!visited[n] && mask[n] == label) {
                            visited[n] = true
                            queue[qTail++] = n
                        }
                    }
                    if (cy + 1 < gridH) {
                        val n = cur + gridW
                        if (!visited[n] && mask[n] == label) {
                            visited[n] = true
                            queue[qTail++] = n
                        }
                    }
                }

                val left = (xStart + minGx * stride).coerceIn(0, w - 1)
                val top = (chatTop + minGy * stride).coerceIn(0, h - 1)
                val right = (xStart + (maxGx + 1) * stride).coerceIn(left + 1, w)
                val bottom = (chatTop + (maxGy + 1) * stride).coerceIn(top + 1, h)
                val bw = right - left
                val bh = bottom - top
                if (bw < minBubbleW || bh < minBubbleH || bw > maxBubbleW) continue

                val gridBoxArea = (maxGx - minGx + 1) * (maxGy - minGy + 1)
                val fillRatio = count.toFloat() / max(1, gridBoxArea).toFloat()
                if (fillRatio < 0.32f) continue

                val speaker = if (label == MASK_ME) Speaker.ME else Speaker.OTHER
                // Sanity anchor check: right bubbles sit toward right side, left bubbles toward left side
                if (speaker == Speaker.ME && right < w * 0.52f) continue
                if (speaker == Speaker.OTHER && left > w * 0.48f) continue

                val box = BoxRect(left, top, right, bottom)
                val innerLeft = (left + insetX).coerceAtMost(right - 4)
                val innerRight = (right - insetX).coerceAtLeast(innerLeft + 4)
                val innerTop = (top + insetY).coerceAtMost(bottom - 4)
                val innerBottom = (bottom - insetY).coerceAtLeast(innerTop + 4)
                val safeInner = BoxRect(innerLeft, innerTop, innerRight, innerBottom)

                regions.add(
                    DetectedBubbleRegion(
                        id = nextId++,
                        box = box,
                        safeInnerBox = safeInner,
                        speaker = speaker,
                    ),
                )
            }
        }

        regions.sortWith(compareBy<DetectedBubbleRegion> { it.box.top }.thenBy { it.box.left })
        return regions
    }

    /**
     * Finds the bubble region enclosing a text box (by center inclusion or >= 55% area overlap).
     */
    fun findContainingBubble(
        box: BoxRect,
        regions: List<DetectedBubbleRegion>,
    ): DetectedBubbleRegion? {
        if (regions.isEmpty()) return null
        val cx = box.centerX
        val cy = box.centerY
        val boxArea = max(1, box.width * box.height).toFloat()

        var best: DetectedBubbleRegion? = null
        var bestOverlap = 0f

        for (region in regions) {
            val rb = region.box
            // Allow small vertical tolerance (4px) for tight single-line bubbles
            if (cx >= rb.left - 4f && cx <= rb.right + 4f && cy >= rb.top - 4f && cy <= rb.bottom + 4f) {
                return region
            }
            val interW = (min(box.right, rb.right) - max(box.left, rb.left)).coerceAtLeast(0)
            val interH = (min(box.bottom, rb.bottom) - max(box.top, rb.top)).coerceAtLeast(0)
            val ratio = (interW * interH).toFloat() / boxArea
            if (ratio >= 0.55f && ratio > bestOverlap) {
                bestOverlap = ratio
                best = region
            }
        }
        return best
    }

    private fun fillHorizontalGaps(
        mask: ByteArray,
        rowOff: Int,
        gridW: Int,
        target: Byte,
        maxGap: Int,
    ) {
        var lastIdx = -1
        for (x in 0 until gridW) {
            if (mask[rowOff + x] == target) {
                if (lastIdx >= 0 && x - lastIdx in 2..maxGap) {
                    for (fill in (lastIdx + 1) until x) {
                        if (mask[rowOff + fill] == 0.toByte()) {
                            mask[rowOff + fill] = target
                        }
                    }
                }
                lastIdx = x
            }
        }
    }
}
