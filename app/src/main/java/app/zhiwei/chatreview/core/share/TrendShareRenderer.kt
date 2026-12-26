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
import app.zhiwei.chatreview.core.model.AnalysisRecord
import app.zhiwei.chatreview.core.model.ContactProfile
import app.zhiwei.chatreview.core.model.TrendShareModel
import app.zhiwei.chatreview.core.model.TrendSharePoint
import app.zhiwei.chatreview.core.rules.ConclusionRuleEngine
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

object TrendShareModelBuilder {

    fun build(
        contact: ContactProfile,
        recordsAscending: List<AnalysisRecord>,
    ): TrendShareModel {
        val sorted = recordsAscending.sortedWith(compareBy<AnalysisRecord> { it.happenedAtMs }.thenBy { it.createdAtMs })
        val firstTs = sorted.firstOrNull()?.happenedAtMs ?: System.currentTimeMillis()
        val lastTs = sorted.lastOrNull()?.happenedAtMs ?: firstTs
        val spanDays = maxOf(1, TimeUnit.MILLISECONDS.toDays(lastTs - firstTs).toInt() + 1)

        val points = sorted.mapIndexed { idx, rec ->
            val relDay = maxOf(1, TimeUnit.MILLISECONDS.toDays(rec.happenedAtMs - firstTs).toInt() + 1)
            val gapDays = if (idx == 0) {
                0
            } else {
                maxOf(0, TimeUnit.MILLISECONDS.toDays(rec.happenedAtMs - sorted[idx - 1].happenedAtMs).toInt())
            }
            TrendSharePoint(
                happenedAtMs = rec.happenedAtMs,
                relativeDay = relDay,
                engagementScore = rec.engagementScore,
                warmthScore = rec.warmthScore,
                isShortDialogue = rec.isShortDialogue,
                isRiskPoint = rec.gateApplied || rec.closingProb >= 0.50f || rec.sarcasmProb >= 0.50f,
                gapDaysBefore = gapDays,
            )
        }

        val latest = sorted.lastOrNull()
        val first = sorted.firstOrNull()
        val delta = if (latest != null && first != null) {
            latest.engagementScore.roundToInt() - first.engagementScore.roundToInt()
        } else {
            0
        }

        val trendSummary = computeTrendSummary(sorted)

        return TrendShareModel(
            contactRealName = contact.displayName,
            relationLabel = contact.relationTag.label,
            points = points,
            latestScore = latest?.engagementScore?.roundToInt() ?: 0,
            latestPatternName = latest?.patternId?.displayName ?: "礼貌平稳型",
            firstToLatestDelta = delta,
            spanDays = spanDays,
            trendSummary = trendSummary,
        )
    }

    fun computeTrendSummary(sortedRecords: List<AnalysisRecord>): String {
        if (sortedRecords.isEmpty()) return "暂无记录"
        if (sortedRecords.size == 1) return "初次记录"
        val recent = sortedRecords.takeLast(minOf(3, sortedRecords.size))
        val firstRecent = recent.first().engagementScore
        val lastRecent = recent.last().engagementScore
        val diff = lastRecent - firstRecent
        return when {
            diff >= 8f -> "整体在慢慢升温"
            diff >= 3f -> "最近有在升温"
            diff <= -8f -> "最近明显变凉"
            diff <= -3f -> "最近节奏略放缓"
            else -> "整体保持平稳"
        }
    }
}

/**
 * Renders a privacy-redacted static PNG trend card off-screen using native Android Canvas.
 * Physically isolated from chat transcripts and user memos.
 */
object TrendSharePngRenderer {

    private const val WIDTH = 1080
    private const val HEIGHT = 1280

    fun renderBitmap(
        model: TrendShareModel,
        hideRealName: Boolean,
        useRelativeDays: Boolean,
        showWarmthLine: Boolean = true,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F6F3EC") }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), bgPaint)

        // Outer ivory card
        val cardRect = RectF(56f, 56f, WIDTH - 56f, HEIGHT - 56f)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FDFBF7") }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DDD5C7")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(cardRect, 40f, 40f, cardPaint)
        canvas.drawRoundRect(cardRect, 40f, 40f, strokePaint)

