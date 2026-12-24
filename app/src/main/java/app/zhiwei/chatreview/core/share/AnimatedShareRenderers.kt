package app.zhiwei.chatreview.core.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.FileProvider
import app.zhiwei.chatreview.core.model.InferenceOutput
import app.zhiwei.chatreview.core.model.ReviewConclusion
import app.zhiwei.chatreview.core.model.RiskLevel
import app.zhiwei.chatreview.core.model.ToneCategory
import app.zhiwei.chatreview.core.model.TrendShareModel
import app.zhiwei.chatreview.core.rules.ConclusionRuleEngine
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

internal fun easeOutCubic(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    return 1f - (1f - c).pow(3)
}

private fun wrapLines(text: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
    if (text.isEmpty() || maxLines <= 0) return emptyList()
    val lines = mutableListOf<String>()
    var start = 0
    while (start < text.length && lines.size < maxLines) {
        val remaining = text.substring(start)
        val count = paint.breakText(remaining, true, maxWidth, null).coerceAtLeast(1)
        val end = start + count
        if (lines.size == maxLines - 1 && end < text.length) {
            val truncated = text.substring(start, (end - 1).coerceAtLeast(start + 1)) + "…"
            lines.add(truncated)
        } else {
            lines.add(text.substring(start, end))
        }
        start = end
    }
    return lines
}

private fun drawBrandBadge(canvas: Canvas, left: Float, top: Float, size: Float) {
    val badgeRect = RectF(left, top, left + size, top + size)
    val sagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3D6B5E") }
    canvas.drawRoundRect(badgeRect, size * 0.26f, size * 0.26f, sagePaint)
    val leafPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FBF9F5")
        style = Paint.Style.STROKE
        strokeWidth = size * 0.075f
        strokeCap = Paint.Cap.ROUND
    }
    val lx0 = left + size * 0.26f
    val ly0 = top + size * 0.74f
    val lx1 = left + size * 0.76f
    val ly1 = top + size * 0.22f
    val leafPath = Path().apply {
        moveTo(lx0, ly0)
        cubicTo(lx0, top + size * 0.38f, left + size * 0.44f, ly1, lx1, ly1)
        cubicTo(lx1, top + size * 0.56f, left + size * 0.58f, ly0, lx0, ly0)
    }
    canvas.drawPath(leafPath, leafPaint)
    canvas.drawLine(lx0, ly0, left + size * 0.59f, top + size * 0.41f, leafPaint)
}

/**
 * Renders a privacy-redacted animated GIF of the contact's favorability trend.
 * Physically isolated from chat transcripts and user memos.
 */
object TrendShareGifRenderer {

    const val WIDTH = 540
    const val HEIGHT = 640
    private const val REVEAL_FRAMES = 20
    private const val SETTLE_FRAMES = 3
    private const val FRAME_DELAY_CS = 6
    private const val SETTLE_DELAY_CS = 8
    private const val FINAL_HOLD_CS = 190

    fun renderFrame(
        model: TrendShareModel,
        hideRealName: Boolean,
        useRelativeDays: Boolean,
        showWarmthLine: Boolean,
        revealProgress: Float,
        pulseProgress: Float = 0f,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        drawFrameToCanvas(
            canvas = Canvas(bmp),
            model = model,
            hideRealName = hideRealName,
            useRelativeDays = useRelativeDays,
            showWarmthLine = showWarmthLine,
            revealProgress = revealProgress,
            pulseProgress = pulseProgress,
        )
        return bmp
    }

