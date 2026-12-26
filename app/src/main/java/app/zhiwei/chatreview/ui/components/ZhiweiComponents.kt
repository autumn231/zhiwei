package app.zhiwei.chatreview.ui.components

import android.animation.ValueAnimator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zhiwei.chatreview.core.model.ToneCategory
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette
import app.zhiwei.chatreview.ui.theme.ZhiweiSerifFont
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Optional override for system reduced-motion detection (primarily for deterministic UI tests
 * and previews). When `null` (default in production), reads `ValueAnimator.areAnimatorsEnabled()`.
 */
val LocalReduceMotion = compositionLocalOf<Boolean?> { null }

@Composable
fun rememberReduceMotion(): Boolean {
    val override = LocalReduceMotion.current
    if (override != null) return override
    return remember {
        runCatching { !ValueAnimator.areAnimatorsEnabled() }.getOrDefault(false)
    }
}

@Composable
fun ZhiweiBrandBadge(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(ZhiweiPalette.SagePrimary),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "微",
            fontFamily = ZhiweiSerifFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = (size.value * 0.54f).sp,
            color = ZhiweiPalette.OnSagePrimary,
        )
    }
}

enum class ZhiweiBottomTab(val label: String) {
    INTERPRET("解读"),
    CONTACTS("关系"),
    MINE("我的"),
}

