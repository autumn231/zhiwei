package app.zhiwei.chatreview.ui.components

import android.animation.ValueAnimator
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zhiwei.chatreview.core.model.ToneCategory
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette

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
        Canvas(modifier = Modifier.size(size * 0.62f)) {
            val w = this.size.width
            val h = this.size.height
            val path = Path().apply {
                moveTo(w * 0.16f, h * 0.84f)
                cubicTo(w * 0.16f, h * 0.36f, w * 0.40f, h * 0.16f, w * 0.84f, h * 0.16f)
                cubicTo(w * 0.84f, h * 0.62f, w * 0.62f, h * 0.84f, w * 0.16f, h * 0.84f)
                close()
            }
            drawPath(
                path = path,
                color = ZhiweiPalette.OnSagePrimary,
                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawLine(
                color = ZhiweiPalette.OnSagePrimary,
                start = Offset(w * 0.16f, h * 0.84f),
                end = Offset(w * 0.58f, h * 0.42f),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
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
