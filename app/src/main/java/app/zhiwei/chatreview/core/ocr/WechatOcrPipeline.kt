package app.zhiwei.chatreview.core.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import app.zhiwei.chatreview.core.model.DialogueTurn
import app.zhiwei.chatreview.core.model.FilteredOcrItem
import app.zhiwei.chatreview.core.model.Speaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class ImageBandCandidate(
    val box: BoxRect,
    val side: Speaker,
)

data class OcrSegmentationResult(
    val turns: List<DialogueTurn>,
    val filteredItems: List<FilteredOcrItem>,
    val detectedHeaderTitle: String?,
    val isLikelyGroupChat: Boolean,
    val imagePageCount: Int,
)

/**
 * Pure-Kotlin bubble-anchored segmentation, avatar-column filtering, gray-zone detection,
 * color-conflict check, and system-line filtering.
 */
object WechatBubbleSegmenter {

    private val TIME_OR_DATE_REGEX = Regex(
        "^(?i)(\\d{1,2}:\\d{2}|(昨天|前天|今天|星期[一二三四五六日天]|周[一二三四五六日天]|上午|下午|凌晨|晚上|傍晚|早上|中午)\\s*\\d{1,2}:\\d{2}|\\d{4}年\\d{1,2}月\\d{1,2}日.*|\\d{1,2}月\\d{1,2}日.*)$",
    )
    private val SYSTEM_EVENT_REGEX = Regex(
        ".*(撤回了一条消息|拍了拍|你已添加了|以上是打招呼的内容|开启了朋友验证|对方已拒收|消息已发出|邀请.*加入了群聊|修改群名为|领取了你的红包).*",
    )
    private val STATUS_BAR_REGEX = Regex("^(?i)(vpn|wifi|wi-fi|5g|4g|lte|\\d{1,3}%|\\d{1,2}:\\d{2})$")

    fun segmentSinglePage(
        allLines: List<OcrTextLine>,
        imageBands: List<ImageBandCandidate>,
        width: Int,
        height: Int,
        pageIndex: Int = 0,
        bubbleRegions: List<DetectedBubbleRegion> = emptyList(),
        clipTopBar: Boolean = true,
        clipBottomBar: Boolean = true,
    ): OcrSegmentationResult {
        val header = if (clipTopBar) {
            HeaderTitleParser.parse(allLines, width, height)
        } else {
            HeaderParseResult(title = null, isLikelyGroupChat = false)
        }

        val chatTop = if (clipTopBar) (height * 0.115f).toInt() else 0
        val chatBottom = if (clipBottomBar) (height * 0.895f).toInt() else height

        val filtered = mutableListOf<FilteredOcrItem>()
        val events = mutableListOf<RawBubbleEvent>()
        val safeW = max(1, width).toFloat()

        for (line in allLines) {
            val text = line.text.trim()
            if (text.isEmpty()) continue
            val box = line.box
            if (box.top < chatTop || box.bottom > chatBottom) continue

            val centerNormX = box.centerX / safeW
            val isCentered = centerNormX in 0.34f..0.66f && box.width < width * 0.72f

            if (TIME_OR_DATE_REGEX.matches(text) && isCentered) {
                filtered.add(
                    FilteredOcrItem(
                        id = UUID.randomUUID().toString(),
                        text = text,
                        reason = "时间戳",
                        suggestedSpeaker = Speaker.OTHER,
                        imagePageIndex = pageIndex,
                    ),
                )
                continue
            }
            if (SYSTEM_EVENT_REGEX.matches(text)) {
                filtered.add(
                    FilteredOcrItem(
                        id = UUID.randomUUID().toString(),
                        text = text,
                        reason = "系统提示",
                        suggestedSpeaker = Speaker.OTHER,
                        imagePageIndex = pageIndex,
                    ),
                )
                continue
            }
            if (STATUS_BAR_REGEX.matches(text)) continue

            // Resolve bubble anchor from either pre-attached metadata or detected bubble regions
            val matchedRegion = if (line.bubbleRegionId != null && line.bubbleRegionSpeaker != null) {
                null
            } else {
                WechatBubbleRegionDetector.findContainingBubble(box, bubbleRegions)
            }
            val regionId = line.bubbleRegionId ?: matchedRegion?.id
            val regionSpeaker = line.bubbleRegionSpeaker ?: matchedRegion?.speaker

            // Filter photo-avatar text noise lying inside left/right avatar columns [0..13.5%] or [86.5%..100%]
            if (regionId == null && (centerNormX < 0.135f || centerNormX > 0.865f)) {
                val mostlyInAvatarCol = box.right < width * 0.19f || box.left > width * 0.81f
                if (mostlyInAvatarCol) continue
            }

            val (speaker, needsConfirm, hint) = if (regionId != null && regionSpeaker != null) {
                Triple(regionSpeaker, false, null)
            } else {
                inferSpeaker(line, width)
            }

            events.add(
                RawBubbleEvent(
                    box = box,
                    text = text,
                    speaker = speaker,
                    isImage = false,
                    needsConfirm = needsConfirm,
                    hint = hint,
                    bubbleRegionId = regionId,
                ),
            )
        }

        for (band in imageBands) {
            val label = if (band.side == Speaker.ME) "[图片消息 · 右侧]" else "[图片消息 · 左侧]"
            events.add(
                RawBubbleEvent(
                    box = band.box,
                    text = label,
                    speaker = band.side,
                    isImage = true,
                    needsConfirm = false,
                    hint = null,
                    bubbleRegionId = null,
                ),
            )
        }

        events.sortWith(compareBy<RawBubbleEvent> { it.box.top }.thenBy { it.box.left })

        // Merge vertically adjacent text lines that belong to the same chat bubble
        val merged = mergeSameBubbleLines(events, height)

        val turns = merged.map { ev ->
            DialogueTurn(
                id = UUID.randomUUID().toString(),
                speaker = ev.speaker,
                text = if (ev.isImage) "[图片]" else ev.text,
                isImagePlaceholder = ev.isImage,
                needsConfirmation = ev.needsConfirm,
                confirmationHint = ev.hint,
                imagePageIndex = pageIndex,
            )
        }

        return OcrSegmentationResult(
            turns = turns,
            filteredItems = filtered,
            detectedHeaderTitle = header.title,
            isLikelyGroupChat = header.isLikelyGroupChat,
            imagePageCount = 1,
        )
    }

