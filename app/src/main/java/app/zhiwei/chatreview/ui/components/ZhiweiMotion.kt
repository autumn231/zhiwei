package app.zhiwei.chatreview.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.zhiwei.chatreview.core.share.ResultShareGifRenderer
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Unified, restrained motion constants for Zhiwei:
 * - Result entrance shares exact duration and cubic-out curve with [ResultShareGifRenderer].
 * - Top-level bottom tab switches use direction-aware horizontal sliding with spring physics
 *   and Material 3 Emphasized easing (~340ms), unified across tap and horizontal swipe.
 * - Drill-down page transitions use calm fade + subtle upward glide, snapping cleanly under Reduce Motion.
 */
object ZhiweiMotion {
    const val RESULT_BLOOM_DURATION_MS: Int = ResultShareGifRenderer.BLOOM_DURATION_MS
    const val RESULT_SETTLE_DURATION_MS: Int = ResultShareGifRenderer.SETTLE_DURATION_MS
    val ResultEaseOutCubic: Easing = Easing { fraction ->
        ResultShareGifRenderer.easeOutProgress(fraction)
    }

    // Material 3 Emphasized curves for fluid, weighted consumer motion
    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0.0f, 0.8f, 0.15f)

    // Top-level bottom tab horizontal transition (~340ms)
    const val TAB_ENTER_SLIDE_MS: Int = 340
    const val TAB_ENTER_FADE_MS: Int = 260
    const val TAB_EXIT_SLIDE_MS: Int = 280
    const val TAB_EXIT_FADE_MS: Int = 180
    const val TAB_ENTER_SLIDE_FRACTION: Float = 0.28f
    const val TAB_EXIT_SLIDE_FRACTION: Float = 0.22f

    // Physical spring specs for pager snap, bottom indicator, and tactile icon micro-motion
    const val TAB_PAGER_SPRING_DAMPING: Float = 0.90f
    const val TAB_PAGER_SPRING_STIFFNESS: Float = 340f
    const val TAB_INDICATOR_SPRING_DAMPING: Float = 0.84f
    const val TAB_INDICATOR_SPRING_STIFFNESS: Float = 420f
    const val TAB_ICON_SPRING_DAMPING: Float = 0.68f
    const val TAB_ICON_SPRING_STIFFNESS: Float = 460f

    fun tabPagerScrollSpec(): AnimationSpec<Float> = spring(
        dampingRatio = TAB_PAGER_SPRING_DAMPING,
        stiffness = TAB_PAGER_SPRING_STIFFNESS,
    )

    fun tabIndicatorSpring(): SpringSpec<Float> = spring(
        dampingRatio = TAB_INDICATOR_SPRING_DAMPING,
        stiffness = TAB_INDICATOR_SPRING_STIFFNESS,
    )

    fun tabIconSpring(): SpringSpec<Float> = spring(
        dampingRatio = TAB_ICON_SPRING_DAMPING,
        stiffness = TAB_ICON_SPRING_STIFFNESS,
    )

    // Crisp, zero-bounce tactile press spring (0.96 buttons, 0.985 cards)
    fun tactilePressSpring(): SpringSpec<Float> = spring(
        dampingRatio = 0.88f,
        stiffness = 780f,
    )

    // Direction-aware drill-down transitions (forward right->left, back left->right)
    const val DEPTH_ENTER_SLIDE_MS: Int = 320
    const val DEPTH_ENTER_FADE_MS: Int = 240
    const val DEPTH_EXIT_SLIDE_MS: Int = 240
    const val DEPTH_EXIT_FADE_MS: Int = 160
    const val DEPTH_ENTER_FRACTION: Float = 0.18f
    const val DEPTH_EXIT_FRACTION: Float = 0.10f

    // Expand / collapse containers (exit always shorter than enter)
    const val EXPAND_ENTER_MS: Int = 300
    const val EXPAND_EXIT_MS: Int = 180

    // Choreography stagger reveal (composite-only, short non-uniform overlap)
    const val STAGGER_REVEAL_MS: Int = 320

    // Default upward drill-down page transitions
    const val PAGE_ENTER_FADE_MS: Int = 220
    const val PAGE_ENTER_SLIDE_MS: Int = 260
    const val PAGE_EXIT_FADE_MS: Int = 150
    val PageEnterSlideOffset: Dp = 12.dp
}