@Composable
fun ZhiweiBottomNavBar(
    selectedTab: ZhiweiBottomTab,
    onSelectTab: (ZhiweiBottomTab) -> Unit,
    modifier: Modifier = Modifier,
    indicatorPosition: Float? = null,
) {
    val reduceMotion = rememberReduceMotion()
    val tabs = ZhiweiBottomTab.entries
    val animatedFallbackPos by animateFloatAsState(
        targetValue = selectedTab.ordinal.toFloat(),
        animationSpec = if (reduceMotion) snap() else ZhiweiMotion.tabIndicatorSpring(),
        label = "bottomNavIndicatorPos",
    )
    val effectivePos = (indicatorPosition ?: animatedFallbackPos)
        .coerceIn(0f, tabs.lastIndex.toFloat())

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = ZhiweiPalette.IvoryCard,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = ZhiweiPalette.InkOutline, thickness = 1.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .drawBehind {
                        val tabCount = tabs.size
                        if (tabCount <= 0) return@drawBehind
                        val slotWidth = size.width / tabCount
                        val centerX = slotWidth * (effectivePos + 0.5f)
                        val frac = abs(effectivePos - effectivePos.roundToInt())
                        val stretch = if (reduceMotion) 0f else sin(frac * PI).toFloat() * 0.22f
                        val basePillW = (slotWidth * 0.54f).coerceIn(48.dp.toPx(), 68.dp.toPx())
                        val pillW = basePillW * (1f + stretch)
                        val pillH = 30.dp.toPx()
                        val pillTop = 4.dp.toPx()
                        drawRoundRect(
                            color = ZhiweiPalette.CeladonContainer.copy(alpha = 0.78f),
                            topLeft = Offset(centerX - pillW / 2f, pillTop),
                            size = Size(pillW, pillH),
                            cornerRadius = CornerRadius(pillH / 2f),
                        )
                    },
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEachIndexed { index, tab ->
                    val isSelected = tab == selectedTab
                    val continuousSelection = (1f - abs(effectivePos - index)).coerceIn(0f, 1f)
                    val interactionSource = remember { MutableInteractionSource() }
                    val isPressed by interactionSource.collectIsPressedAsState()

                    val pressScale by animateFloatAsState(
                        targetValue = if (isPressed && !reduceMotion) 0.92f else 1f,
                        animationSpec = if (reduceMotion) snap() else ZhiweiMotion.tabIconSpring(),
                        label = "tabPressScale_${tab.name}",
                    )
                    val selectedScale by animateFloatAsState(
                        targetValue = if (isSelected && !reduceMotion) 1.07f else 1f,
                        animationSpec = if (reduceMotion) snap() else ZhiweiMotion.tabIconSpring(),
                        label = "tabSelectedScale_${tab.name}",
                    )
                    val iconLiftDp by animateFloatAsState(
                        targetValue = if (isSelected && !reduceMotion) -1.2f else 0f,
                        animationSpec = if (reduceMotion) snap() else ZhiweiMotion.tabIconSpring(),
                        label = "tabIconLift_${tab.name}",
                    )

                    val tint = lerp(ZhiweiPalette.StoneMuted, ZhiweiPalette.SagePrimary, continuousSelection)

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .semantics {
                                selected = isSelected
                                role = Role.Tab
                            }
                            .clickable(
                                interactionSource = interactionSource,
                                indication = null,
                                onClick = { onSelectTab(tab) },
                            )
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .height(26.dp)
                                .graphicsLayer {
                                    val combinedScale = pressScale * selectedScale
                                    scaleX = combinedScale
                                    scaleY = combinedScale
                                    translationY = iconLiftDp.dp.toPx()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            BottomTabIcon(
                                tab = tab,
                                tint = tint,
                                selectionProgress = continuousSelection,
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (continuousSelection >= 0.5f) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = tint,
                            maxLines = 1,
                            modifier = Modifier.graphicsLayer {
                                alpha = 0.80f + 0.20f * continuousSelection
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomTabIcon(
    tab: ZhiweiBottomTab,
    tint: Color,
    selectionProgress: Float,
) {
    val clamped = selectionProgress.coerceIn(0f, 1f)
    val strokeW = 1.6f + 0.45f * clamped
    val fillTint = tint.copy(alpha = 0.14f * clamped)
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = strokeW.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (tab) {
            ZhiweiBottomTab.INTERPRET -> {
                val bubble = Path().apply {
                    moveTo(w * 0.16f, h * 0.18f)
                    lineTo(w * 0.84f, h * 0.18f)
                    lineTo(w * 0.84f, h * 0.68f)
                    lineTo(w * 0.44f, h * 0.68f)
                    lineTo(w * 0.24f, h * 0.85f)
                    lineTo(w * 0.24f, h * 0.68f)
                    lineTo(w * 0.16f, h * 0.68f)
                    close()
                }
                if (clamped > 0.02f) {
                    drawPath(bubble, color = fillTint, style = Fill)
                }
                drawPath(bubble, color = tint, style = stroke)
            }
            ZhiweiBottomTab.CONTACTS -> {
                if (clamped > 0.02f) {
                    drawCircle(color = fillTint, radius = w * 0.14f, center = Offset(w * 0.36f, h * 0.34f))
                    drawCircle(color = fillTint, radius = w * 0.12f, center = Offset(w * 0.68f, h * 0.38f))
                }
                drawCircle(color = tint, radius = w * 0.14f, center = Offset(w * 0.36f, h * 0.34f), style = stroke)
                val arc1 = Path().apply {
                    moveTo(w * 0.12f, h * 0.80f)
                    cubicTo(w * 0.14f, h * 0.58f, w * 0.58f, h * 0.58f, w * 0.60f, h * 0.80f)
                }
                drawPath(arc1, color = tint, style = stroke)
                drawCircle(color = tint, radius = w * 0.12f, center = Offset(w * 0.68f, h * 0.38f), style = stroke)
                val arc2 = Path().apply {
                    moveTo(w * 0.62f, h * 0.60f)
                    cubicTo(w * 0.74f, h * 0.60f, w * 0.86f, h * 0.66f, w * 0.88f, h * 0.80f)
                }
                drawPath(arc2, color = tint, style = stroke)
            }
            ZhiweiBottomTab.MINE -> {
                if (clamped > 0.02f) {
                    drawCircle(color = fillTint, radius = w * 0.16f, center = Offset(w * 0.50f, h * 0.32f))
                }
                drawCircle(color = tint, radius = w * 0.16f, center = Offset(w * 0.50f, h * 0.32f), style = stroke)
                val body = Path().apply {
                    moveTo(w * 0.18f, h * 0.82f)
                    cubicTo(w * 0.20f, h * 0.58f, w * 0.80f, h * 0.58f, w * 0.82f, h * 0.82f)
                }
                drawPath(body, color = tint, style = stroke)
            }
        }
    }
}

@Composable
fun TemperatureScaleBar(
    positionFraction: Float,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val stops = listOf("偏凉", "平淡", "客套", "温和", "融洽")
    val clamped = positionFraction.coerceIn(0.04f, 0.96f)
    val activeStopIndex = (clamped * (stops.size - 1)).roundToInt().coerceIn(0, stops.lastIndex)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = "聊天温度刻度：${stops[activeStopIndex]}" },
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp),
        ) {
            val trackH = 7.dp.toPx()
            val trackY = (size.height - trackH) / 2f
            val padX = 9.dp.toPx()
            val trackW = (size.width - padX * 2).coerceAtLeast(1f)
            val gradient = Brush.horizontalGradient(
                colors = listOf(
                    Color(0xFF8E847C),
                    Color(0xFFA0ABB0),
                    Color(0xFFC9844E),
                    Color(0xFF6B9486),
                    ZhiweiPalette.SagePrimary,
                ),
                startX = padX,
                endX = padX + trackW,
            )
            drawRoundRect(
                brush = gradient,
                topLeft = Offset(padX, trackY),
                size = Size(trackW, trackH),
                cornerRadius = CornerRadius(trackH / 2f),
            )
            val thumbX = padX + trackW * clamped
            val thumbY = size.height / 2f
            drawCircle(
                color = ZhiweiPalette.IvoryCard,
                radius = 8.dp.toPx(),
                center = Offset(thumbX, thumbY),
            )
            drawCircle(
                color = accentColor,
                radius = 8.dp.toPx(),
                center = Offset(thumbX, thumbY),
                style = Stroke(width = 3.dp.toPx()),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            stops.forEachIndexed { idx, label ->
                val isActive = idx == activeStopIndex
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (isActive) accentColor else ZhiweiPalette.StoneMuted,
                )
            }
        }
    }
}