    fun encodeToStream(
        out: OutputStream,
        model: TrendShareModel,
        hideRealName: Boolean,
        useRelativeDays: Boolean,
        showWarmthLine: Boolean = true,
    ) {
        val encoder = AnimatedGifEncoder(WIDTH, HEIGHT, loopCount = 0)
        val reusable = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(reusable)
        try {
            encoder.start(out)
            for (f in 0 until REVEAL_FRAMES) {
                val linear = f.toFloat() / (REVEAL_FRAMES - 1).coerceAtLeast(1).toFloat()
                val progress = easeOutCubic(linear)
                drawFrameToCanvas(
                    canvas = canvas,
                    model = model,
                    hideRealName = hideRealName,
                    useRelativeDays = useRelativeDays,
                    showWarmthLine = showWarmthLine,
                    revealProgress = progress,
                    pulseProgress = 0f,
                )
                encoder.addFrame(reusable, FRAME_DELAY_CS)
            }
            for (s in 1..SETTLE_FRAMES) {
                val pulse = s.toFloat() / SETTLE_FRAMES.toFloat()
                drawFrameToCanvas(
                    canvas = canvas,
                    model = model,
                    hideRealName = hideRealName,
                    useRelativeDays = useRelativeDays,
                    showWarmthLine = showWarmthLine,
                    revealProgress = 1f,
                    pulseProgress = pulse,
                )
                encoder.addFrame(reusable, SETTLE_DELAY_CS)
            }
            // Final crisp hold frame
            drawFrameToCanvas(
                canvas = canvas,
                model = model,
                hideRealName = hideRealName,
                useRelativeDays = useRelativeDays,
                showWarmthLine = showWarmthLine,
                revealProgress = 1f,
                pulseProgress = 0f,
            )
            encoder.addFrame(reusable, FINAL_HOLD_CS)
            encoder.finish()
        } finally {
            reusable.recycle()
        }
    }

    fun encodeToByteArray(
        model: TrendShareModel,
        hideRealName: Boolean,
        useRelativeDays: Boolean,
        showWarmthLine: Boolean = true,
    ): ByteArray {
        val baos = ByteArrayOutputStream(256 * 1024)
        encodeToStream(baos, model, hideRealName, useRelativeDays, showWarmthLine)
        return baos.toByteArray()
    }

