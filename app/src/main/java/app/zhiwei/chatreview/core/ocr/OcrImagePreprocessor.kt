package app.zhiwei.chatreview.core.ocr

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class ScreenshotThemeProfile(
    val isDarkMode: Boolean,
    val canvasLuminance: Int,
)

data class Pass1PreparedBitmap(
    val bitmap: Bitmap,
    val scaleX: Float,
    val scaleY: Float,
    val owned: Boolean,
)

/**
 * Pure, artifact-free image preprocessing for WeChat light/dark screenshots:
 * - Detects dark-mode themes (#111111 canvas, #2C2C2C left bubbles, #28B561/#3EB575 right bubbles)
 * - Uses interior-only green-bubble detection (pixels enclosed by green on both sides) so dark
 *   canvas pixels outside green bubbles invert cleanly to white with zero dark-border artifacts
 * - Uses native 1.0x pure linear inversion on standard-sized text (avoiding fractional 1.5x blur)
 *   and exact 2.0x integer upscaling on small/compressed lines (< 32px) for dense CJK accuracy.
 */
object OcrImagePreprocessor {

    fun luminanceOf(pixel: Int): Int {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return (299 * r + 587 * g + 114 * b) / 1000
    }

    fun isWechatGreenPixel(pixel: Int, isDarkMode: Boolean): Boolean {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return if (isDarkMode) {
            g >= 110 && g - r >= 20 && g - b >= 18
        } else {
            g >= 180 && g - r >= 25 && g - b >= 35
        }
    }

    fun detectThemeProfile(bitmap: Bitmap): ScreenshotThemeProfile {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return ScreenshotThemeProfile(isDarkMode = false, canvasLuminance = 237)

        val cols = 16
        val rows = 24
        val yStart = (h * 0.12f).toInt().coerceIn(0, h - 1)
        val yEnd = (h * 0.88f).toInt().coerceIn(yStart + 1, h)
        val xStart = (w * 0.02f).toInt().coerceIn(0, w - 1)
        val xEnd = (w * 0.98f).toInt().coerceIn(xStart + 1, w)

        val lums = IntArray(cols * rows)
        var count = 0
        for (ry in 0 until rows) {
            val py = yStart + (ry * (yEnd - yStart)) / rows
            for (cx in 0 until cols) {
                val px = xStart + (cx * (xEnd - xStart)) / cols
                lums[count++] = luminanceOf(bitmap.getPixel(px.coerceIn(0, w - 1), py.coerceIn(0, h - 1)))
            }
        }
        lums.sort(0, count)
        val median = lums[count / 2]
        val isDark = median < 90
        val canvasLum = if (isDark) lums[count / 4] else lums[(count * 3) / 4]
        return ScreenshotThemeProfile(isDarkMode = isDark, canvasLuminance = canvasLum)
    }

    /**
     * Smoothly normalizes a dark-mode screenshot into dark-strokes-on-light-background:
     * - Detects pixels STRICTLY inside a WeChat dark-mode green bubble (green pixel itself, OR
     *   enclosed horizontally between green pixels within +-36px on the same row). This prevents
     *   dark-border halos on the #111111 canvas outside green bubbles.
     * - Inside green bubbles: preserves dark text strokes and smoothly lifts green bg to near-white.
     * - Outside green bubbles (dark-gray #2C2C2C bubbles with light text): pure linear inversion
     *   (255 - lum) with zero sharpening or percentile clipping.
     */
    fun normalizeDarkModeSmooth(bitmap: Bitmap, scaleFactor: Float = 1f): Pass1PreparedBitmap {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val isGreen = BooleanArray(w * h) { i -> isWechatGreenPixel(pixels[i], isDarkMode = true) }
        val insideGreenBubble = BooleanArray(w * h)
        val maxStrokeGap = 36

        // Horizontal enclosure check per row: a dark stroke pixel inside a green bubble always has
        // green pixels within maxStrokeGap on BOTH its left and right.
        for (y in 0 until h) {
            val rowOff = y * w
            var lastGreenLeft = -1
            for (x in 0 until w) {
                if (isGreen[rowOff + x]) {
                    if (lastGreenLeft >= 0 && x - lastGreenLeft <= maxStrokeGap) {
                        for (fillX in lastGreenLeft..x) {
                            insideGreenBubble[rowOff + fillX] = true
                        }
                    } else {
                        insideGreenBubble[rowOff + x] = true
                    }
                    lastGreenLeft = x
                }
            }
        }

        val outPixels = IntArray(w * h)
        for (i in pixels.indices) {
            val lum = luminanceOf(pixels[i])
            val outLum = if (insideGreenBubble[i]) {
                // Dark text (#111111 lum~17 -> 28) on dark-mode green (#3EB575 lum~138 -> 235)
                ((lum * 170) / 100).coerceIn(0, 242)
            } else {
                // Pure linear inversion: preserves exact anti-aliasing curve with zero stroke distortion
                (255 - lum).coerceIn(0, 255)
            }
            outPixels[i] = Color.rgb(outLum, outLum, outLum)
        }

        val normalized = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        normalized.setPixels(outPixels, 0, w, 0, 0, w, h)

        val clampedScale = min(scaleFactor, min(2.0f, 4096f / max(1, h).toFloat()))
        if (clampedScale > 1.05f) {
            val targetW = (w * clampedScale).roundToInt().coerceAtLeast(w)
            val targetH = (h * clampedScale).roundToInt().coerceAtLeast(h)
            val scaled = Bitmap.createScaledBitmap(normalized, targetW, targetH, true)
            if (scaled != normalized) normalized.recycle()
            return Pass1PreparedBitmap(
                bitmap = scaled,
                scaleX = targetW.toFloat() / w.toFloat(),
                scaleY = targetH.toFloat() / h.toFloat(),
                owned = true,
            )
        }

        return Pass1PreparedBitmap(bitmap = normalized, scaleX = 1f, scaleY = 1f, owned = true)
    }

