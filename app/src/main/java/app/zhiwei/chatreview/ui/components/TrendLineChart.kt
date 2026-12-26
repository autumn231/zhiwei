package app.zhiwei.chatreview.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zhiwei.chatreview.core.model.AnalysisRecord
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Interactive multi-record trend chart with:
 * - 3 subtle horizontal semantic bands (60+ positive, 45-60 steady, <45 low)
 * - Monotone-safe smoothed engagement curve (no cubic overshoot)
 * - Dashed gap segments (>14 days) with interval pill
 * - Hollow dots for short dialogues, dashed risk halo for gated/high-risk points
 * - Optional warmth dashed overlay & optional 3-point moving average (>=5 records)
 * - Tap/scrub cursor + animated playback progress (0f..1f)
 */
private val GuideDashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
private val WarmthDashEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f))
private val MovingAvgDashEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 6f))
private val GapDashEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
private val RiskHaloDashEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f))

@Composable
fun InteractiveTrendChart(
    recordsAscending: List<AnalysisRecord>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    showWarmth: Boolean,
    showMovingAverage: Boolean,
    revealProgress: Float,
    useRelativeDays: Boolean = false,
    showNumericAxis: Boolean = false,
    showKeyNodeLabels: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val dateFormat = remember { SimpleDateFormat("MM/dd", Locale.US) }
    val reusablePath = remember { Path() }
    var chartWidthPx by remember { mutableFloatStateOf(1f) }

    val firstTs = recordsAscending.firstOrNull()?.happenedAtMs ?: 0L
    val gapDays = remember(recordsAscending) {
        recordsAscending.mapIndexed { idx, rec ->
            if (idx == 0) 0
            else maxOf(0, TimeUnit.MILLISECONDS.toDays(rec.happenedAtMs - recordsAscending[idx - 1].happenedAtMs).toInt())
        }
    }

    val movingAvg = remember(recordsAscending) {
        if (recordsAscending.size < 5) emptyList()
        else recordsAscending.indices.map { i ->
            val from = maxOf(0, i - 1)
            val to = minOf(recordsAscending.lastIndex, i + 1)
            var sum = 0f
            for (k in from..to) sum += recordsAscending[k].engagementScore
            sum / (to - from + 1)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(206.dp)
            .onSizeChanged { chartWidthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(recordsAscending.size) {
                if (recordsAscending.size <= 1) return@pointerInput
                fun pickIndexForX(xPx: Float) {
                    val leftPad = 32.dp.toPx()
                    val rightPad = 18.dp.toPx()
                    val usable = (chartWidthPx - leftPad - rightPad).coerceAtLeast(1f)
                    val fraction = ((xPx - leftPad) / usable).coerceIn(0f, 1f)
                    val idx = (fraction * (recordsAscending.size - 1)).roundToInt()
                        .coerceIn(0, recordsAscending.lastIndex)
                    onSelectIndex(idx)
                }
                detectTapGestures { offset -> pickIndexForX(offset.x) }
            }
            .pointerInput(recordsAscending.size) {
                if (recordsAscending.size <= 1) return@pointerInput
                fun pickIndexForX(xPx: Float) {
                    val leftPad = 32.dp.toPx()
                    val rightPad = 18.dp.toPx()
                    val usable = (chartWidthPx - leftPad - rightPad).coerceAtLeast(1f)
                    val fraction = ((xPx - leftPad) / usable).coerceIn(0f, 1f)
                    val idx = (fraction * (recordsAscending.size - 1)).roundToInt()
                        .coerceIn(0, recordsAscending.lastIndex)
                    onSelectIndex(idx)
                }
                detectHorizontalDragGestures { change, _ ->
                    pickIndexForX(change.position.x)
                }
            }
            .semantics {
                contentDescription = "好感度趋势图，共${recordsAscending.size}条记录"
            },
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(206.dp)
                .padding(top = 4.dp),
        ) {
            val leftPad = if (showNumericAxis) 30.dp.toPx() else 6.dp.toPx()
            val rightPad = if (showNumericAxis) 14.dp.toPx() else 6.dp.toPx()
            val topPad = 12.dp.toPx()
            val bottomPad = 28.dp.toPx()

            val plotLeft = leftPad
            val plotRight = size.width - rightPad
            val plotTop = topPad
            val plotBottom = size.height - bottomPad
            val plotW = (plotRight - plotLeft).coerceAtLeast(1f)
            val plotH = (plotBottom - plotTop).coerceAtLeast(1f)

            fun yFor(score: Float): Float =
                plotBottom - (score.coerceIn(0f, 100f) / 100f) * plotH

            // 3 subtle horizontal semantic reference bands
            val y60 = yFor(60f)
            val y45 = yFor(45f)
            val bandGap = if (showNumericAxis) 0f else 3.dp.toPx()
            val bandRadius = if (showNumericAxis) CornerRadius.Zero else CornerRadius(10.dp.toPx())
            drawRoundRect(
                ZhiweiPalette.BandPositive,
                Offset(plotLeft, plotTop),
                Size(plotW, (y60 - plotTop - bandGap).coerceAtLeast(1f)),
                cornerRadius = bandRadius,
            )
            drawRoundRect(
                ZhiweiPalette.BandNeutral,
                Offset(plotLeft, y60),
                Size(plotW, (y45 - y60 - bandGap).coerceAtLeast(1f)),
                cornerRadius = bandRadius,
            )
            drawRoundRect(
                ZhiweiPalette.BandLow,
                Offset(plotLeft, y45),
                Size(plotW, (plotBottom - y45).coerceAtLeast(1f)),
                cornerRadius = bandRadius,
            )

            val bandLabelStyle = TextStyle(
                color = ZhiweiPalette.StoneMuted.copy(alpha = 0.9f),
                fontSize = 10.sp,
            )
            if (showNumericAxis) {
                val axisStyle = TextStyle(
                    color = ZhiweiPalette.StoneMuted,
                    fontSize = 10.5.sp,
                    fontFeatureSettings = "tnum",
                )
                val m60 = textMeasurer.measure("60", axisStyle)
                val m45 = textMeasurer.measure("45", axisStyle)
                drawText(m60, topLeft = Offset((plotLeft - m60.size.width - 6.dp.toPx()).coerceAtLeast(2.dp.toPx()), y60 - m60.size.height / 2f))
                drawText(m45, topLeft = Offset((plotLeft - m45.size.width - 6.dp.toPx()).coerceAtLeast(2.dp.toPx()), y45 - m45.size.height / 2f))

                val mPos = textMeasurer.measure("积极 60+", bandLabelStyle)
                val mMid = textMeasurer.measure("平稳", bandLabelStyle)
                val mLow = textMeasurer.measure("偏淡", bandLabelStyle)
                drawText(mPos, topLeft = Offset(plotLeft + 6.dp.toPx(), plotTop + 5.dp.toPx()))
                drawText(mMid, topLeft = Offset(plotRight - mMid.size.width - 18.dp.toPx(), (y60 + y45) / 2f - mMid.size.height / 2f))
                drawText(mLow, topLeft = Offset(plotRight - mLow.size.width - 18.dp.toPx(), plotBottom - mLow.size.height - 5.dp.toPx()))
            } else {
                val mPos = textMeasurer.measure("热络", bandLabelStyle)
                val mMid = textMeasurer.measure("平稳", bandLabelStyle)
                val mLow = textMeasurer.measure("偏凉", bandLabelStyle)
                drawText(mPos, topLeft = Offset(plotLeft + 10.dp.toPx(), (plotTop + y60) / 2f - mPos.size.height / 2f))
                drawText(mMid, topLeft = Offset(plotLeft + 10.dp.toPx(), (y60 + y45) / 2f - mMid.size.height / 2f))
                drawText(mLow, topLeft = Offset(plotLeft + 10.dp.toPx(), (y45 + plotBottom) / 2f - mLow.size.height / 2f))
            }

            if (recordsAscending.isEmpty()) return@Canvas

            val n = recordsAscending.size
            val curveLeft = if (showNumericAxis) plotLeft + 10.dp.toPx() else plotLeft + 36.dp.toPx()
            val curveRight = plotRight - 16.dp.toPx()
            val xs = FloatArray(n) { i ->
                if (n == 1) (curveLeft + curveRight) / 2f
                else curveLeft + i.toFloat() / (n - 1) * (curveRight - curveLeft).coerceAtLeast(1f)
            }

            // Selected vertical guide line
            val clampedSel = selectedIndex.coerceIn(0, n - 1)
            drawLine(
                color = ZhiweiPalette.StoneMuted.copy(alpha = 0.45f),
                start = Offset(xs[clampedSel], plotTop),
                end = Offset(xs[clampedSel], plotBottom),
                strokeWidth = 1.dp.toPx(),
                pathEffect = GuideDashEffect,
            )

            // Visible segment cutoff based on revealProgress (0..1)
            val maxRevealPos = if (n <= 1) 1f else revealProgress.coerceIn(0f, 1f) * (n - 1)

            // Optional warmth dashed line
            if (showWarmth && n >= 2) {
                for (i in 1 until n) {
                    if (i - 1 >= maxRevealPos) break
                    val segFrac = (maxRevealPos - (i - 1)).coerceIn(0f, 1f)
                    val x0 = xs[i - 1]
                    val y0 = yFor(recordsAscending[i - 1].warmthScore)
                    val x1 = x0 + (xs[i] - x0) * segFrac
                    val y1 = y0 + (yFor(recordsAscending[i].warmthScore) - y0) * segFrac
                    drawLine(
                        color = ZhiweiPalette.TerracottaRisk.copy(alpha = 0.72f),
                        start = Offset(x0, y0),
                        end = Offset(x1, y1),
                        strokeWidth = 1.6.dp.toPx(),
                        pathEffect = WarmthDashEffect,
                    )
                }
                for (i in 0 until n) {
                    if (i.toFloat() > maxRevealPos + 0.01f) break
                    val pt = Offset(xs[i], yFor(recordsAscending[i].warmthScore))
                    drawCircle(ZhiweiPalette.IvoryCard, 3.dp.toPx(), pt)
                    drawCircle(ZhiweiPalette.TerracottaRisk.copy(alpha = 0.8f), 3.dp.toPx(), pt, style = Stroke(1.3.dp.toPx()))
                }
            }

            // Optional 3-point moving average line
            if (showMovingAverage && movingAvg.size == n && n >= 5) {
                reusablePath.rewind()
                for (i in 0 until n) {
                    if (i.toFloat() > maxRevealPos + 0.01f) break
                    val x = xs[i]
                    val y = yFor(movingAvg[i])
                    if (i == 0) reusablePath.moveTo(x, y) else reusablePath.lineTo(x, y)
                }
                drawPath(
                    path = reusablePath,
                    color = ZhiweiPalette.SlateSecondary.copy(alpha = 0.55f),
                    style = Stroke(width = 1.8.dp.toPx(), pathEffect = MovingAvgDashEffect),
                )
            }

            // Engagement main monotone curve (horizontal-tangent Hermite / Bezier guarantees zero overshoot)
            val mainCurveStroke = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
            for (i in 1 until n) {
                if (i - 1 >= maxRevealPos) break
                val segFrac = (maxRevealPos - (i - 1)).coerceIn(0f, 1f)
                val x0 = xs[i - 1]
                val y0 = yFor(recordsAscending[i - 1].engagementScore)
                val x1 = xs[i]
                val y1 = yFor(recordsAscending[i].engagementScore)

                if (gapDays[i] > 14) {
                    val tx = x0 + (x1 - x0) * segFrac
                    val ty = y0 + (y1 - y0) * segFrac
                    drawLine(
                        color = ZhiweiPalette.StoneMuted,
                        start = Offset(x0, y0),
                        end = Offset(tx, ty),
                        strokeWidth = 1.8.dp.toPx(),
                        pathEffect = GapDashEffect,
                    )
                    if (showNumericAxis && segFrac > 0.7f) {
                        val gapLabel = "间隔 ${gapDays[i]} 天"
                        val measured = textMeasurer.measure(
                            gapLabel,
                            TextStyle(color = ZhiweiPalette.WarmGraphite, fontSize = 9.sp),
                        )
                        val midX = (x0 + x1) / 2f + 12.dp.toPx()
                        val midY = (maxOf(y0, y1) + 12.dp.toPx()).coerceAtMost(plotBottom - measured.size.height - 6.dp.toPx())
                        val clampedX = midX.coerceIn(
                            plotLeft + measured.size.width / 2f + 6.dp.toPx(),
                            plotRight - measured.size.width / 2f - 6.dp.toPx(),
                        )
                        drawRoundRect(
                            color = ZhiweiPalette.OatContainer,
                            topLeft = Offset(clampedX - measured.size.width / 2f - 5.dp.toPx(), midY - 2.dp.toPx()),
                            size = Size(measured.size.width + 10.dp.toPx(), measured.size.height + 4.dp.toPx()),
                            cornerRadius = CornerRadius(10.dp.toPx()),
                        )
                        drawText(
                            measured,
                            topLeft = Offset(clampedX - measured.size.width / 2f, midY),
                        )
                    }
                } else {
                    reusablePath.rewind()
                    reusablePath.moveTo(x0, y0)
                    val midX = (x0 + x1) / 2f
                    if (segFrac >= 0.999f) {
                        reusablePath.cubicTo(midX, y0, midX, y1, x1, y1)
                    } else {
                        val steps = 12
                        val maxT = segFrac
                        for (s in 1..steps) {
                            val t = maxT * s / steps
                            val u = 1f - t
                            val px = u * u * u * x0 + 3 * u * u * t * midX + 3 * u * t * t * midX + t * t * t * x1
                            val py = u * u * u * y0 + 3 * u * u * t * y0 + 3 * u * t * t * y1 + t * t * t * y1
                            reusablePath.lineTo(px, py)
                        }
                    }
                    drawPath(reusablePath, ZhiweiPalette.SagePrimary, style = mainCurveStroke)
                }
            }

            // Nodes & X-axis labels
            val labelStep = maxOf(1, (n + 5) / 6)
            val lowestRiskIdx = if (showKeyNodeLabels && n >= 3) {
                recordsAscending.indices
                    .filter { idx ->
                        idx != n - 1 && (recordsAscending[idx].gateApplied ||
                            recordsAscending[idx].closingProb >= 0.50f ||
                            recordsAscending[idx].engagementScore < 45f)
                    }
                    .minByOrNull { recordsAscending[it].engagementScore }
            } else {
                null
            }
            for (i in 0 until n) {
                val rec = recordsAscending[i]
                val x = xs[i]
                val y = yFor(rec.engagementScore)
                val isRisk = rec.gateApplied || rec.closingProb >= 0.50f || rec.sarcasmProb >= 0.50f
                val isSelected = i == clampedSel

                if (i.toFloat() <= maxRevealPos + 0.01f) {
                    val nodeColor = when {
                        isRisk -> ZhiweiPalette.TerracottaRisk
                        rec.engagementScore >= 60f -> ZhiweiPalette.SagePrimary
                        else -> ZhiweiPalette.SlateSecondary
                    }

                    if (isSelected) {
                        drawCircle(
                            color = nodeColor.copy(alpha = 0.16f),
                            radius = 11.dp.toPx(),
                            center = Offset(x, y),
                        )
                    }

                    if (isRisk) {
                        drawCircle(
                            color = ZhiweiPalette.TerracottaRisk.copy(alpha = 0.75f),
                            radius = 8.5.dp.toPx(),
                            center = Offset(x, y),
                            style = Stroke(width = 1.3.dp.toPx(), pathEffect = RiskHaloDashEffect),
                        )
                    }

                    if (rec.isShortDialogue) {
                        drawCircle(ZhiweiPalette.IvoryCard, 4.5.dp.toPx(), Offset(x, y))
                        drawCircle(nodeColor, 4.5.dp.toPx(), Offset(x, y), style = Stroke(2.dp.toPx()))
                        if (showNumericAxis && n <= 9) {
                            val tag = textMeasurer.measure("短片段", TextStyle(color = ZhiweiPalette.WarmGraphite, fontSize = 9.sp))
                            drawText(tag, topLeft = Offset((x - tag.size.width / 2f).coerceIn(plotLeft, plotRight - tag.size.width), y - 18.dp.toPx()))
                        }
                    } else {
                        drawCircle(ZhiweiPalette.IvoryCard, 5.5.dp.toPx(), Offset(x, y))
                        drawCircle(nodeColor, 3.8.dp.toPx(), Offset(x, y))
                    }

                    // Key turning point / latest node semantic labels (consumer mode)
                    if (showKeyNodeLabels && !showNumericAxis) {
                        if (i == n - 1) {
                            val lbl = textMeasurer.measure(
                                rec.patternId.shortTrendLabel,
                                TextStyle(color = ZhiweiPalette.CharcoalInk, fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                            )
                            val lx = (x - lbl.size.width / 2f).coerceIn(plotLeft + 4.dp.toPx(), plotRight - lbl.size.width - 4.dp.toPx())
                            val ly = (y - lbl.size.height - 9.dp.toPx()).coerceAtLeast(plotTop + 2.dp.toPx())
                            drawText(lbl, topLeft = Offset(lx, ly))
                        } else if (i == lowestRiskIdx) {
                            val lbl = textMeasurer.measure(
                                rec.patternId.shortTrendLabel,
                                TextStyle(color = ZhiweiPalette.TerracottaRisk, fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                            )
                            val lx = (x - lbl.size.width / 2f).coerceIn(plotLeft + 4.dp.toPx(), plotRight - lbl.size.width - 4.dp.toPx())
                            val ly = (y + 10.dp.toPx()).coerceAtMost(plotBottom - lbl.size.height - 2.dp.toPx())
                            drawText(lbl, topLeft = Offset(lx, ly))
                        }
                    }
                }

                if (i == 0 || i == n - 1 || i % labelStep == 0 || isSelected) {
                    // Avoid overlapping adjacent X labels
                    val tooCloseToEnd = i != n - 1 && n > 2 && abs(xs[n - 1] - x) < 34.dp.toPx()
                    if (!tooCloseToEnd) {
                        val xText = if (useRelativeDays) {
                            val day = maxOf(1, TimeUnit.MILLISECONDS.toDays(rec.happenedAtMs - firstTs).toInt() + 1)
                            "第${day}天"
                        } else {
                            dateFormat.format(Date(rec.happenedAtMs))
                        }
                        val style = TextStyle(
                            color = if (isSelected) ZhiweiPalette.CharcoalInk else ZhiweiPalette.StoneMuted,
                            fontSize = 10.5.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            fontFeatureSettings = "tnum",
                        )
                        val m = textMeasurer.measure(xText, style)
                        val tx = (x - m.size.width / 2f).coerceIn(plotLeft, size.width - m.size.width - 4.dp.toPx())
                        drawText(m, topLeft = Offset(tx, plotBottom + 8.dp.toPx()))
                    }
                }
            }
        }
    }
}

/**
 * Compact sparkline for contact list cards (handles 1-point baseline gracefully).
 */
@Composable
fun MiniSparkline(
    scores: List<Float>,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val pad = 4.dp.toPx()
            val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            var cachedPath: Path? = null
            var lastPt = Offset.Zero

            if (scores.size >= 2) {
                val minS = minOf(scores.min(), 30f)
                val maxS = maxOf(scores.max(), 75f)
                val span = (maxS - minS).coerceAtLeast(15f)
                val path = Path()
                for (idx in scores.indices) {
                    val x = pad + idx.toFloat() / (scores.size - 1) * (w - pad * 2)
                    val y = h - pad - ((scores[idx] - minS) / span) * (h - pad * 2)
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    lastPt = Offset(x, y)
                }
                cachedPath = path
            }

            onDrawBehind {
                if (scores.isEmpty()) return@onDrawBehind
                if (scores.size == 1) {
                    val cy = h / 2f
                    drawLine(
                        color = ZhiweiPalette.InkStrongOutline,
                        start = Offset(pad, cy),
                        end = Offset(w - pad, cy),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = GuideDashEffect,
                    )
                    drawCircle(color = accentColor, radius = 3.5.dp.toPx(), center = Offset(w / 2f, cy))
                    return@onDrawBehind
                }
                cachedPath?.let { path ->
                    drawPath(path = path, color = accentColor, style = stroke)
                    drawCircle(color = accentColor, radius = 3.dp.toPx(), center = lastPt)
                }
            }
        },
    )
}