    private fun inferSpeaker(line: OcrTextLine, width: Int): Triple<Speaker, Boolean, String?> {
        val w = max(1, width).toFloat()
        val centerRatio = line.box.centerX / w
        val leftMargin = line.box.left / w
        val rightMargin = (w - line.box.right) / w

        val colorIndicatesMe = line.sampledGreenRatio >= 0.30f
        val colorIndicatesOther = line.sampledWhiteRatio >= 0.45f && line.sampledGreenRatio < 0.08f

        // Clear left / right geometry
        val geomSide = when {
            centerRatio > 0.58f -> Speaker.ME
            centerRatio < 0.42f -> Speaker.OTHER
            // Wide multi-line bubble: check anchor side (WeChat right bubble hugs right avatar, left hugs left avatar)
            rightMargin + 0.04f < leftMargin -> Speaker.ME
            leftMargin + 0.04f < rightMargin -> Speaker.OTHER
            else -> Speaker.UNKNOWN
        }

        return when {
            // WeChat right green multi-line bubbles left-align their short tail line, which can fall
            // below centerRatio 0.42 while still staying clear of the left-avatar edge (>= 0.17w).
            // Prioritize verified WeChat green background in that zone instead of flagging a conflict.
            geomSide == Speaker.OTHER && colorIndicatesMe && leftMargin >= 0.17f ->
                Triple(Speaker.ME, false, null)
            geomSide == Speaker.ME && colorIndicatesOther ->
                Triple(Speaker.UNKNOWN, true, "位置与底色冲突")
            geomSide == Speaker.OTHER && colorIndicatesMe ->
                Triple(Speaker.UNKNOWN, true, "位置与底色冲突")
            geomSide == Speaker.UNKNOWN && colorIndicatesMe ->
                Triple(Speaker.ME, false, null)
            geomSide == Speaker.UNKNOWN && colorIndicatesOther && centerRatio < 0.48f ->
                Triple(Speaker.OTHER, false, null)
            geomSide == Speaker.UNKNOWN ->
                Triple(Speaker.UNKNOWN, true, "接近中线")
            else -> Triple(geomSide, false, null)
        }
    }