    fun exportToShareUri(
        context: Context,
        model: TrendShareModel,
        hideRealName: Boolean,
        useRelativeDays: Boolean,
        showWarmthLine: Boolean = true,
    ): Uri {
        val shareDir = File(context.cacheDir, "share").apply { mkdirs() }
        shareDir.listFiles()?.forEach { it.delete() }
        val outFile = File(shareDir, "zhiwei_trend_${System.currentTimeMillis()}.gif")
        FileOutputStream(outFile).use { fos ->
            encodeToStream(fos, model, hideRealName, useRelativeDays, showWarmthLine)
            fos.flush()
        }
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile,
        )
    }

    private fun drawFrameToCanvas(
        canvas: Canvas,
        model: TrendShareModel,
        hideRealName: Boolean,
        useRelativeDays: Boolean,
        showWarmthLine: Boolean,
        revealProgress: Float,
        pulseProgress: Float,
    ) {
        val s = 0.5f // 540x640 is exact 0.5x scale of the 1080x1280 PNG card

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F6F3EC") }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), bgPaint)

        val cardRect = RectF(56f * s, 56f * s, WIDTH - 56f * s, HEIGHT - 56f * s)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FDFBF7") }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DDD5C7")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRoundRect(cardRect, 20f, 20f, cardPaint)
        canvas.drawRoundRect(cardRect, 20f, 20f, strokePaint)

        drawBrandBadge(canvas, 54f, 56f, 34f)

        val brandTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#25231F")
            textSize = 18f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        canvas.drawText("知微 · 好感度趋势动图", 99f, 80f, brandTextPaint)

        if (hideRealName) {
            val pillRect = RectF(409f, 60f, 484f, 86f)
            val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#DCEAE4") }
            canvas.drawRoundRect(pillRect, 13f, 13f, pillBg)
            val pillText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1E3E35")
                textSize = 13f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            canvas.drawText("已脱敏", pillRect.centerX(), 78f, pillText)
        }

        val titleStr = if (hideRealName) "某段关系的好感度趋势" else "与「${model.contactRealName}」的好感度趋势"
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#25231F")
            textSize = 26f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val titleLine = wrapLines(titleStr, titlePaint, 430f, 1).firstOrNull().orEmpty()
        canvas.drawText(titleLine, 54f, 133f, titlePaint)

        val rangeText = if (useRelativeDays) "第 1 天至第 ${model.spanDays} 天" else "跨越 ${model.spanDays} 天"
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5E5A52")
            textSize = 15f
        }
        canvas.drawText("共 ${model.points.size} 次测算 · $rangeText · ${model.trendSummary}", 54f, 160f, subtitlePaint)

        // Chart area
        val chartLeft = 77f
        val chartRight = 482f
        val chartTop = 195f
        val chartBottom = 395f
        val chartHeight = chartBottom - chartTop

        fun yForScore(score: Float): Float =
            chartBottom - (score.coerceIn(0f, 100f) / 100f) * chartHeight

        val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        bandPaint.color = Color.parseColor("#EBF2EE")
        canvas.drawRect(chartLeft, chartTop, chartRight, yForScore(60f), bandPaint)
        bandPaint.color = Color.parseColor("#F3EFE6")
        canvas.drawRect(chartLeft, yForScore(60f), chartRight, yForScore(45f), bandPaint)
        bandPaint.color = Color.parseColor("#F1E7DD")
        canvas.drawRect(chartLeft, yForScore(45f), chartRight, chartBottom, bandPaint)

        val axisLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8A8479")
            textSize = 12f
        }
        canvas.drawText("积极 60+", chartLeft + 9f, chartTop + 17f, axisLabelPaint)
        canvas.drawText("平稳", chartRight - 36f, yForScore(52f) + 4f, axisLabelPaint)
        canvas.drawText("偏淡", chartRight - 36f, chartBottom - 10f, axisLabelPaint)
        canvas.drawText("60", chartLeft - 24f, yForScore(60f) + 4f, axisLabelPaint)
        canvas.drawText("45", chartLeft - 24f, yForScore(45f) + 4f, axisLabelPaint)

        val pts = model.points
        val n = pts.size
        var activeDisplayScore = model.latestScore
        if (n > 0) {
            val xCoords = FloatArray(n) { i ->
                if (n == 1) (chartLeft + chartRight) / 2f
                else chartLeft + 22f + i.toFloat() / (n - 1) * (chartRight - chartLeft - 44f)
            }
            val maxRevealPos = if (n <= 1) revealProgress.coerceIn(0f, 1f) else revealProgress.coerceIn(0f, 1f) * (n - 1)

            // Active live score readout tracks the animated sweep
            activeDisplayScore = if (n == 1) {
                (pts[0].engagementScore * revealProgress.coerceIn(0f, 1f)).roundToInt()
            } else {
                val baseIdx = maxRevealPos.toInt().coerceIn(0, n - 1)
                val nextIdx = (baseIdx + 1).coerceAtMost(n - 1)
                val frac = (maxRevealPos - baseIdx).coerceIn(0f, 1f)
                val interp = pts[baseIdx].engagementScore + (pts[nextIdx].engagementScore - pts[baseIdx].engagementScore) * frac
                interp.roundToInt()
            }

            // Warmth dashed line
            if (showWarmthLine && n >= 2) {
                val warmthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#B86B35")
                    style = Paint.Style.STROKE
                    strokeWidth = 2.4f
                    pathEffect = DashPathEffect(floatArrayOf(6f, 5f), 0f)
                }
                for (i in 1 until n) {
                    if (i - 1 >= maxRevealPos) break
                    val segFrac = (maxRevealPos - (i - 1)).coerceIn(0f, 1f)
                    val x0 = xCoords[i - 1]
                    val y0 = yForScore(pts[i - 1].warmthScore)
                    val x1 = x0 + (xCoords[i] - x0) * segFrac
                    val y1 = y0 + (yForScore(pts[i].warmthScore) - y0) * segFrac
                    canvas.drawLine(x0, y0, x1, y1, warmthPaint)
                }
                val warmDotBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FDFBF7") }
                val warmDotStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#B86B35")
                    style = Paint.Style.STROKE
                    strokeWidth = 1.8f
                }
                for (i in 0 until n) {
                    if (i.toFloat() > maxRevealPos + 0.01f) break
                    canvas.drawCircle(xCoords[i], yForScore(pts[i].warmthScore), 4f, warmDotBg)
                    canvas.drawCircle(xCoords[i], yForScore(pts[i].warmthScore), 4f, warmDotStroke)
                }
            }

            // Engagement main curve segments
            val mainLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#3D6B5E")
                style = Paint.Style.STROKE
                strokeWidth = 3.6f
                strokeCap = Paint.Cap.ROUND
            }
            val gapLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#8A8479")
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
                pathEffect = DashPathEffect(floatArrayOf(7f, 6f), 0f)
            }
            for (i in 1 until n) {
                if (i - 1 >= maxRevealPos) break
                val segFrac = (maxRevealPos - (i - 1)).coerceIn(0f, 1f)
                val x0 = xCoords[i - 1]
                val y0 = yForScore(pts[i - 1].engagementScore)
                val x1 = xCoords[i]
                val y1 = yForScore(pts[i].engagementScore)

                if (pts[i].gapDaysBefore > 14) {
                    canvas.drawLine(x0, y0, x0 + (x1 - x0) * segFrac, y0 + (y1 - y0) * segFrac, gapLinePaint)
                } else if (segFrac >= 0.999f) {
                    val midX = (x0 + x1) / 2f
                    val seg = Path().apply {
                        moveTo(x0, y0)
                        cubicTo(midX, y0, midX, y1, x1, y1)
                    }
                    canvas.drawPath(seg, mainLinePaint)
                } else {
                    val midX = (x0 + x1) / 2f
                    val seg = Path().apply {
                        moveTo(x0, y0)
                        val steps = 12
                        for (k in 1..steps) {
                            val t = segFrac * k / steps
                            val u = 1f - t
                            val px = u * u * u * x0 + 3 * u * u * t * midX + 3 * u * t * t * midX + t * t * t * x1
                            val py = u * u * u * y0 + 3 * u * u * t * y0 + 3 * u * t * t * y1 + t * t * t * y1
                            lineTo(px, py)
                        }
                    }
                    canvas.drawPath(seg, mainLinePaint)
                }
            }

            // Nodes & X-axis labels
            val sdf = SimpleDateFormat("MM/dd", Locale.US)
            val xLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#5E5A52")
                textSize = 11.5f
                textAlign = Paint.Align.CENTER
            }
            val labelStep = maxOf(1, (n + 5) / 6)

            for (i in 0 until n) {
                val x = xCoords[i]
                val y = yForScore(pts[i].engagementScore)
                val p = pts[i]
                val visible = if (n == 1) revealProgress > 0.1f else i.toFloat() <= maxRevealPos + 0.01f

                if (visible) {
                    val nodeColor = when {
                        p.isRiskPoint -> Color.parseColor("#B86B35")
                        p.engagementScore >= 60f -> Color.parseColor("#3D6B5E")
                        else -> Color.parseColor("#5B6B76")
                    }

                    if (i == n - 1 && pulseProgress > 0f) {
                        val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = nodeColor
                            alpha = ((1f - pulseProgress * 0.75f) * 140).roundToInt().coerceIn(20, 140)
                            style = Paint.Style.STROKE
                            strokeWidth = 2f
                        }
                        canvas.drawCircle(x, y, 8f + pulseProgress * 10f, pulsePaint)
                    }

                    if (p.isRiskPoint) {
                        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.parseColor("#B86B35")
                            style = Paint.Style.STROKE
                            strokeWidth = 1.6f
                            pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f)
                        }
                        canvas.drawCircle(x, y, 11f, ring)
                    }

                    if (p.isShortDialogue) {
                        val hollowBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FDFBF7") }
                        val hollowStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = nodeColor
                            style = Paint.Style.STROKE
                            strokeWidth = 2.5f
                        }
                        canvas.drawCircle(x, y, 6f, hollowBg)
                        canvas.drawCircle(x, y, 6f, hollowStroke)
                    } else {
                        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = nodeColor }
                        val whiteHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FDFBF7") }
                        canvas.drawCircle(x, y, 7f, whiteHalo)
                        canvas.drawCircle(x, y, 5f, fill)
                    }
                }

                if (i == 0 || i == n - 1 || i % labelStep == 0) {
                    val lbl = if (useRelativeDays) "第${p.relativeDay}天" else sdf.format(Date(p.happenedAtMs))
                    canvas.drawText(lbl, x, chartBottom + 21f, xLabelPaint)
                }
            }
        }

        // Summary 3-column metrics strip
        val stripRect = RectF(54f, 443f, WIDTH - 54f, 523f)
        val stripBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F3EFE6") }
        canvas.drawRoundRect(stripRect, 12f, 12f, stripBg)

        val colW = stripRect.width() / 3f
        val metricValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#3D6B5E")
            textSize = 22f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val metricLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5E5A52")
            textSize = 12f
            textAlign = Paint.Align.CENTER
        }
        val animDelta = (model.firstToLatestDelta * revealProgress.coerceIn(0f, 1f)).roundToInt()
        val deltaText = if (animDelta > 0) "+$animDelta" else "$animDelta"

        val cx1 = stripRect.left + colW * 0.5f
        val cx2 = stripRect.left + colW * 1.5f
        val cx3 = stripRect.left + colW * 2.5f

        canvas.drawText("$activeDisplayScore", cx1, 479f, metricValuePaint)
        canvas.drawText("最新好感度", cx1, 503f, metricLabelPaint)

        val patternPaint = Paint(metricValuePaint).apply {
            color = Color.parseColor("#25231F")
            textSize = 17f
        }
        canvas.drawText(model.latestPatternName, cx2, 478f, patternPaint)
        canvas.drawText("当前形态", cx2, 503f, metricLabelPaint)

        canvas.drawText(deltaText, cx3, 479f, metricValuePaint)
        canvas.drawText("较首次变化", cx3, 503f, metricLabelPaint)

        // Divider & fixed boundary disclaimer
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DDD5C7")
            strokeWidth = 1.2f
            pathEffect = DashPathEffect(floatArrayOf(5f, 5f), 0f)
        }
        canvas.drawLine(54f, 553f, WIDTH - 54f, 553f, divPaint)

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8A8479")
            textSize = 12f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            "由知微本机离线生成 · ${ConclusionRuleEngine.BOUNDARY_DISCLAIMER}",
            WIDTH / 2f,
            582f,
            footerPaint,
        )
    }
}

