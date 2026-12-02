package u9521.mioBox.ui.component.breeze.menu

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorPosition
import androidx.compose.material3.MenuDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LayerOutsets
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.PopupPositionProvider
import u9521.mioBox.ui.component.breeze.overlay.BreezeOverlay
import u9521.mioBox.ui.component.breeze.overlay.LocalOverlayBackState
import u9521.mioBox.ui.component.breeze.overlay.OverlayBackdrop
import u9521.mioBox.ui.component.breeze.overlay.OverlayBackState
import u9521.mioBox.ui.component.breeze.overlay.OverlayProgress
import kotlin.math.roundToInt

/**
 * Dropdown popup rendered inside [BreezeOverlay] instead of a platform Compose `Popup`.
 *
 * Hosting the menu on the shared overlay stack keeps predictive-back dispatch on the host dialog
 * window rather than a short-lived `PopupLayout`, avoiding Android `NavigationEventDispatcher`
 * detach races while preserving anchor-relative positioning and Material 3 menu motion.
 */
@Composable
fun BreezeDropdownMenuPopup(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    popupPositionProvider: PopupPositionProvider =
        MenuDefaults.rememberDropdownMenuPopupPositionProvider(MenuAnchorPosition.Below),
    dismissOnBackPress: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    var anchorBoundsInScreen by remember { mutableStateOf<IntRect?>(null) }

    // Keep a zero-size probe bound to the caller's slot so anchor bounds are known before opening.
    Box(
        modifier = Modifier
            .size(0.dp)
            .onGloballyPositioned { coordinates ->
                val target = coordinates.parentLayoutCoordinates?.takeIf { it.isAttached }
                    ?: coordinates.takeIf { it.isAttached }
                    ?: return@onGloballyPositioned
                val origin = target.positionOnScreen()
                val rect = IntRect(
                    offset = IntOffset(origin.x.roundToInt(), origin.y.roundToInt()),
                    size = target.size,
                )
                if (anchorBoundsInScreen != rect) {
                    anchorBoundsInScreen = rect
                }
            },
    )

    var present by remember { mutableStateOf(expanded) }
    if (expanded) present = true
    val expandedState = remember { MutableTransitionState(false) }
    expandedState.targetState = expanded
    if (present && !expanded && !expandedState.currentState && !expandedState.targetState) {
        present = false
    }
    if (!present) return

    val currentExpanded by rememberUpdatedState(expanded)
    val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)

    BreezeOverlay(
        onDismissRequest = { if (currentExpanded) currentOnDismissRequest() },
        visible = true,
        dismissOnClickOutside = dismissOnClickOutside,
        dismissOnBackPress = dismissOnBackPress && expanded,
        progress = OverlayProgress.External { if (expanded) 1f else 0f },
        backdrop = OverlayBackdrop.scrim(alpha = 0f),
        surfaceColor = Color.Unspecified,
    ) {
        val backState = LocalOverlayBackState.current
        DropdownMenuOverlaySurface(
            expandedState = expandedState,
            backState = backState,
            anchorBoundsInScreen = anchorBoundsInScreen,
            popupPositionProvider = popupPositionProvider,
            modifier = modifier,
            content = content,
        )
    }
}