    private fun mergeSameBubbleLines(
        events: List<RawBubbleEvent>,
        imageHeight: Int,
    ): List<RawBubbleEvent> {
        if (events.size <= 1) return events
        val out = mutableListOf<RawBubbleEvent>()
        val maxLineGap = max(14, (imageHeight * 0.015f).toInt())

        for (ev in events) {
            val prev = out.lastOrNull()
            if (prev != null && !prev.isImage && !ev.isImage) {
                // 1. Same physical bubble region anchor => always merge (prevents long-bubble splitting)
                if (prev.bubbleRegionId != null && prev.bubbleRegionId == ev.bubbleRegionId) {
                    val combinedBox = BoxRect(
                        left = min(prev.box.left, ev.box.left),
                        top = min(prev.box.top, ev.box.top),
                        right = max(prev.box.right, ev.box.right),
                        bottom = max(prev.box.bottom, ev.box.bottom),
                    )
                    out[out.lastIndex] = prev.copy(
                        box = combinedBox,
                        text = prev.text + ev.text,
                        needsConfirm = prev.needsConfirm || ev.needsConfirm,
                        hint = prev.hint ?: ev.hint,
                    )
                    continue
                }

                // 2. Distinct physical bubble regions => never merge separate messages
                if (prev.bubbleRegionId != null && ev.bubbleRegionId != null && prev.bubbleRegionId != ev.bubbleRegionId) {
                    out.add(ev)
                    continue
                }

                // 3. Geometric fallback (e.g., custom chat wallpaper where color mask yields no bubble box)
                if (prev.speaker == ev.speaker && prev.speaker != Speaker.UNKNOWN) {
                    val gap = ev.box.top - prev.box.bottom
                    val avgLineH = max(16, (prev.box.height + ev.box.height) / 2)
                    val horizAligned = abs(ev.box.left - prev.box.left) < 48 ||
                        abs(ev.box.right - prev.box.right) < 48
                    if (gap in -8..max(maxLineGap, (avgLineH * 0.75f).toInt()) && horizAligned) {
                        val combinedBox = BoxRect(
                            left = min(prev.box.left, ev.box.left),
                            top = min(prev.box.top, ev.box.top),
                            right = max(prev.box.right, ev.box.right),
                            bottom = max(prev.box.bottom, ev.box.bottom),
                        )
                        out[out.lastIndex] = prev.copy(
                            box = combinedBox,
                            text = prev.text + ev.text,
                            needsConfirm = prev.needsConfirm || ev.needsConfirm,
                            hint = prev.hint ?: ev.hint,
                        )
                        continue
                    }
                }
            }
            out.add(ev)
        }
        return out
    }

    private data class RawBubbleEvent(
        val box: BoxRect,
        val text: String,
        val speaker: Speaker,
        val isImage: Boolean,
        val needsConfirm: Boolean,
        val hint: String?,
        val bubbleRegionId: Int?,
    )
}

/**
 * Android on-device OCR pipeline powered by PP-OCRv6 tiny (reusing bundled ONNX Runtime):
 * - Copies input URIs into ephemeral `cacheDir/import/<sessionId>`, always deleted on completion
 * - Applies EXIF orientation, scales >4096 images, slices >8192 long screenshots with dedup
 * - Detects WeChat bubble regions for bubble-anchored segmentation and border-safe Rec cropping
 * - Closes ONNX OCR sessions immediately after each import batch to avoid concurrent peak memory
 *   with the W4A32 favorability inference model.
 */
class WechatOcrPipeline(private val context: Context) {

