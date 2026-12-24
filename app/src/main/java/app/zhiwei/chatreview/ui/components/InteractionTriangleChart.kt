package app.zhiwei.chatreview.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zhiwei.chatreview.core.model.RiskLevel
import app.zhiwei.chatreview.core.model.ToneCategory
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 3-axis positive-unified triangle radar chart:
 * - Top vertex: 推进意愿 (engagementScore, 0..100)
 * - Bottom-right vertex: 表面温度 (warmthScore, 0..100)
 * - Bottom-left vertex: 无防御度 (100 * (1 - max(closing, sarcasm)), 0..100)
 * Paired with independent Closing & Sarcasm risk capsules directly underneath.
 */
@Composable
fun InteractionTriangleSection(
    engagementScore: Float,
    warmthScore: Float,
    nonDefensiveScore: Float,
    tone: ToneCategory,
    closingLevel: RiskLevel,
    sarcasmLevel: RiskLevel,
    modifier: Modifier = Modifier,
    revealProgress: Float? = null,
    settlePulseProgress: Float? = null,
) {
    val ownEntrance = if (revealProgress == null || settlePulseProgress == null) {
        rememberResultEntranceState(
            key = Triple(engagementScore, warmthScore, nonDefensiveScore),
        )
    } else {
        null
    }
    val animProgress = (revealProgress ?: ownEntrance?.bloomProgress ?: 1f).coerceIn(0f, 1f)
    val pulseProgress = (settlePulseProgress ?: ownEntrance?.settlePulseProgress ?: 0f).coerceIn(0f, 1f)

    var selectedAxisHint by remember { mutableStateOf<String?>(null) }

    val accentColor = when (tone) {
        ToneCategory.POSITIVE -> ZhiweiPalette.SagePrimary
        ToneCategory.NEUTRAL -> ZhiweiPalette.SlateSecondary
        ToneCategory.RISK -> ZhiweiPalette.TerracottaRisk
    }

    val shownEngagement = (engagementScore * animProgress).roundToInt()
    val shownWarmth = (warmthScore * animProgress).roundToInt()
    val shownNonDefensive = (nonDefensiveScore * animProgress).roundToInt()

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Top vertex label (clickable for plain-language explanation)
        AxisLabelButton(
            title = "推进意愿",
            value = shownEngagement,
            targetValue = engagementScore.roundToInt(),
            valueColor = accentColor,
            onClick = {
                selectedAxisHint = "推进意愿：对方延展话题、投入互动及回应节奏的好感度核心主分（已含风险门控）。"
            },
        )

        Spacer(Modifier.height(2.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(122.dp)
                .semantics {
                    contentDescription =
                        "好感度信号三角图：推进意愿${engagementScore.roundToInt()}，表面温度${warmthScore.roundToInt()}，无防御度${nonDefensiveScore.roundToInt()}"
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier.size(width = 148.dp, height = 118.dp),
            ) {
                val cx = size.width / 2f
                val cy = size.height * 0.61f
                val radius = minOf(size.width * 0.41f, size.height * 0.50f)

                val angles = listOf(
                    -PI / 2.0,         // Top: Engagement
                    PI / 6.0,          // Bottom-Right: Warmth
                    5.0 * PI / 6.0,    // Bottom-Left: Non-defensive
                )

                fun pointAt(angleRad: Double, fraction: Float): Offset {
                    val r = radius * fraction.coerceIn(0f, 1f)
                    return Offset(
                        x = cx + (r * cos(angleRad)).toFloat(),
                        y = cy + (r * sin(angleRad)).toFloat(),
                    )
                }

                // 3 concentric triangle grid rings (33%, 66%, 100%)
                listOf(0.33f, 0.66f, 1.0f).forEachIndexed { idx, frac ->
                    val gridPath = Path().apply {
                        val p0 = pointAt(angles[0], frac)
                        moveTo(p0.x, p0.y)
                        lineTo(pointAt(angles[1], frac).x, pointAt(angles[1], frac).y)
                        lineTo(pointAt(angles[2], frac).x, pointAt(angles[2], frac).y)
                        close()
                    }
                    if (idx == 2) {
                        drawPath(gridPath, color = ZhiweiPalette.LinenLow.copy(alpha = 0.55f))
                    }
                    drawPath(
                        path = gridPath,
                        color = ZhiweiPalette.InkOutline,
                        style = Stroke(width = if (idx == 2) 1.3.dp.toPx() else 1.dp.toPx()),
                    )
                }

                // Spokes from center
                angles.forEach { ang ->
                    drawLine(
                        color = ZhiweiPalette.InkOutline.copy(alpha = 0.8f),
                        start = Offset(cx, cy),
                        end = pointAt(ang, 1f),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                // Data triangle
                val values = listOf(
                    (engagementScore / 100f).coerceIn(0.06f, 1f) * animProgress,
                    (warmthScore / 100f).coerceIn(0.06f, 1f) * animProgress,
                    (nonDefensiveScore / 100f).coerceIn(0.06f, 1f) * animProgress,
                )
                val pts = angles.mapIndexed { i, ang -> pointAt(ang, values[i]) }
                val dataPath = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    lineTo(pts[1].x, pts[1].y)
                    lineTo(pts[2].x, pts[2].y)
                    close()
                }
                drawPath(path = dataPath, color = accentColor.copy(alpha = 0.18f))
                drawPath(
                    path = dataPath,
                    color = accentColor,
                    style = Stroke(
                        width = 2.4.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )

                // Vertices hollow dots + subtle settle pulse ring (synced with ResultShareGifRenderer)
                pts.forEach { pt ->
                    if (pulseProgress > 0f) {
                        val pulseAlpha = ((1f - pulseProgress * 0.7f) * 0.47f).coerceIn(0.08f, 0.47f)
                        drawCircle(
                            color = accentColor.copy(alpha = pulseAlpha),
                            radius = (5.5f + pulseProgress * 6.5f).dp.toPx(),
                            center = pt,
                            style = Stroke(width = 1.6.dp.toPx()),
                        )
                    }
                    drawCircle(color = ZhiweiPalette.IvoryCard, radius = 5.5.dp.toPx(), center = pt)
                    drawCircle(
                        color = accentColor,
                        radius = 5.5.dp.toPx(),
                        center = pt,
                        style = Stroke(width = 2.4.dp.toPx()),
                    )
                }
            }
        }

        // Bottom two vertex labels
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            AxisLabelButton(
                title = "无防御度",
                value = shownNonDefensive,
                targetValue = nonDefensiveScore.roundToInt(),
                valueColor = if (nonDefensiveScore < 55f) ZhiweiPalette.TerracottaRisk else ZhiweiPalette.SagePrimary,
                onClick = {
                    selectedAxisHint = "无防御度：未检出显性关门/边界或反讽信号的程度，数值越低表示防御或反差越明显。"
                },
            )
            AxisLabelButton(
                title = "表面温度",
                value = shownWarmth,
                targetValue = warmthScore.roundToInt(),
                valueColor = ZhiweiPalette.TerracottaRisk,
                onClick = {
                    selectedAxisHint = "表面温度：字面措辞的热情与礼貌程度，不直接等同于真实推进意愿。"
                },
            )
        }

        if (selectedAxisHint != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = selectedAxisHint.orEmpty(),
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                color = ZhiweiPalette.WarmGraphite,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ZhiweiPalette.LinenLow)
                    .clickable { selectedAxisHint = null }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            )
        }

        Spacer(Modifier.height(10.dp))

        // Two independent risk capsules underneath the triangle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RiskCapsule(
                label = "关门 / 边界",
                level = closingLevel,
                modifier = Modifier.weight(1f),
            )
            RiskCapsule(
                label = "暗讽信号",
                level = sarcasmLevel,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun AxisLabelButton(
    title: String,
    value: Int,
    targetValue: Int,
    valueColor: Color,
    onClick: () -> Unit,
) {
    val valueStyle = MaterialTheme.typography.titleMedium.copy(
        fontSize = 16.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum",
    )
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = ZhiweiPalette.WarmGraphite,
        )
        Spacer(Modifier.height(2.dp))
        Box(contentAlignment = Alignment.Center) {
            // Invisible target value reserves fixed horizontal width so counting up never shifts siblings
            Text(
                text = "$targetValue",
                style = valueStyle,
                modifier = Modifier
                    .alpha(0f)
                    .clearAndSetSemantics {},
            )
            Text(
                text = "$value",
                style = valueStyle,
                color = valueColor,
            )
        }
    }
}

@Composable
private fun RiskCapsule(
    label: String,
    level: RiskLevel,
    modifier: Modifier = Modifier,
) {
    val elevated = level == RiskLevel.HIGH || level == RiskLevel.MODERATE
    val bg = if (elevated) ZhiweiPalette.TerracottaContainer else ZhiweiPalette.LinenLow.copy(alpha = 0.7f)
    val border = if (elevated) ZhiweiPalette.TerracottaRisk.copy(alpha = 0.45f) else ZhiweiPalette.InkOutline
    val levelColor = when (level) {
        RiskLevel.HIGH -> ZhiweiPalette.OnTerracottaContainer
        RiskLevel.MODERATE -> ZhiweiPalette.TerracottaRisk
        RiskLevel.LOW, RiskLevel.VERY_LOW -> ZhiweiPalette.SagePrimary
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = ZhiweiPalette.WarmGraphite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (elevated) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(levelColor),
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = level.label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = levelColor,
                maxLines = 1,
            )
        }
    }
}