/**
 * Tactile press scale running purely in the graphics layer via [Modifier.Node]
 * (zero subcomposition, zero recomposition during animation).
 * Disabled controls never scale. Under Reduce Motion, snaps without spring travel.
 */
fun Modifier.zhiweiPressScale(
    interactionSource: InteractionSource,
    enabled: Boolean = true,
    targetScale: Float = 0.96f,
): Modifier = this then ZhiweiPressScaleElement(
    interactionSource = interactionSource,
    enabled = enabled,
    targetScale = targetScale,
)

private data class ZhiweiPressScaleElement(
    val interactionSource: InteractionSource,
    val enabled: Boolean,
    val targetScale: Float,
) : ModifierNodeElement<ZhiweiPressScaleNode>() {
    override fun create() = ZhiweiPressScaleNode(interactionSource, enabled, targetScale)

    override fun update(node: ZhiweiPressScaleNode) {
        node.updateParams(interactionSource, enabled, targetScale)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "zhiweiPressScale"
        properties["enabled"] = enabled
        properties["targetScale"] = targetScale
    }
}

private class ZhiweiPressScaleNode(
    var interactionSource: InteractionSource,
    var enabled: Boolean,
    var targetScale: Float,
) : Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {

    private val scaleAnim = Animatable(1f)
    private var collectJob: Job? = null
    private var isPressed = false

    override fun onAttach() {
        startCollecting()
    }

    override fun onDetach() {
        collectJob?.cancel()
        collectJob = null
        isPressed = false
    }

    fun updateParams(
        newSource: InteractionSource,
        newEnabled: Boolean,
        newTargetScale: Float,
    ) {
        val sourceChanged = interactionSource !== newSource
        interactionSource = newSource
        enabled = newEnabled
        targetScale = newTargetScale
        if (sourceChanged && isAttached) {
            startCollecting()
        } else if (isAttached) {
            animateToCurrentState()
        }
    }

    private fun startCollecting() {
        collectJob?.cancel()
        isPressed = false
        collectJob = coroutineScope.launch {
            val activePresses = mutableListOf<PressInteraction.Press>()
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> activePresses.add(interaction)
                    is PressInteraction.Release -> activePresses.remove(interaction.press)
                    is PressInteraction.Cancel -> activePresses.remove(interaction.press)
                }
                val nowPressed = activePresses.isNotEmpty()
                if (nowPressed != isPressed) {
                    isPressed = nowPressed
                    animateToCurrentState()
                }
            }
        }
    }

    private fun animateToCurrentState() {
        val reduceMotion = resolveReduceMotion()
        val desired = if (enabled && isPressed && !reduceMotion) targetScale else 1f
        coroutineScope.launch {
            if (reduceMotion) {
                scaleAnim.snapTo(desired)
            } else {
                scaleAnim.animateTo(desired, ZhiweiMotion.tactilePressSpring())
            }
        }
    }

    private fun resolveReduceMotion(): Boolean {
        val override = currentValueOf(LocalReduceMotion)
        if (override != null) return override
        return runCatching { !android.animation.ValueAnimator.areAnimatorsEnabled() }.getOrDefault(false)
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val s = scaleAnim.value
                scaleX = s
                scaleY = s
            }
        }
    }
}

/**
 * Composite-only staggered entrance for secondary cards (Support / Decoration roles)
 * implemented via [Modifier.Node] (zero subcomposition, zero recomposition during reveal).
 * Uses only layer alpha + subtle `translationY` so layout bounds never jitter.
 * Under Reduce Motion, snaps immediately to final settled state at Frame 0.
 */
fun Modifier.zhiweiStaggerReveal(
    key: Any = Unit,
    delayMs: Int = 0,
    offsetDp: Dp = 8.dp,
): Modifier = this then ZhiweiStaggerRevealElement(
    key = key,
    delayMs = delayMs,
    offsetDp = offsetDp,
)

