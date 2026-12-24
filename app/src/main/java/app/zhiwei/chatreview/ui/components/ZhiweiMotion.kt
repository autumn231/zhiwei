package app.zhiwei.chatreview.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.zhiwei.chatreview.core.share.ResultShareGifRenderer
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette

/**
 * Unified, restrained motion constants for Zhiwei:
 * - Result entrance shares exact duration and cubic-out curve with [ResultShareGifRenderer].
 * - Page transitions use calm fade + subtle upward glide, snapping cleanly under Reduce Motion.
 */
object ZhiweiMotion {
    const val RESULT_BLOOM_DURATION_MS: Int = ResultShareGifRenderer.BLOOM_DURATION_MS
    const val RESULT_SETTLE_DURATION_MS: Int = ResultShareGifRenderer.SETTLE_DURATION_MS
    val ResultEaseOutCubic: Easing = Easing { fraction ->
        ResultShareGifRenderer.easeOutProgress(fraction)
    }

    const val PAGE_ENTER_FADE_MS: Int = 220
    const val PAGE_ENTER_SLIDE_MS: Int = 240
    const val PAGE_EXIT_FADE_MS: Int = 140
    val PageEnterSlideOffset: Dp = 12.dp
}

@Stable
data class ResultEntranceState(
    val bloomProgress: Float,
    val settlePulseProgress: Float,
)

/**
 * Drives the synchronized Result screen entrance (score count-up + 3-axis triangle bloom + subtle
 * vertex settle pulse) on the exact same rhythm as the exported result GIF.
 * When [reduceMotion] is true, settles immediately at 100% on the first frame.
 */
@Composable
fun rememberResultEntranceState(
    key: Any,
    reduceMotion: Boolean = rememberReduceMotion(),
): ResultEntranceState {
    val bloom = remember(key, reduceMotion) { Animatable(if (reduceMotion) 1f else 0f) }
    val pulse = remember(key, reduceMotion) { Animatable(0f) }

    LaunchedEffect(key, reduceMotion) {
        if (reduceMotion) {
            bloom.snapTo(1f)
            pulse.snapTo(0f)
        } else {
            bloom.snapTo(0f)
            pulse.snapTo(0f)
            bloom.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = ZhiweiMotion.RESULT_BLOOM_DURATION_MS,
                    easing = ZhiweiMotion.ResultEaseOutCubic,
                ),
            )
            pulse.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = ZhiweiMotion.RESULT_SETTLE_DURATION_MS,
                    easing = LinearEasing,
                ),
            )
            pulse.snapTo(0f)
        }
    }

    return ResultEntranceState(
        bloomProgress = bloom.value.coerceIn(0f, 1f),
        settlePulseProgress = pulse.value.coerceIn(0f, 1f),
    )
}

/**
 * Builds the restrained page transition spec used across all top-level destinations:
 * fade-in + subtle pixel-aligned upward glide, with shorter fade-out.
 * Under Reduce Motion, transitions snap immediately with zero vertical displacement.
 */
fun zhiweiPageTransitionSpec(
    reduceMotion: Boolean,
    slideOffsetPx: Int,
): ContentTransform {
    if (reduceMotion) {
        return ContentTransform(
            targetContentEnter = EnterTransition.None,
            initialContentExit = ExitTransition.None,
            sizeTransform = SizeTransform(clip = false),
        )
    }
    val enter = fadeIn(
        animationSpec = tween(
            durationMillis = ZhiweiMotion.PAGE_ENTER_FADE_MS,
            easing = FastOutSlowInEasing,
        ),
    ) + slideInVertically(
        animationSpec = tween(
            durationMillis = ZhiweiMotion.PAGE_ENTER_SLIDE_MS,
            easing = FastOutSlowInEasing,
        ),
        initialOffsetY = { slideOffsetPx },
    )
    val exit = fadeOut(
        animationSpec = tween(
            durationMillis = ZhiweiMotion.PAGE_EXIT_FADE_MS,
            easing = FastOutLinearInEasing,
        ),
    )
    return ContentTransform(
        targetContentEnter = enter,
        initialContentExit = exit,
        sizeTransform = SizeTransform(clip = false),
    )
}

@Composable
fun <T> ZhiweiPageTransitionContainer(
    targetState: T,
    modifier: Modifier = Modifier,
    contentKey: (targetState: T) -> Any? = { it },
    label: String = "zhiweiPageTransition",
    content: @Composable (targetState: T) -> Unit,
) {
    val reduceMotion = rememberReduceMotion()
    if (reduceMotion) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(ZhiweiPalette.PaperSurface),
        ) {
            key(contentKey(targetState)) {
                content(targetState)
            }
        }
        return
    }
    val slideOffsetPx = with(LocalDensity.current) {
        ZhiweiMotion.PageEnterSlideOffset.roundToPx()
    }
    AnimatedContent(
        targetState = targetState,
        modifier = modifier
            .fillMaxSize()
            .background(ZhiweiPalette.PaperSurface),
        transitionSpec = {
            zhiweiPageTransitionSpec(
                reduceMotion = reduceMotion,
                slideOffsetPx = slideOffsetPx,
            )
        },
        contentKey = contentKey,
        label = label,
    ) { state ->
        content(state)
    }
}
