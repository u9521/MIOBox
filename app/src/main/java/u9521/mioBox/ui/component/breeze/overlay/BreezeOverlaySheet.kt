package u9521.mioBox.ui.component.breeze.overlay

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.material3.BottomSheet
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Backdrop strength for the sheet, 0 to 1, driven by how much of the sheet is on screen.
 *
 * Reach is measured to the expanded anchor over one sheet height; the window height is needed
 * only to locate the hidden anchor. [OverlayEnterEasing] shapes the raw travel here, at the single
 * exit every consumer reads, so the backdrop and the scrim cannot drift apart.
 *
 * Guarded because `requireOffset()` throws before the first layout; the offset is snapshot-tracked,
 * so drag, `show()` and `hide()` all move this value per frame.
 */
@OptIn(ExperimentalMaterial3Api::class)
private class SheetFraction(
    private val state: SheetState,
    private val windowHeight: Int,
    private val sheetHeight: () -> Int,
) {
    fun value(): Float {
        if (!state.hasExpandedState) return 0f
        val reach = sheetHeight().toFloat()
        if (reach <= 0f) return 0f
        val offset = state.requireOffset()
        if (offset.isNaN()) return 0f
        val hiddenOffset = windowHeight.toFloat()
        if (hiddenOffset <= 0f) return 0f
        // How far the top edge has risen above the hidden anchor, over the whole travel.
        val travel = (1f - (offset - (hiddenOffset - reach)) / reach).coerceIn(0f, 1f)
        return OverlayEnterEasing.transform(travel)
    }
}

/**
 * Resolves [OverlayBackdrop.Unspecified] against the host, then applies M3's sheet scrim strength.
 *
 * Following a host that paints blur keeps this sheet at `0.32` instead of the dialog's `0.6`, and
 * following a host with blur off paints a sharp scrim in [scrimColor]: both are the sheet's own
 * look, not the host's. An explicit `backdrop` wins outright and ignores [scrimColor].
 */
private fun OverlayBackdrop.resolveSheet(
    scrimColor: Color,
    host: OverlayBackdrop,
): OverlayBackdrop = when {
    this !== OverlayBackdrop.Unspecified -> this
    host.samplesHost -> OverlayBackdrop.sheetBlur()
    else -> OverlayBackdrop.scrim(SheetScrimAlpha, color = scrimColor)
}

/** Insets equal to the sheet's drag offset, so a sheet stopped mid-screen consumes no top inset. */
@OptIn(ExperimentalMaterial3Api::class)
private class SheetWindowInsets(private val state: SheetState) : WindowInsets {
    // `requireOffset()` throws before the first layout pass; report 0 until anchors exist.
    private val offset: Int
        get() = if (state.hasExpandedState) state.requireOffset().toInt().coerceAtLeast(0) else 0

    override fun getTop(density: Density): Int = offset

    override fun getLeft(density: Density, layoutDirection: LayoutDirection): Int = 0

    override fun getRight(density: Density, layoutDirection: LayoutDirection): Int = 0

    override fun getBottom(density: Density): Int = 0

    override fun equals(other: Any?): Boolean =
        this === other || (other is SheetWindowInsets && other.state == state)

    override fun hashCode(): Int = state.hashCode()
}