private data class ZhiweiStaggerRevealElement(
    val key: Any,
    val delayMs: Int,
    val offsetDp: Dp,
) : ModifierNodeElement<ZhiweiStaggerRevealNode>() {
    override fun create() = ZhiweiStaggerRevealNode(key, delayMs, offsetDp)

    override fun update(node: ZhiweiStaggerRevealNode) {
        node.updateParams(key, delayMs, offsetDp)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "zhiweiStaggerReveal"
        properties["delayMs"] = delayMs
        properties["offsetDp"] = offsetDp
    }
}

private class ZhiweiStaggerRevealNode(
    var revealKey: Any,
    var delayMs: Int,
    var offsetDp: Dp,
) : Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {

    private val progress = Animatable(1f)
    private var revealJob: Job? = null

    override fun onAttach() {
        launchReveal()
    }

    override fun onDetach() {
        revealJob?.cancel()
        revealJob = null
    }

    fun updateParams(newKey: Any, newDelayMs: Int, newOffsetDp: Dp) {
        val keyChanged = revealKey != newKey
        revealKey = newKey
        delayMs = newDelayMs
        offsetDp = newOffsetDp
        if (keyChanged && isAttached) {
            launchReveal()
        }
    }

    private fun launchReveal() {
        revealJob?.cancel()
        val reduceMotion = resolveReduceMotion()
        if (reduceMotion) {
            revealJob = coroutineScope.launch { progress.snapTo(1f) }
            return
        }
        revealJob = coroutineScope.launch {
            progress.snapTo(0f)
            if (delayMs > 0) delay(delayMs.toLong())
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = ZhiweiMotion.STAGGER_REVEAL_MS,
                    easing = ZhiweiMotion.EmphasizedDecelerate,
                ),
            )
        }
    }

    private fun resolveReduceMotion(): Boolean {
        val override = currentValueOf(LocalReduceMotion)
        if (override != null) return override
        return runCatching { !android.animation.ValueAnimator.areAnimatorsEnabled() }.getOrDefault(false)
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        val offsetPx = offsetDp.toPx()
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val p = progress.value.coerceIn(0f, 1f)
                alpha = p
                translationY = (1f - p) * offsetPx
            }
        }
    }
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
 * Builds the direction-aware horizontal shared-axis transition for sibling bottom tabs:
 * - [direction] > 0 (moving right, e.g. 解读 -> 关系 -> 我的): enters from right, exits to left.
 * - [direction] < 0 (moving left, e.g. 我的 -> 关系 -> 解读): enters from left, exits to right.
 * Under Reduce Motion, transitions snap immediately with zero horizontal displacement.
 */
fun zhiweiTabTransitionSpec(
    direction: Int,
    reduceMotion: Boolean,
): ContentTransform {
    if (reduceMotion || direction == 0) {
        return ContentTransform(
            targetContentEnter = EnterTransition.None,
            initialContentExit = ExitTransition.None,
            sizeTransform = SizeTransform(clip = false),
        )
    }
    val sign = if (direction > 0) 1 else -1
    val enter = slideInHorizontally(
        animationSpec = tween(
            durationMillis = ZhiweiMotion.TAB_ENTER_SLIDE_MS,
            easing = ZhiweiMotion.EmphasizedDecelerate,
        ),
        initialOffsetX = { fullWidth ->
            sign * (fullWidth * ZhiweiMotion.TAB_ENTER_SLIDE_FRACTION).roundToInt()
        },
    ) + fadeIn(
        animationSpec = tween(
            durationMillis = ZhiweiMotion.TAB_ENTER_FADE_MS,
            easing = ZhiweiMotion.EmphasizedDecelerate,
        ),
    )
    val exit = slideOutHorizontally(
        animationSpec = tween(
            durationMillis = ZhiweiMotion.TAB_EXIT_SLIDE_MS,
            easing = ZhiweiMotion.EmphasizedAccelerate,
        ),
        targetOffsetX = { fullWidth ->
            -sign * (fullWidth * ZhiweiMotion.TAB_EXIT_SLIDE_FRACTION).roundToInt()
        },
    ) + fadeOut(
        animationSpec = tween(
            durationMillis = ZhiweiMotion.TAB_EXIT_FADE_MS,
            easing = FastOutLinearInEasing,
        ),
    )
    return ContentTransform(
        targetContentEnter = enter,
        initialContentExit = exit,
        sizeTransform = SizeTransform(clip = false),
    )
}