/**
 * Renders a privacy-safe animated GIF card for a single favorability analysis result.
 * Contains zero dialogue turns and zero contact names.
 */
object ResultShareGifRenderer {

    const val WIDTH = 540
    const val HEIGHT = 680
    private const val BLOOM_FRAMES = 18
    private const val SETTLE_FRAMES = 2
    private const val FRAME_DELAY_CS = 6
    private const val SETTLE_DELAY_CS = 8
    private const val FINAL_HOLD_CS = 200

    /** Shared bloom duration (ms) matching the exported result GIF: 18 frames * 60ms = 1080ms. */
    const val BLOOM_DURATION_MS: Int = BLOOM_FRAMES * FRAME_DELAY_CS * 10

    /** Shared settle pulse duration (ms) matching the exported result GIF: 2 frames * 80ms = 160ms. */
    const val SETTLE_DURATION_MS: Int = SETTLE_FRAMES * SETTLE_DELAY_CS * 10

    fun easeOutProgress(t: Float): Float = easeOutCubic(t)

    fun renderFrame(
        output: InferenceOutput,
        conclusion: ReviewConclusion,
        progress: Float,
        pulseProgress: Float = 0f,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        drawFrameToCanvas(Canvas(bmp), output, conclusion, progress, pulseProgress)
        return bmp
    }