/**
 * Material3 `BottomSheet` hosted as a layer in [BreezeOverlay] instead of a separate dialog window.
 *
 * Shown while composed (`if (open) { ... }`). Plays [SheetState.show] on entry and [SheetState.hide]
 * before calling [onDismissRequest]; programmatic dismissal should call `sheetState.hide()` first.
 * Size height via content (e.g. a scrollable `weight(1f)` child).
 *
 * @param sheetState anchors and position from `rememberBottomSheetState`.
 * @param scrimColor scrim color when blur is disabled; ignored if [backdrop] is explicit.
 * @param properties dismiss-gesture gates; stack back ordering is handled by `OverlayLayer`.
 * @param backdrop layer backdrop; [OverlayBackdrop.Unspecified] inherits the host's backdrop.
 * @param contentWindowInsets insets applied inside the sheet surface to both handle and content.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BreezeOverlaySheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden),
    sheetMaxWidth: Dp = BottomSheetDefaults.SheetMaxWidth,
    sheetGesturesEnabled: Boolean = true,
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    contentColor: Color = contentColorFor(containerColor),
    // Modal sheets sit flat: 0.dp matches ModalBottomSheet, while plain BottomSheet uses 1.dp.
    tonalElevation: Dp = 0.dp,
    scrimColor: Color = BottomSheetDefaults.ScrimColor,
    dragHandle: (@Composable () -> Unit)? = { BottomSheetDefaults.DragHandle() },
    contentWindowInsets: @Composable () -> WindowInsets = {
        BottomSheetDefaults.modalWindowInsets
    },
    properties: ModalBottomSheetProperties = ModalBottomSheetProperties(),
    backdrop: OverlayBackdrop = OverlayBackdrop.Unspecified,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()

    var sheetHeight by remember { mutableIntStateOf(0) }
    // The hidden anchor sits at the window height; the dialog window is always full screen.
    val windowInfo = LocalWindowInfo.current
    val windowHeight = windowInfo.containerSize.height

    // Wait for a non-zero measured height and one frame before `show()` so BottomSheet does not
    // promote the initial partial anchor to expanded while anchors are still converged at 0.
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(sheetState) {
        if (!shown) {
            snapshotFlow { sheetState.hasExpandedState && sheetHeight > 0 }.first { it }
            withFrameNanos { }
            shown = true
        }
        sheetState.show()
    }

    // Hide first, then notify: the caller unmounts on `onDismissRequest`, so the slide-out finishes.
    val dismiss: () -> Unit = {
        scope.launch {
            sheetState.hide()
            onDismissRequest()
        }
    }

    val backControllerRef = remember { SheetBackControllerRef() }
    val handleBack: () -> Unit = {
        if (sheetState.currentValue == SheetValue.Expanded && sheetState.hasPartiallyExpandedState) {
            backControllerRef.current?.releaseToIdle()
            scope.launch { sheetState.partialExpand() }
        } else {
            dismiss()
        }
    }

    val sheetWindowInsets = remember(sheetState) { SheetWindowInsets(sheetState) }

    // Every visible frame of the sheet comes from one offset: drag, show(), hide() and the anchors
    // settle against `windowHeight` right from frame one.
    val fraction = remember(sheetState, windowHeight) {
        SheetFraction(
            state = sheetState,
            windowHeight = windowHeight,
            sheetHeight = { sheetHeight },
        )
    }

    BreezeOverlay(
        onDismissRequest = dismiss,
        visible = true,
        dismissOnClickOutside = properties.shouldDismissOnClickOutside,
        dismissOnBackPress = properties.shouldDismissOnBackPress &&
            sheetState.targetValue != SheetValue.Hidden,
        progress = OverlayProgress.External { fraction.value() },
        backdrop = backdrop.resolveSheet(scrimColor, LocalBreezeOverlayBackdrop.current),
        surfaceColor = containerColor,
        onBack = handleBack,
    ) {
        backControllerRef.current = LocalOverlayBackController.current
        val backState = LocalOverlayBackState.current

        // The surface reaches the window edge; only the handle and content are inset. Consuming the
        // offset keeps a partially expanded sheet from leaving a status-bar-high strip above it.
        BottomSheet(
            // Caller modifiers go first: a caller padding such as `statusBarsPadding()` reads the
            // window insets live, so applying it inside `consumeWindowInsets(sheetWindowInsets)`
            // would make its top padding shrink by the drag offset and the sheet's constraints grow
            // by the same amount on every drag frame — a 60Hz oscillation that blocks collapsing.
            modifier = Modifier
                .align(Alignment.TopCenter)
                .then(modifier)
                .alpha(if (shown) 1f else 0f)
                .graphicsLayer {
                    val b = backState.progress
                    if (b <= 0f || !shown || windowHeight <= 0 || size.width <= 0f || size.height <= 0f) {
                        return@graphicsLayer
                    }
                    // Guard offset access even after `shown`; skip scaling cleanly if anchors aren't ready.
                    val offset = if (sheetState.hasExpandedState) sheetState.requireOffset() else Float.NaN
                    if (offset.isNaN()) return@graphicsLayer
                    val maxShrinkPx = minOf(SheetPredictiveBackMaxScaleX.toPx(), size.width)
                    val scale = 1f - (maxShrinkPx * b / size.width)
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0.5f, windowHeight.toFloat() / size.height)
                }
                .onSizeChanged { sheetHeight = it.height }
                .consumeWindowInsets(sheetWindowInsets),
            state = sheetState,
            onDismissRequest = dismiss,
            maxWidth = sheetMaxWidth,
            gesturesEnabled = sheetGesturesEnabled && !backState.isGesturing,
            // Back is handled by OverlayLayer so stacked modals pop top-down; the sheet's own back
            // toggle lives in `properties.shouldDismissOnBackPress` and is wired through BreezeOverlay.
            backHandlerEnabled = false,
            shape = shape,
            containerColor = containerColor,
            contentColor = contentColor,
            tonalElevation = tonalElevation,
            shadowElevation = 0.dp,
            dragHandle = dragHandle,
            contentWindowInsets = contentWindowInsets,
            content = content,
        )
    }
}

private class SheetBackControllerRef {
    var current: OverlayBackController? = null
}

private val SheetPredictiveBackMaxScaleX = 48.dp