/**
 * Builds direction-aware forward/back drill-down transitions:
 * - Forward ([isForward] == true): new page enters subtly from right (+18%), old exits left (-10%).
 * - Back ([isForward] == false): previous page returns from left (-12%), leaving page exits right (+18%).
 */
fun zhiweiDepthTransitionSpec(
    isForward: Boolean,
    reduceMotion: Boolean,
): ContentTransform {
    if (reduceMotion) {
        return ContentTransform(
            targetContentEnter = EnterTransition.None,
            initialContentExit = ExitTransition.None,
            sizeTransform = SizeTransform(clip = false),
        )
    }
    val enterFrac = if (isForward) ZhiweiMotion.DEPTH_ENTER_FRACTION else -0.12f
    val exitFrac = if (isForward) -ZhiweiMotion.DEPTH_EXIT_FRACTION else ZhiweiMotion.DEPTH_ENTER_FRACTION
    val enter = slideInHorizontally(
        animationSpec = tween(
            durationMillis = ZhiweiMotion.DEPTH_ENTER_SLIDE_MS,
            easing = ZhiweiMotion.EmphasizedDecelerate,
        ),
        initialOffsetX = { fullWidth -> (fullWidth * enterFrac).roundToInt() },
    ) + fadeIn(
        animationSpec = tween(
            durationMillis = ZhiweiMotion.DEPTH_ENTER_FADE_MS,
            easing = ZhiweiMotion.EmphasizedDecelerate,
        ),
    )
    val exit = slideOutHorizontally(
        animationSpec = tween(
            durationMillis = ZhiweiMotion.DEPTH_EXIT_SLIDE_MS,
            easing = ZhiweiMotion.EmphasizedAccelerate,
        ),
        targetOffsetX = { fullWidth -> (fullWidth * exitFrac).roundToInt() },
    ) + fadeOut(
        animationSpec = tween(
            durationMillis = ZhiweiMotion.DEPTH_EXIT_FADE_MS,
            easing = ZhiweiMotion.EmphasizedAccelerate,
        ),
    )
    return ContentTransform(
        targetContentEnter = enter,
        initialContentExit = exit,
        sizeTransform = SizeTransform(clip = false),
    )
}

/**
 * Builds the restrained page transition spec used for drill-down destinations:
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
            easing = ZhiweiMotion.EmphasizedDecelerate,
        ),
    ) + slideInVertically(
        animationSpec = tween(
            durationMillis = ZhiweiMotion.PAGE_ENTER_SLIDE_MS,
            easing = ZhiweiMotion.EmphasizedDecelerate,
        ),
        initialOffsetY = { slideOffsetPx },
    )
    val exit = fadeOut(
        animationSpec = tween(
            durationMillis = ZhiweiMotion.PAGE_EXIT_FADE_MS,
            easing = ZhiweiMotion.EmphasizedAccelerate,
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
    tabIndexOf: ((T) -> Int?)? = null,
    navigationDepthOf: ((T) -> Int)? = null,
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
            val fromIdx = tabIndexOf?.invoke(initialState)
            val toIdx = tabIndexOf?.invoke(targetState)
            val fromDepth = navigationDepthOf?.invoke(initialState)
            val toDepth = navigationDepthOf?.invoke(targetState)
            if (fromIdx != null && toIdx != null && fromIdx != toIdx) {
                zhiweiTabTransitionSpec(
                    direction = if (toIdx > fromIdx) 1 else -1,
                    reduceMotion = reduceMotion,
                )
            } else if (fromDepth != null && toDepth != null && fromDepth != toDepth) {
                zhiweiDepthTransitionSpec(
                    isForward = toDepth > fromDepth,
                    reduceMotion = reduceMotion,
                )
            } else {
                zhiweiPageTransitionSpec(
                    reduceMotion = reduceMotion,
                    slideOffsetPx = slideOffsetPx,
                )
            }
        },
        contentKey = contentKey,
        label = label,
    ) { state ->
        content(state)
    }
}

/**
 * Persistent top-level 3-tab host combining a single stationary [ZhiweiBottomNavBar] with a
 * direction-aware [HorizontalPager].
 *
 * - Swiping left/right drags pages 1:1 with finger and drives the bottom indicator continuously.
 * - Tapping a bottom tab animates the pager with the exact same spring physics as a swipe fling.
 * - Under Reduce Motion, tab switches snap immediately and page scale/alpha effects are disabled.
 */