    fun encodeToStream(
        out: OutputStream,
        output: InferenceOutput,
        conclusion: ReviewConclusion,
    ) {
        val encoder = AnimatedGifEncoder(WIDTH, HEIGHT, loopCount = 0)
        val reusable = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(reusable)
        try {
            encoder.start(out)
            for (f in 0 until BLOOM_FRAMES) {
                val linear = f.toFloat() / (BLOOM_FRAMES - 1).coerceAtLeast(1).toFloat()
                val eased = easeOutCubic(linear)
                drawFrameToCanvas(canvas, output, conclusion, eased, pulseProgress = 0f)
                encoder.addFrame(reusable, FRAME_DELAY_CS)
            }
            for (s in 1..SETTLE_FRAMES) {
                val pulse = s.toFloat() / SETTLE_FRAMES.toFloat()
                drawFrameToCanvas(canvas, output, conclusion, 1f, pulseProgress = pulse)
                encoder.addFrame(reusable, SETTLE_DELAY_CS)
            }
            drawFrameToCanvas(canvas, output, conclusion, 1f, pulseProgress = 0f)
            encoder.addFrame(reusable, FINAL_HOLD_CS)
            encoder.finish()
        } finally {
            reusable.recycle()
        }
    }

    fun encodeToByteArray(
        output: InferenceOutput,
        conclusion: ReviewConclusion,
    ): ByteArray {
        val baos = ByteArrayOutputStream(256 * 1024)
        encodeToStream(baos, output, conclusion)
        return baos.toByteArray()
    }