        // Brand badge
        val badgeRect = RectF(108f, 112f, 176f, 180f)
        val sagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3D6B5E") }
        canvas.drawRoundRect(badgeRect, 18f, 18f, sagePaint)
        val leafPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FBF9F5")
            style = Paint.Style.STROKE
            strokeWidth = 5f
            strokeCap = Paint.Cap.ROUND
        }
        val leafPath = Path().apply {
            moveTo(126f, 162f)
            cubicTo(126f, 138f, 138f, 126f, 160f, 126f)
            cubicTo(160f, 150f, 148f, 162f, 126f, 162f)
        }
        canvas.drawPath(leafPath, leafPaint)
        canvas.drawLine(126f, 162f, 148f, 140f, leafPaint)

        val brandTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#25231F")
            textSize = 36f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        canvas.drawText("知微 · 好感度趋势卡", 198f, 160f, brandTextPaint)

        if (hideRealName) {
            val pillRect = RectF(818f, 120f, 968f, 172f)
            val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#DCEAE4") }
            canvas.drawRoundRect(pillRect, 26f, 26f, pillBg)
            val pillText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1E3E35")
                textSize = 26f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            canvas.drawText("已脱敏", pillRect.centerX(), 155f, pillText)
        }

        // Title & Subtitle
        val titleStr = if (hideRealName) "某段关系的好感度趋势" else "与「${model.contactRealName}」的好感度趋势"
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#25231F")
            textSize = 52f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        canvas.drawText(titleStr, 108f, 266f, titlePaint)

        val rangeText = if (useRelativeDays) "第 1 天至第 ${model.spanDays} 天" else "跨越 ${model.spanDays} 天"
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5E5A52")
            textSize = 30f
        }
        canvas.drawText("共 ${model.points.size} 次测算 · $rangeText · ${model.trendSummary}", 108f, 320f, subtitlePaint)

        // Chart area
        val chartLeft = 154f
        val chartRight = 964f
        val chartTop = 390f
        val chartBottom = 790f
        val chartHeight = chartBottom - chartTop

        fun yForScore(score: Float): Float {
            val clamped = score.coerceIn(0f, 100f)
            return chartBottom - (clamped / 100f) * chartHeight
        }

        // Semantic background bands: 60..100, 45..60, 0..45
        val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        bandPaint.color = Color.parseColor("#EBF2EE")
        canvas.drawRect(chartLeft, chartTop, chartRight, yForScore(60f), bandPaint)
        bandPaint.color = Color.parseColor("#F3EFE6")
        canvas.drawRect(chartLeft, yForScore(60f), chartRight, yForScore(45f), bandPaint)
        bandPaint.color = Color.parseColor("#F1E7DD")
        canvas.drawRect(chartLeft, yForScore(45f), chartRight, chartBottom, bandPaint)

        val axisLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8A8479")
            textSize = 24f
        }
        canvas.drawText("积极 60+", chartLeft + 18f, chartTop + 34f, axisLabelPaint)
        canvas.drawText("平稳", chartRight - 72f, yForScore(52f) + 8f, axisLabelPaint)
        canvas.drawText("偏淡", chartRight - 72f, chartBottom - 20f, axisLabelPaint)
        canvas.drawText("60", chartLeft - 48f, yForScore(60f) + 8f, axisLabelPaint)
        canvas.drawText("45", chartLeft - 48f, yForScore(45f) + 8f, axisLabelPaint)

        val pts = model.points
        if (pts.isNotEmpty()) {
            val n = pts.size
            val xCoords = FloatArray(n) { i ->
                if (n == 1) (chartLeft + chartRight) / 2f
                else chartLeft + 44f + i.toFloat() / (n - 1) * (chartRight - chartLeft - 88f)
            }

            // Warmth dashed line
            if (showWarmthLine && n >= 2) {
                val warmthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#B86B35")
                    style = Paint.Style.STROKE
                    strokeWidth = 4.5f
                    pathEffect = DashPathEffect(floatArrayOf(12f, 10f), 0f)
                }
                val wp = Path()
                for (i in 0 until n) {
                    val x = xCoords[i]
                    val y = yForScore(pts[i].warmthScore)
                    if (i == 0) wp.moveTo(x, y) else wp.lineTo(x, y)
                }
                canvas.drawPath(wp, warmthPaint)
                val warmDotBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FDFBF7") }
                val warmDotStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#B86B35")
                    style = Paint.Style.STROKE
                    strokeWidth = 3.5f
                }
                for (i in 0 until n) {
                    canvas.drawCircle(xCoords[i], yForScore(pts[i].warmthScore), 8f, warmDotBg)
                    canvas.drawCircle(xCoords[i], yForScore(pts[i].warmthScore), 8f, warmDotStroke)
                }
            }

            // Engagement main curve segments (dashed on >14d gap)
            val mainLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#3D6B5E")
                style = Paint.Style.STROKE
                strokeWidth = 7f
                strokeCap = Paint.Cap.ROUND
            }
            val gapLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#8A8479")
                style = Paint.Style.STROKE
                strokeWidth = 5f
                pathEffect = DashPathEffect(floatArrayOf(14f, 12f), 0f)
            }
            for (i in 1 until n) {
                val x0 = xCoords[i - 1]
                val y0 = yForScore(pts[i - 1].engagementScore)
                val x1 = xCoords[i]
                val y1 = yForScore(pts[i].engagementScore)
                if (pts[i].gapDaysBefore > 14) {
                    canvas.drawLine(x0, y0, x1, y1, gapLinePaint)
                } else {
                    val midX = (x0 + x1) / 2f
                    val seg = Path().apply {
                        moveTo(x0, y0)
                        cubicTo(midX, y0, midX, y1, x1, y1)
                    }
                    canvas.drawPath(seg, mainLinePaint)
                }
            }

            // Nodes & X labels
            val sdf = SimpleDateFormat("MM/dd", Locale.US)
            val xLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#5E5A52")
                textSize = 23f
                textAlign = Paint.Align.CENTER
            }
            val labelStep = maxOf(1, (n + 5) / 6)

            for (i in 0 until n) {
                val x = xCoords[i]
                val y = yForScore(pts[i].engagementScore)
                val p = pts[i]
                val nodeColor = when {
                    p.isRiskPoint -> Color.parseColor("#B86B35")
                    p.engagementScore >= 60f -> Color.parseColor("#3D6B5E")
                    else -> Color.parseColor("#5B6B76")
                }

                if (p.isRiskPoint) {
                    val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.parseColor("#B86B35")
                        style = Paint.Style.STROKE
                        strokeWidth = 3f
                        pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
                    }
                    canvas.drawCircle(x, y, 22f, ring)
                }

                if (p.isShortDialogue) {
                    val hollowBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FDFBF7") }
                    val hollowStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = nodeColor
                        style = Paint.Style.STROKE
                        strokeWidth = 5f
                    }
                    canvas.drawCircle(x, y, 12f, hollowBg)
                    canvas.drawCircle(x, y, 12f, hollowStroke)
                } else {
                    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = nodeColor }
                    val whiteHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FDFBF7") }
                    canvas.drawCircle(x, y, 14f, whiteHalo)
                    canvas.drawCircle(x, y, 10f, fill)
                }

                if (i == 0 || i == n - 1 || i % labelStep == 0) {
                    val lbl = if (useRelativeDays) "第${p.relativeDay}天" else sdf.format(Date(p.happenedAtMs))
                    canvas.drawText(lbl, x, chartBottom + 42f, xLabelPaint)
                }
            }
        }

        // Summary 3-column metrics strip
        val stripRect = RectF(108f, 886f, WIDTH - 108f, 1046f)
        val stripBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F3EFE6") }
        canvas.drawRoundRect(stripRect, 24f, 24f, stripBg)

        val colW = stripRect.width() / 3f
        val metricValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#3D6B5E")
            textSize = 44f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val metricLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5E5A52")
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        val deltaText = when {
            model.firstToLatestDelta > 0 -> "+${model.firstToLatestDelta}"
            else -> "${model.firstToLatestDelta}"
        }

        val cx1 = stripRect.left + colW * 0.5f
        val cx2 = stripRect.left + colW * 1.5f
        val cx3 = stripRect.left + colW * 2.5f

        canvas.drawText("${model.latestScore}", cx1, 958f, metricValuePaint)
        canvas.drawText("最新好感度", cx1, 1006f, metricLabelPaint)

        val patternPaint = Paint(metricValuePaint).apply {
            color = Color.parseColor("#25231F")
            textSize = 34f
        }
        canvas.drawText(model.latestPatternName, cx2, 956f, patternPaint)
        canvas.drawText("当前形态", cx2, 1006f, metricLabelPaint)

        canvas.drawText(deltaText, cx3, 958f, metricValuePaint)
        canvas.drawText("较首次变化", cx3, 1006f, metricLabelPaint)

        // Divider & fixed boundary disclaimer watermark
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DDD5C7")
            strokeWidth = 2f
            pathEffect = DashPathEffect(floatArrayOf(10f, 10f), 0f)
        }
        canvas.drawLine(108f, 1106f, WIDTH - 108f, 1106f, divPaint)

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8A8479")
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            "由知微本机离线生成 · ${ConclusionRuleEngine.BOUNDARY_DISCLAIMER}",
            WIDTH / 2f,
            1164f,
            footerPaint,
        )

        return bmp
    }

    fun exportToShareUri(
        context: Context,
        model: TrendShareModel,
        hideRealName: Boolean,
        useRelativeDays: Boolean,
        showWarmthLine: Boolean = true,
    ): Uri {
        val shareDir = File(context.cacheDir, "share").apply { mkdirs() }
        // Clean previous exported PNGs to avoid stale clutter
        shareDir.listFiles()?.forEach { it.delete() }
        val outFile = File(shareDir, "zhiwei_trend_${System.currentTimeMillis()}.png")
        val bmp = renderBitmap(model, hideRealName, useRelativeDays, showWarmthLine)
        try {
            FileOutputStream(outFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                fos.flush()
            }
        } finally {
            bmp.recycle()
        }
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile,
        )
    }
}