@Composable
fun ZhiweiTopLevelTabsHost(
    selectedTab: ZhiweiBottomTab,
    onSelectTab: (ZhiweiBottomTab) -> Unit,
    modifier: Modifier = Modifier,
    pageContent: @Composable (ZhiweiBottomTab) -> Unit,
) {
    val reduceMotion = rememberReduceMotion()
    val tabs = ZhiweiBottomTab.entries
    val targetIndex = selectedTab.ordinal
    val pagerState = rememberPagerState(
        initialPage = targetIndex,
        pageCount = { tabs.size },
    )
    var programmaticTarget by remember { mutableStateOf<Int?>(null) }
    val latestSelectedTab by rememberUpdatedState(selectedTab)
    val latestOnSelectTab by rememberUpdatedState(onSelectTab)

    LaunchedEffect(targetIndex, reduceMotion) {
        if (pagerState.currentPage != targetIndex || pagerState.currentPageOffsetFraction != 0f) {
            programmaticTarget = targetIndex
            try {
                if (reduceMotion) {
                    pagerState.scrollToPage(targetIndex)
                } else {
                    pagerState.animateScrollToPage(
                        page = targetIndex,
                        animationSpec = ZhiweiMotion.tabPagerScrollSpec(),
                    )
                }
            } finally {
                programmaticTarget = null
            }
        }
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage to pagerState.isScrollInProgress }
            .filter { (_, inProgress) -> !inProgress }
            .distinctUntilChanged()
            .collect { (settled, _) ->
                if (programmaticTarget == null && settled != latestSelectedTab.ordinal) {
                    latestOnSelectTab(tabs[settled])
                }
            }
    }

    val indicatorPositionProvider: () -> Float = remember(pagerState, reduceMotion, targetIndex) {
        {
            if (reduceMotion) {
                targetIndex.toFloat()
            } else {
                (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                    .coerceIn(0f, tabs.lastIndex.toFloat())
            }
        }
    }

    val flingBehavior = PagerDefaults.flingBehavior(
        state = pagerState,
        snapPositionalThreshold = 0.35f,
        snapAnimationSpec = if (reduceMotion) {
            spring(stiffness = Spring.StiffnessHigh)
        } else {
            ZhiweiMotion.tabPagerScrollSpec()
        },
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = ZhiweiPalette.PaperSurface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            ZhiweiBottomNavBar(
                selectedTab = selectedTab,
                onSelectTab = onSelectTab,
                indicatorPositionProvider = indicatorPositionProvider,
            )
        },
    ) { innerPadding ->
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            flingBehavior = flingBehavior,
            userScrollEnabled = !reduceMotion,
            key = { page -> tabs[page].name },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) { page ->
            val pageTab = tabs[page]
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (!reduceMotion) {
                            val offset = abs(
                                (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction,
                            ).coerceIn(0f, 1f)
                            alpha = 1f - 0.16f * offset
                            val scale = 1f - 0.022f * offset
                            scaleX = scale
                            scaleY = scale
                        }
                    },
            ) {
                pageContent(pageTab)
            }
        }
    }
}