    /**
     * Prepares a polarity-normalized full-page bitmap for OCR callers requiring dark-on-light input:
     * - Light mode: returns original unmodified bitmap (scale 1.0)
     * - Dark mode: applies native-resolution 1.0x smooth polarity normalization (or 2.0x exact integer
     *   upscale only for very narrow screenshots < 720px wide) to avoid fractional-scale phase blur.
     */
    fun preparePass1Bitmap(bitmap: Bitmap, profile: ScreenshotThemeProfile): Pass1PreparedBitmap {
        if (!profile.isDarkMode) {
            return Pass1PreparedBitmap(bitmap = bitmap, scaleX = 1f, scaleY = 1f, owned = false)
        }
        val desiredScale = if (bitmap.width < 720) 2.0f else 1.0f
        return normalizeDarkModeSmooth(bitmap, scaleFactor = desiredScale)
    }

    /**
     * Triggers targeted 2x integer upscaled refinement for dark-mode chat lines (white-on-dark-gray
     * bubbles prone to dense-CJK confusion like 错->锚), small/compressed lines (< 32px height),
     * or isolated dark bubbles inside a light/custom-wallpaper screenshot.
     */
    fun shouldRefineLine(
        original: Bitmap,
        origBox: BoxRect,
        profile: ScreenshotThemeProfile,
    ): Boolean {
        if (profile.isDarkMode || origBox.height < 32) return true
        val bgLum = sampleBoxBorderLuminance(original, origBox)
        return bgLum < 110
    }

    /**
     * Builds a clean 2x integer-upscaled crop for small or isolated dark bubbles:
     * - Pure linear inversion if light-on-dark (no sharpening, no percentile clipping)
     * - Exact 2x integer scale + matching quiet-zone border.
     */
    fun buildLineRefinementCrop(
        original: Bitmap,
        origBox: BoxRect,
    ): Bitmap? {
        val w = original.width
        val h = original.height
        if (w <= 0 || h <= 0) return null

        val padX = max(14, (origBox.height * 0.45f).roundToInt())
        val padY = max(6, (origBox.height * 0.22f).roundToInt())
        val x0 = (origBox.left - padX).coerceIn(0, w - 1)
        val y0 = (origBox.top - padY).coerceIn(0, h - 1)
        val x1 = (origBox.right + padX).coerceIn(x0 + 1, w)
        val y1 = (origBox.bottom + padY).coerceIn(y0 + 1, h)
        val cropW = x1 - x0
        val cropH = y1 - y0
        if (cropW < 8 || cropH < 8) return null

        val bgLum = sampleBoxBorderLuminance(original, origBox)
        val isLightOnDark = bgLum < 115

        val rawCrop = Bitmap.createBitmap(original, x0, y0, cropW, cropH)
        val targetW = (cropW * 2).coerceIn(cropW, 2200)
        val targetH = (cropH * 2).coerceIn(cropH, 480)

        val upscaled = try {
            Bitmap.createScaledBitmap(rawCrop, targetW, targetH, true)
        } finally {
            if (!rawCrop.isRecycled) rawCrop.recycle()
        }

        val pixels = IntArray(targetW * targetH)
        upscaled.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
        for (i in pixels.indices) {
            val lum = luminanceOf(pixels[i])
            val outV = if (isLightOnDark) (255 - lum) else lum
            pixels[i] = Color.rgb(outV, outV, outV)
        }
        upscaled.setPixels(pixels, 0, targetW, 0, 0, targetW, targetH)

        val bgFill = if (isLightOnDark) (255 - bgLum).coerceIn(200, 248) else bgLum.coerceIn(220, 250)
        val border = 24
        val padded = Bitmap.createBitmap(targetW + border * 2, targetH + border * 2, Bitmap.Config.ARGB_8888)
        padded.eraseColor(Color.rgb(bgFill, bgFill, bgFill))
        val canvas = android.graphics.Canvas(padded)
        canvas.drawBitmap(upscaled, border.toFloat(), border.toFloat(), null)
        if (!upscaled.isRecycled) upscaled.recycle()
        return padded
    }

    fun sampleBoxBorderLuminance(bitmap: Bitmap, box: BoxRect): Int {
        val w = bitmap.width
        val h = bitmap.height
        val pad = 6
        val x0 = (box.left - pad).coerceIn(0, w - 1)
        val x1 = (box.right + pad).coerceIn(0, w - 1)
        val y0 = (box.top - pad).coerceIn(0, h - 1)
        val y1 = (box.bottom + pad).coerceIn(0, h - 1)

        val samples = mutableListOf<Int>()
        val stepX = max(1, (x1 - x0) / 8)
        val stepY = max(1, (y1 - y0) / 4)

        var x = x0
        while (x <= x1) {
            samples.add(luminanceOf(bitmap.getPixel(x, y0)))
            samples.add(luminanceOf(bitmap.getPixel(x, y1)))
            x += stepX
        }
        var y = y0
        while (y <= y1) {
            samples.add(luminanceOf(bitmap.getPixel(x0, y)))
            samples.add(luminanceOf(bitmap.getPixel(x1, y)))
            y += stepY
        }
        if (samples.isEmpty()) return 240
        samples.sort()
        return samples[samples.size / 2]
    }
}