@Composable
fun ConsumerMetricProgressBar(
    label: String,
    levelText: String,
    valueText: String,
    progress: Float,
    barColor: Color,
    valueColor: Color = ZhiweiPalette.WarmGraphite,
    modifier: Modifier = Modifier,
) {
    val clamped = progress.coerceIn(0f, 1f)
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = ZhiweiPalette.CharcoalInk,
            )
            Text(
                text = "$levelText · $valueText",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = valueColor,
            )
        }
        Spacer(Modifier.height(6.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp),
        ) {
            val r = CornerRadius(size.height / 2f)
            drawRoundRect(
                color = ZhiweiPalette.LinenLow,
                topLeft = Offset.Zero,
                size = size,
                cornerRadius = r,
            )
            val fillW = (size.width * clamped).coerceAtLeast(if (clamped > 0f) size.height else 0f)
            if (fillW > 0f) {
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset.Zero,
                    size = Size(fillW, size.height),
                    cornerRadius = r,
                )
            }
        }
    }
}

@Composable
fun PaperCard(
    modifier: Modifier = Modifier,
    containerColor: Color = ZhiweiPalette.IvoryCard,
    borderColor: Color = ZhiweiPalette.InkOutline,
    cornerRadius: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
        ) {
            Column(content = content)
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
        ) {
            Column(content = content)
        }
    }
}

@Composable
fun ZhiweiTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    windowInsets: WindowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(ZhiweiPalette.PaperSurface)
            .windowInsetsPadding(
                windowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = ZhiweiPalette.CharcoalInk,
                )
            }
        } else {
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = ZhiweiPalette.CharcoalInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

@Composable
fun StepProgressIndicator(
    currentStep: Int,
    modifier: Modifier = Modifier,
) {
    val steps = listOf("导入", "气泡核对", "好感度结果")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        steps.forEachIndexed { idx, label ->
            val stepNum = idx + 1
            val isCompleted = stepNum < currentStep
            val isActive = stepNum == currentStep
            val circleBg = when {
                isActive -> ZhiweiPalette.SagePrimary
                isCompleted -> ZhiweiPalette.CeladonContainer
                else -> ZhiweiPalette.OatContainer
            }
            val circleFg = when {
                isActive -> ZhiweiPalette.OnSagePrimary
                isCompleted -> ZhiweiPalette.SagePrimary
                else -> ZhiweiPalette.StoneMuted
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(circleBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (isCompleted) "✓" else "$stepNum",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = circleFg,
                    )
                }
                Spacer(Modifier.width(5.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = if (isActive) ZhiweiPalette.CharcoalInk else ZhiweiPalette.StoneMuted,
                )
            }
            if (idx < steps.lastIndex) {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .width(22.dp)
                        .height(1.dp)
                        .background(ZhiweiPalette.InkStrongOutline),
                )
            }
        }
    }
}