@Composable
private fun DropdownMenuOverlaySurface(
    expandedState: MutableTransitionState<Boolean>,
    backState: OverlayBackState,
    anchorBoundsInScreen: IntRect?,
    popupPositionProvider: PopupPositionProvider,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    var overlayOriginOnScreen by remember { mutableStateOf<IntOffset?>(null) }
    val placementHolder = remember { MenuPlacementHolder() }

    val transition = rememberTransition(expandedState, label = "BreezeDropdownMenu")
    val scale by transition.animateFloat(
        transitionSpec = {
            if (false isTransitioningTo true) {
                MaterialTheme.motionScheme.fastSpatialSpec()
            } else {
                // Use critically-damped effects curve on exit so predictive-back scaling never overshoots.
                MaterialTheme.motionScheme.fastEffectsSpec()
            }
        },
        label = "MenuScale",
    ) { isExpanded -> if (isExpanded) 1f else 0.8f }
    val contentAlpha by transition.animateFloat(
        transitionSpec = { MaterialTheme.motionScheme.fastEffectsSpec() },
        label = "MenuAlpha",
    ) { isExpanded -> if (isExpanded) 1f else 0f }

    val layoutDirection = LocalLayoutDirection.current
    val currentOverlayOrigin = overlayOriginOnScreen
    val anchorInOverlay = remember(anchorBoundsInScreen, currentOverlayOrigin) {
        if (anchorBoundsInScreen != null && currentOverlayOrigin != null) {
            anchorBoundsInScreen.translate(-currentOverlayOrigin.x, -currentOverlayOrigin.y)
        } else {
            null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                if (!coordinates.isAttached) return@onGloballyPositioned
                val pos = coordinates.positionOnScreen()
                val next = IntOffset(pos.x.roundToInt(), pos.y.roundToInt())
                if (overlayOriginOnScreen != next) {
                    overlayOriginOnScreen = next
                }
            },
    ) {
        Box(
            modifier = Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                val windowSize = IntSize(constraints.maxWidth, constraints.maxHeight)
                val menuSize = IntSize(placeable.width, placeable.height)
                val anchor = anchorInOverlay
                val ready = anchor != null &&
                    windowSize.width > 0 &&
                    windowSize.height > 0 &&
                    menuSize.width > 0 &&
                    menuSize.height > 0
                if (ready) {
                    val offset = popupPositionProvider.calculatePosition(
                        anchorBounds = anchor,
                        windowSize = windowSize,
                        layoutDirection = layoutDirection,
                        popupContentSize = menuSize,
                    )
                    placementHolder.transformOrigin = calculateMenuTransformOrigin(
                        anchorBounds = anchor,
                        menuBounds = IntRect(offset, menuSize),
                    )
                    placementHolder.positioned = true
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place(offset)
                    }
                } else {
                    placementHolder.positioned = false
                    layout(constraints.maxWidth, constraints.maxHeight) {}
                }
            },
        ) {
            Column(
                modifier = modifier
                    .width(IntrinsicSize.Max)
                    .graphicsLayer {
                        outsets = LayerOutsets(MenuShadowBleed)
                        if (!placementHolder.positioned) {
                            alpha = 0f
                            return@graphicsLayer
                        }
                        val b = backState.progress
                        val gestureScale = lerp(1f, MenuBackMinScale, b)
                        val gestureAlpha = lerp(1f, MenuBackMinAlpha, b)
                        scaleX = scale * gestureScale
                        scaleY = scale * gestureScale
                        alpha = contentAlpha * gestureAlpha
                        transformOrigin = placementHolder.transformOrigin
                    }
                    // Consume unhandled taps at pointer-up on non-interactive menu areas so they
                    // cannot reach OverlayScrim while child clicks and Slider drags stay intact.
                    .pointerInput(Unit) { detectTapGestures {} },
                content = content,
            )
        }
    }
}

@Stable
private class MenuPlacementHolder {
    var positioned: Boolean = false
    var transformOrigin: TransformOrigin = TransformOrigin.Center
}

private fun calculateMenuTransformOrigin(anchorBounds: IntRect, menuBounds: IntRect): TransformOrigin {
    val pivotX = when {
        menuBounds.left >= anchorBounds.right -> 0f
        menuBounds.right <= anchorBounds.left -> 1f
        menuBounds.width == 0 -> 0f
        else -> {
            val intersectionCenter =
                (maxOf(anchorBounds.left, menuBounds.left) + minOf(anchorBounds.right, menuBounds.right)) / 2
            (intersectionCenter - menuBounds.left).toFloat() / menuBounds.width
        }
    }
    val pivotY = when {
        menuBounds.top >= anchorBounds.bottom -> 0f
        menuBounds.bottom <= anchorBounds.top -> 1f
        menuBounds.height == 0 -> 0f
        else -> {
            val intersectionCenter =
                (maxOf(anchorBounds.top, menuBounds.top) + minOf(anchorBounds.bottom, menuBounds.bottom)) / 2
            (intersectionCenter - menuBounds.top).toFloat() / menuBounds.height
        }
    }
    return TransformOrigin(pivotX, pivotY)
}

private val MenuShadowBleed = 24.dp
private const val MenuBackMinScale = 0.88f
private const val MenuBackMinAlpha = 0.95f