    suspend fun recognizeUris(uris: List<Uri>): OcrSegmentationResult = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) {
            return@withContext OcrSegmentationResult(emptyList(), emptyList(), null, false, 0)
        }
        val sessionDir = File(context.cacheDir, "import/${UUID.randomUUID()}")
        sessionDir.mkdirs()

        val ocrEngine = PpOcrV6Engine(context)
        try {
            val allTurns = mutableListOf<DialogueTurn>()
            val allFiltered = mutableListOf<FilteredOcrItem>()
            var headerTitle: String? = null
            var isGroup = false

            uris.forEachIndexed { pageIdx, uri ->
                val tempFile = File(sessionDir, "page_$pageIdx.tmp")
                copyUriToFile(uri, tempFile)
                val bitmap = decodeOrientedBitmap(tempFile)
                    ?: throw IllegalStateException("第 ${pageIdx + 1} 张图片无法解码")
                try {
                    val pageResult = if (bitmap.height > 8192) {
                        recognizeLongScreenshot(bitmap, ocrEngine, pageIdx)
                    } else {
                        recognizeSingleBitmap(bitmap, ocrEngine, pageIdx)
                    }
                    if (headerTitle == null && pageResult.detectedHeaderTitle != null) {
                        headerTitle = pageResult.detectedHeaderTitle
                    }
                    if (pageResult.isLikelyGroupChat) isGroup = true
                    allTurns.addAll(pageResult.turns)
                    allFiltered.addAll(pageResult.filteredItems)
                } finally {
                    bitmap.recycle()
                    tempFile.delete()
                }
            }

            OcrSegmentationResult(
                turns = allTurns,
                filteredItems = allFiltered,
                detectedHeaderTitle = headerTitle,
                isLikelyGroupChat = isGroup,
                imagePageCount = uris.size,
            )
        } finally {
            ocrEngine.close()
            sessionDir.deleteRecursively()
        }
    }

    fun cleanupAllImportCache() {
        val importRoot = File(context.cacheDir, "import")
        if (importRoot.exists()) {
            importRoot.deleteRecursively()
        }
    }

    suspend fun recognizeBitmap(bitmap: Bitmap, pageIndex: Int = 0): OcrSegmentationResult =
        withContext(Dispatchers.IO) {
            PpOcrV6Engine(context).use { ocrEngine ->
                if (bitmap.height > 8192) {
                    recognizeLongScreenshot(bitmap, ocrEngine, pageIndex)
                } else {
                    recognizeSingleBitmap(bitmap, ocrEngine, pageIndex)
                }
            }
        }

    internal suspend fun recognizeBitmapWithEngine(
        bitmap: Bitmap,
        ocrEngine: PpOcrV6Engine,
        pageIndex: Int = 0,
    ): OcrSegmentationResult = withContext(Dispatchers.IO) {
        if (bitmap.height > 8192) {
            recognizeLongScreenshot(bitmap, ocrEngine, pageIndex)
        } else {
            recognizeSingleBitmap(bitmap, ocrEngine, pageIndex)
        }
    }

    private fun recognizeSingleBitmap(
        bitmap: Bitmap,
        ocrEngine: PpOcrV6Engine,
        pageIndex: Int,
        clipTopBar: Boolean = true,
        clipBottomBar: Boolean = true,
    ): OcrSegmentationResult {
        val w = bitmap.width
        val h = bitmap.height
        val profile = OcrImagePreprocessor.detectThemeProfile(bitmap)
        val bubbleRegions = WechatBubbleRegionDetector.detect(
            bitmap = bitmap,
            profile = profile,
            clipTopBar = clipTopBar,
            clipBottomBar = clipBottomBar,
        )
        val regionById = bubbleRegions.associateBy { it.id }

        val rawLines = ocrEngine.detectAndRecognize(bitmap, bubbleRegions)
        val lines = rawLines.map { item ->
            val region = item.bubbleRegionId?.let { regionById[it] }
            val (greenRatio, otherRatio) = if (region != null) {
                if (region.speaker == Speaker.ME) 1f to 0f else 0f to 1f
            } else {
                sampleBubbleColors(
                    bitmap = bitmap,
                    left = item.box.left,
                    top = item.box.top,
                    right = item.box.right,
                    bottom = item.box.bottom,
                    w = w,
                    h = h,
                    profile = profile,
                )
            }
            OcrTextLine(
                text = item.text,
                box = item.box,
                sampledGreenRatio = greenRatio,
                sampledWhiteRatio = otherRatio,
                bubbleRegionId = region?.id,
                bubbleRegionSpeaker = region?.speaker,
            )
        }

        val imageBands = findImageBandsBothSides(
            bitmap = bitmap,
            lines = lines,
            profile = profile,
            clipTopBar = clipTopBar,
            clipBottomBar = clipBottomBar,
        )
        return WechatBubbleSegmenter.segmentSinglePage(
            allLines = lines,
            imageBands = imageBands,
            width = w,
            height = h,
            pageIndex = pageIndex,
            bubbleRegions = bubbleRegions,
            clipTopBar = clipTopBar,
            clipBottomBar = clipBottomBar,
        )
    }

    private fun recognizeLongScreenshot(
        bitmap: Bitmap,
        ocrEngine: PpOcrV6Engine,
        pageIndex: Int,
    ): OcrSegmentationResult {
        val sliceHeight = 3600
        val overlap = 320
        val allTurns = mutableListOf<DialogueTurn>()
        val allFiltered = mutableListOf<FilteredOcrItem>()
        var headerTitle: String? = null
        var isGroup = false

        var y = 0
        while (y < bitmap.height) {
            val h = min(sliceHeight, bitmap.height - y)
            val isFirstSlice = y == 0
            val isLastSlice = y + h >= bitmap.height
            val slice = Bitmap.createBitmap(bitmap, 0, y, bitmap.width, h)
            try {
                val res = recognizeSingleBitmap(
                    bitmap = slice,
                    ocrEngine = ocrEngine,
                    pageIndex = pageIndex,
                    clipTopBar = isFirstSlice,
                    clipBottomBar = isLastSlice,
                )
                if (isFirstSlice) {
                    headerTitle = res.detectedHeaderTitle
                    isGroup = res.isLikelyGroupChat
                }
                for (turn in res.turns) {
                    val last = allTurns.lastOrNull()
                    if (last != null && last.text == turn.text && last.speaker == turn.speaker) {
                        continue // Dedup overlap boundary
                    }
                    allTurns.add(turn)
                }
                allFiltered.addAll(res.filteredItems)
            } finally {
                slice.recycle()
            }
            if (isLastSlice) break
            y += sliceHeight - overlap
        }

        return OcrSegmentationResult(
            turns = allTurns,
            filteredItems = allFiltered,
            detectedHeaderTitle = headerTitle,
            isLikelyGroupChat = isGroup,
            imagePageCount = 1,
        )
    }

    /**
     * Samples pixels along the outer padding ring of a text bounding box (fallback when no
     * bubble region was detected, e.g., custom chat wallpaper).
     */
    private fun sampleBubbleColors(
        bitmap: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        w: Int,
        h: Int,
        profile: ScreenshotThemeProfile,
    ): Pair<Float, Float> {
        val pad = 8
        val x0 = (left - pad).coerceIn(0, w - 1)
        val x1 = (right + pad).coerceIn(0, w - 1)
        val y0 = (top - pad).coerceIn(0, h - 1)
        val y1 = (bottom + pad).coerceIn(0, h - 1)

        var total = 0
        var greenHits = 0
        var otherBubbleHits = 0

        val stepX = max(1, (x1 - x0) / 10)
        val stepY = max(1, (y1 - y0) / 6)

        fun inspect(px: Int, py: Int) {
            val c = bitmap.getPixel(px, py)
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            total++
            if (OcrImagePreprocessor.isWechatGreenPixel(c, profile.isDarkMode)) {
                greenHits++
            } else if (!profile.isDarkMode && r >= 242 && g >= 242 && b >= 242) {
                otherBubbleHits++
            } else if (profile.isDarkMode) {
                val lum = (299 * r + 587 * g + 114 * b) / 1000
                val chroma = max(r, max(g, b)) - min(r, min(g, b))
                if (chroma <= 18 && lum in (profile.canvasLuminance + 10)..88) {
                    otherBubbleHits++
                }
            }
        }

        var x = x0
        while (x <= x1) {
            inspect(x, y0)
            inspect(x, y1)
            x += stepX
        }
        var y = y0
        while (y <= y1) {
            inspect(x0, y)
            inspect(x1, y)
            y += stepY
        }

        if (total == 0) return 0f to 0f
        return (greenHits.toFloat() / total) to (otherBubbleHits.toFloat() / total)
    }

    /**
     * Scans both left and right halves for non-text picture bubbles (supports light and dark themes),
     * using batched row pixel reads with 2px vertical stride for low latency.
     */
    private fun findImageBandsBothSides(
        bitmap: Bitmap,
        lines: List<OcrTextLine>,
        profile: ScreenshotThemeProfile,
        clipTopBar: Boolean = true,
        clipBottomBar: Boolean = true,
    ): List<ImageBandCandidate> {
        val w = bitmap.width
        val h = bitmap.height
        val textRows = BooleanArray(h)
        for (line in lines) {
            val r = line.box
            val startY = (r.top - 24).coerceIn(0, h - 1)
            val endY = (r.bottom + 24).coerceIn(0, h - 1)
            for (yy in startY..endY) textRows[yy] = true
        }

        val leftBands = scanHalfForImages(
            bitmap = bitmap,
            textRows = textRows,
            x0 = max(8, (w * 0.14f).toInt()),
            x1 = max(16, (w * 0.50f).toInt()),
            side = Speaker.OTHER,
            profile = profile,
            clipTopBar = clipTopBar,
            clipBottomBar = clipBottomBar,
        )
        val rightBands = scanHalfForImages(
            bitmap = bitmap,
            textRows = textRows,
            x0 = (w * 0.50f).toInt(),
            x1 = min(w - 8, (w * 0.86f).toInt()),
            side = Speaker.ME,
            profile = profile,
            clipTopBar = clipTopBar,
            clipBottomBar = clipBottomBar,
        )
        return leftBands + rightBands
    }

    private fun scanHalfForImages(
        bitmap: Bitmap,
        textRows: BooleanArray,
        x0: Int,
        x1: Int,
        side: Speaker,
        profile: ScreenshotThemeProfile,
        clipTopBar: Boolean = true,
        clipBottomBar: Boolean = true,
    ): List<ImageBandCandidate> {
        val h = bitmap.height
        val spanW = max(1, x1 - x0)
        val stepX = max(1, spanW / 48)
        val rowBuf = IntArray(spanW)
        val out = mutableListOf<ImageBandCandidate>()
        var start = -1
        var last = -1
        val minBandHeight = max(72, (h * 0.05f).toInt())
        val yStart = if (clipTopBar) (h * 0.115f).toInt() else 0
        val yEnd = if (clipBottomBar) (h * 0.89f).toInt() else h
        val stepY = if (h >= 1200) 2 else 1

        var y = yStart
        while (y < yEnd) {
            if (textRows[y]) {
                if (start >= 0 && y - last > 12) {
                    if (last - start >= minBandHeight) {
                        out.add(ImageBandCandidate(BoxRect(x0, start, x1, last + 1), side))
                    }
                    start = -1
                    last = -1
                }
                y += stepY
                continue
            }

            bitmap.getPixels(rowBuf, 0, spanW, x0, y, spanW, 1)
            var sum = 0.0
            var sum2 = 0.0
            var activePixels = 0
            var samples = 0
            var idx = 0
            while (idx < spanW) {
                val c = rowBuf[idx]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val lum = (r + g + b) / 3.0
                sum += lum
                sum2 += lum * lum
                if (profile.isDarkMode) {
                    val chroma = max(r, max(g, b)) - min(r, min(g, b))
                    if (abs(lum - profile.canvasLuminance) > 35.0 || chroma > 28) {
                        activePixels++
                    }
                } else {
                    if (lum < 180.0) activePixels++
                }
                samples++
                idx += stepX
            }
            if (samples > 0) {
                val mean = sum / samples
                val sd = sqrt(max(0.0, sum2 / samples - mean * mean))
                val active = if (profile.isDarkMode) {
                    sd > 38.0 && (activePixels.toDouble() / samples) > 0.35
                } else {
                    sd > 45.0 && (activePixels.toDouble() / samples) > 0.36
                }
                if (active) {
                    if (start < 0) start = y
                    last = y
                } else if (start >= 0 && y - last > 12) {
                    if (last - start >= minBandHeight) {
                        out.add(ImageBandCandidate(BoxRect(x0, start, x1, last + 1), side))
                    }
                    start = -1
                    last = -1
                }
            }
            y += stepY
        }
        if (start >= 0 && last - start >= minBandHeight) {
            out.add(ImageBandCandidate(BoxRect(x0, start, x1, last + 1), side))
        }
        return out
    }

    private fun copyUriToFile(uri: Uri, dest: File) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("无法读取所选图片")
    }

    private fun decodeOrientedBitmap(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        // Downsample only if width > 4096 (allow long screenshots up to 16384 to be sliced later)
        var sample = 1
        while (rawW / sample > 4096 || (rawH / sample > 4096 && rawH <= 8192)) {
            sample *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null

        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return raw
        }

        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated != raw) raw.recycle()
        return rotated
    }
}