@Composable
fun InitialAvatar(
    name: String,
    colorIndex: Int,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp,
) {
    val idx = colorIndex.mod(ZhiweiPalette.AvatarBackgrounds.size)
    val initial = name.trim().firstOrNull()?.toString() ?: "微"
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(ZhiweiPalette.AvatarBackgrounds[idx]),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = (size.value * 0.42f).sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = ZhiweiPalette.AvatarForegrounds[idx],
        )
    }
}

@Composable
fun TonePill(
    text: String,
    tone: ToneCategory,
    modifier: Modifier = Modifier,
    leadingDot: Boolean = true,
) {
    val (bg, fg) = when (tone) {
        ToneCategory.POSITIVE -> ZhiweiPalette.CeladonContainer to ZhiweiPalette.OnCeladonContainer
        ToneCategory.NEUTRAL -> ZhiweiPalette.SlateContainer to ZhiweiPalette.OnSlateContainer
        ToneCategory.RISK -> ZhiweiPalette.TerracottaContainer to ZhiweiPalette.OnTerracottaContainer
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingDot) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(fg),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = fg,
        )
    }
}

@Composable
fun SoftTagChip(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    backgroundColor: Color = if (selected) ZhiweiPalette.CeladonContainer else ZhiweiPalette.LinenLow,
    contentColor: Color = if (selected) ZhiweiPalette.OnCeladonContainer else ZhiweiPalette.WarmGraphite,
    borderColor: Color = if (selected) ZhiweiPalette.SagePrimary.copy(alpha = 0.55f) else ZhiweiPalette.InkOutline,
    onClick: (() -> Unit)? = null,
) {
    val base = modifier
        .clip(RoundedCornerShape(999.dp))
        .background(backgroundColor)
        .border(1.dp, borderColor, RoundedCornerShape(999.dp))
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .padding(horizontal = 10.dp, vertical = 5.dp)

    Box(modifier = base, contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun OfflineTrustBanner(
    modifier: Modifier = Modifier,
    text: String = "本机离线测算 · 聊天内容永不上云",
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(999.dp))
            .background(ZhiweiPalette.CeladonContainer.copy(alpha = 0.72f))
            .border(1.dp, ZhiweiPalette.SagePrimary.copy(alpha = 0.22f), RoundedCornerShape(999.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .semantics { contentDescription = text },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Canvas(modifier = Modifier.size(14.dp)) {
            val w = size.width
            val h = size.height
            val shield = Path().apply {
                moveTo(w * 0.5f, h * 0.06f)
                lineTo(w * 0.88f, h * 0.24f)
                lineTo(w * 0.88f, h * 0.54f)
                cubicTo(w * 0.88f, h * 0.78f, w * 0.68f, h * 0.90f, w * 0.5f, h * 0.96f)
                cubicTo(w * 0.32f, h * 0.90f, w * 0.12f, h * 0.78f, w * 0.12f, h * 0.54f)
                lineTo(w * 0.12f, h * 0.24f)
                close()
            }
            drawPath(shield, color = ZhiweiPalette.SagePrimary, style = Stroke(width = 1.5.dp.toPx()))
            drawLine(
                color = ZhiweiPalette.SagePrimary,
                start = Offset(w * 0.33f, h * 0.52f),
                end = Offset(w * 0.46f, h * 0.65f),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = ZhiweiPalette.SagePrimary,
                start = Offset(w * 0.46f, h * 0.65f),
                end = Offset(w * 0.70f, h * 0.38f),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        Spacer(Modifier.width(7.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = ZhiweiPalette.OnCeladonContainer,
        )
    }
}