    fun exportToShareUri(
        context: Context,
        output: InferenceOutput,
        conclusion: ReviewConclusion,
    ): Uri {
        val shareDir = File(context.cacheDir, "share").apply { mkdirs() }
        shareDir.listFiles()?.forEach { it.delete() }
        val outFile = File(shareDir, "zhiwei_result_${System.currentTimeMillis()}.gif")
        FileOutputStream(outFile).use { fos ->
            encodeToStream(fos, output, conclusion)
            fos.flush()
        }
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile,
        )
    }

    private fun drawFrameToCanvas(
        canvas: Canvas,
        output: InferenceOutput,
        conclusion: ReviewConclusion,
        progress: Float,
        pulseProgress: Float,
    ) {
        val p = progress.coerceIn(0f, 1f)
        val accentHex = when (conclusion.pattern.tone) {
            ToneCategory.POSITIVE -> "#3D6B5E"
            ToneCategory.NEUTRAL -> "#5B6B76"
            ToneCategory.RISK -> "#B86B35"
        }
        val pillBgHex = when (conclusion.pattern.tone) {
            ToneCategory.POSITIVE -> "#DCEAE4"
            ToneCategory.NEUTRAL -> "#E2E7EA"
            ToneCategory.RISK -> "#F6E5D4"
        }
        val pillFgHex = when (conclusion.pattern.tone) {
            ToneCategory.POSITIVE -> "#1E3E35"
            ToneCategory.NEUTRAL -> "#27343D"
            ToneCategory.RISK -> "#6B3814"
        }
        val accentColor = Color.parseColor(accentHex)

        // Background + Outer Ivory Card
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F6F3EC") }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), bgPaint)

        val cardRect = RectF(26f, 26f, WIDTH - 26f, HEIGHT - 26f)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FDFBF7") }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (conclusion.pattern.tone == ToneCategory.RISK) {
                Color.parseColor("#D8A682")
            } else {
                Color.parseColor("#DDD5C7")
            }
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRoundRect(cardRect, 20f, 20f, cardPaint)
        canvas.drawRoundRect(cardRect, 20f, 20f, borderPaint)

        // Brand Header
        drawBrandBadge(canvas, 50f, 50f, 32f)
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#25231F")
            textSize = 18f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        canvas.drawText("知微 · 好感度结果动图", 92f, 72f, brandPaint)

        val badgeLabel = if (conclusion.isShortDialogue) "${output.turnCount} 轮 · 短片段" else "${output.turnCount} 轮 · 离线"
        val topPillRect = RectF(394f, 54f, 490f, 80f)
        canvas.drawRoundRect(
            topPillRect,
            13f,
            13f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EFEAE0") },
        )
        canvas.drawText(
            badgeLabel,
            topPillRect.centerX(),
            71f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#5E5A52")
                textSize = 12f
                textAlign = Paint.Align.CENTER
            },
        )

        // Pattern pill + Status badge
        val patternPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(pillFgHex)
            textSize = 14f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val patternText = conclusion.pattern.displayName
        val patternWidth = patternPaint.measureText(patternText) + 32f
        val patRect = RectF(50f, 102f, 50f + patternWidth, 130f)
        canvas.drawRoundRect(patRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(pillBgHex) })
        canvas.drawCircle(64f, patRect.centerY(), 3.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(pillFgHex) })
        canvas.drawText(patternText, 74f, 121f, patternPaint)

        canvas.drawText(
            conclusion.statusBadge,
            490f,
            121f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColor
                textSize = 13.5f
                textAlign = Paint.Align.RIGHT
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            },
        )

        // Headline + Big Animated Score
        val headlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#25231F")
            textSize = 18.5f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val headlineLines = wrapLines(conclusion.headline, headlinePaint, 300f, 2)
        headlineLines.forEachIndexed { idx, line ->
            canvas.drawText(line, 50f, 165f + idx * 25f, headlinePaint)
        }

        // Vertical divider
        canvas.drawLine(
            368f,
            144f,
            368f,
            204f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#DDD5C7")
                strokeWidth = 1.5f
            },
        )

        val shownScore = (output.engagementScore * p).roundToInt()
        val scorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textSize = 38f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val denomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8A8479")
            textSize = 13f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("$shownScore", 456f, 184f, scorePaint)
        canvas.drawText("/100", 490f, 184f, denomPaint)
        val scoreSub = if (output.gateApplied) output.gateReason.displayLabel else "好感度指数"
        canvas.drawText(
            scoreSub,
            490f,
            204f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (output.gateApplied) Color.parseColor("#B86B35") else Color.parseColor("#8A8479")
                textSize = 11.5f
                textAlign = Paint.Align.RIGHT
            },
        )

        // Animated 3-axis Interaction Triangle Chart
        val triCx = WIDTH / 2f
        val triCy = 342f
        val triRadius = 86f
        val angles = doubleArrayOf(-PI / 2.0, PI / 6.0, 5.0 * PI / 6.0)

        fun triPt(idx: Int, frac: Float): Pair<Float, Float> {
            val r = triRadius * frac.coerceIn(0f, 1f)
            return (triCx + (r * cos(angles[idx])).toFloat()) to (triCy + (r * sin(angles[idx])).toFloat())
        }

        // Concentric grid triangles
        val gridFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F3EFE6") }
        val gridStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DDD5C7")
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
        }
        for ((ringIdx, frac) in listOf(1.0f, 0.66f, 0.33f).withIndex()) {
            val gp = Path()
            val (x0, y0) = triPt(0, frac)
            val (x1, y1) = triPt(1, frac)
            val (x2, y2) = triPt(2, frac)
            gp.moveTo(x0, y0)
            gp.lineTo(x1, y1)
            gp.lineTo(x2, y2)
            gp.close()
            if (ringIdx == 0) canvas.drawPath(gp, gridFill)
            canvas.drawPath(gp, gridStroke)
        }
        for (i in 0..2) {
            val (tx, ty) = triPt(i, 1f)
            canvas.drawLine(triCx, triCy, tx, ty, gridStroke)
        }

        // Animated data triangle
        val vals = floatArrayOf(
            (output.engagementScore / 100f).coerceIn(0.06f, 1f) * p,
            (output.warmthScore / 100f).coerceIn(0.06f, 1f) * p,
            (output.nonDefensiveScore / 100f).coerceIn(0.06f, 1f) * p,
        )
        val dataPts = Array(3) { idx -> triPt(idx, vals[idx]) }
        val dataPath = Path().apply {
            moveTo(dataPts[0].first, dataPts[0].second)
            lineTo(dataPts[1].first, dataPts[1].second)
            lineTo(dataPts[2].first, dataPts[2].second)
            close()
        }
        canvas.drawPath(
            dataPath,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColor
                alpha = 52
            },
        )
        canvas.drawPath(
            dataPath,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColor
                style = Paint.Style.STROKE
                strokeWidth = 3f
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
            },
        )

        val dotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FDFBF7") }
        val dotStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            style = Paint.Style.STROKE
            strokeWidth = 2.8f
        }
        for ((vx, vy) in dataPts) {
            if (pulseProgress > 0f) {
                canvas.drawCircle(
                    vx,
                    vy,
                    6f + pulseProgress * 7f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = accentColor
                        alpha = ((1f - pulseProgress * 0.7f) * 120).roundToInt().coerceIn(20, 120)
                        style = Paint.Style.STROKE
                        strokeWidth = 1.8f
                    },
                )
            }
            canvas.drawCircle(vx, vy, 5.5f, dotFill)
            canvas.drawCircle(vx, vy, 5.5f, dotStroke)
        }

        // Triangle vertex labels
        val axisNamePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5E5A52")
            textSize = 12.5f
            textAlign = Paint.Align.CENTER
        }
        val axisValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textSize = 16f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("推进意愿", triCx, 232f, axisNamePaint)
        canvas.drawText("$shownScore", triCx, 250f, axisValPaint)

        val nonDefVal = (output.nonDefensiveScore * p).roundToInt()
        val warmVal = (output.warmthScore * p).roundToInt()
        canvas.drawText("无防御度", 142f, 412f, axisNamePaint)
        canvas.drawText(
            "$nonDefVal",
            142f,
            431f,
            Paint(axisValPaint).apply {
                color = if (output.nonDefensiveScore < 55f) Color.parseColor("#B86B35") else Color.parseColor("#3D6B5E")
            },
        )
        canvas.drawText("表面温度", 398f, 412f, axisNamePaint)
        canvas.drawText(
            "$warmVal",
            398f,
            431f,
            Paint(axisValPaint).apply { color = Color.parseColor("#B86B35") },
        )

        // Risk capsules row
        drawRiskCapsule(canvas, RectF(50f, 452f, 264f, 488f), "关门 / 边界", conclusion.closingLevel)
        drawRiskCapsule(canvas, RectF(276f, 452f, 490f, 488f), "暗讽信号", conclusion.sarcasmLevel)

        // Recommended stance box
        val stanceRect = RectF(50f, 504f, 490f, 594f)
        canvas.drawRoundRect(
            stanceRect,
            12f,
            12f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F3EFE6") },
        )
        canvas.drawRoundRect(
            RectF(50f, 504f, 55f, 594f),
            3f,
            3f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor },
        )
        canvas.drawText(
            "下一步建议姿态",
            68f,
            526f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColor
                textSize = 12.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            },
        )
        val stancePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#25231F")
            textSize = 13.5f
        }
        val stanceLines = wrapLines(conclusion.recommendedStance, stancePaint, 408f, 2)
        stanceLines.forEachIndexed { idx, line ->
            canvas.drawText(line, 68f, 550f + idx * 21f, stancePaint)
        }

        // Footer disclaimer
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DDD5C7")
            strokeWidth = 1.2f
            pathEffect = DashPathEffect(floatArrayOf(5f, 5f), 0f)
        }
        canvas.drawLine(50f, 612f, WIDTH - 50f, 612f, divPaint)
        canvas.drawText(
            "由知微本机离线生成 · ${ConclusionRuleEngine.BOUNDARY_DISCLAIMER}",
            WIDTH / 2f,
            634f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#8A8479")
                textSize = 11.5f
                textAlign = Paint.Align.CENTER
            },
        )
    }

    private fun drawRiskCapsule(
        canvas: Canvas,
        rect: RectF,
        label: String,
        level: RiskLevel,
    ) {
        val elevated = level == RiskLevel.HIGH || level == RiskLevel.MODERATE
        val bgHex = if (elevated) "#F6E5D4" else "#EFEAE0"
        val fgHex = when (level) {
            RiskLevel.HIGH -> "#6B3814"
            RiskLevel.MODERATE -> "#B86B35"
            RiskLevel.LOW, RiskLevel.VERY_LOW -> "#3D6B5E"
        }
        canvas.drawRoundRect(rect, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(bgHex) })
        canvas.drawText(
            label,
            rect.left + 12f,
            rect.centerY() + 5f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#5E5A52")
                textSize = 12.5f
            },
        )
        canvas.drawText(
            level.label,
            rect.right - 12f,
            rect.centerY() + 5f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor(fgHex)
                textSize = 13f
                textAlign = Paint.Align.RIGHT
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            },
        )
    }
}
