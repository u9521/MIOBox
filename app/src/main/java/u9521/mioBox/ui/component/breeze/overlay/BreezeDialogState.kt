package u9521.mioBox.ui.component.breeze.overlay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt

/** Whether a [BreezeAlertDialog] is shown or hidden. */
enum class DialogValue { Hidden, Visible }

/**
 * Show/hide state of a [BreezeAlertDialog], the dialog counterpart of Material3's `SheetState`.
 *
 * Uses a continuous `0f..1f` [visibilityProgress] axis so interrupted enters/exits resume smoothly
 * from the current frame without restarting. [isVisible] flips immediately on [show] / [hide],
 * while the dialog keeps itself mounted until [visibilityProgress] settles at `0f`.
 */
@Stable
class BreezeDialogState internal constructor(initialVisible: Boolean) {
    private val visibilityAnim = Animatable(if (initialVisible) 1f else 0f)
    private var transitionToken: Int = 0

    /** Continuous `0f..1f` dialog visibility fraction used by card motion and backdrop fade. */
    val visibilityProgress: Float
        get() = visibilityAnim.value

    internal val isAnimating: Boolean
        get() = visibilityAnim.isRunning

    /** Whether the dialog should be shown; read by the dialog to gate mounting and back presses. */
    var isVisible: Boolean by mutableStateOf(initialVisible)
        private set

    /** Settled value; [DialogValue.Visible] only once the enter animation finished. */
    var currentValue: DialogValue by mutableStateOf(
        if (initialVisible) DialogValue.Visible else DialogValue.Hidden,
    )
        private set

    /** Requested value; follows [show] / [hide] immediately. */
    var targetValue: DialogValue by mutableStateOf(currentValue)
        private set

    /** Animate in from current progress and suspend until settled. */
    suspend fun show() {
        if (isVisible && targetValue == DialogValue.Visible) return
        val token = ++transitionToken
        targetValue = DialogValue.Visible
        isVisible = true
        val remaining = (1f - visibilityAnim.value).coerceIn(0f, 1f)
        val duration = if (remaining <= 0f) {
            0
        } else {
            (OverlayEnterMillis * remaining).roundToInt().coerceAtLeast(1)
        }
        if (duration > 0) {
            visibilityAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = duration, easing = OverlayEnterEasing),
            )
        } else {
            visibilityAnim.snapTo(1f)
        }
        if (transitionToken == token) {
            currentValue = DialogValue.Visible
        }
    }

    /** Animate out from current progress and suspend until settled. */
    suspend fun hide() {
        if (!isVisible && targetValue == DialogValue.Hidden && visibilityAnim.value <= 0f) return
        val token = ++transitionToken
        targetValue = DialogValue.Hidden
        isVisible = false
        val remaining = visibilityAnim.value.coerceIn(0f, 1f)
        val duration = if (remaining <= 0f) {
            0
        } else {
            (OverlayExitMillis * remaining).roundToInt().coerceAtLeast(1)
        }
        if (duration > 0) {
            visibilityAnim.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = duration, easing = OverlayExitEasing),
            )
        } else {
            visibilityAnim.snapTo(0f)
        }
        if (transitionToken == token) {
            currentValue = DialogValue.Hidden
        }
    }
}

/**
 * Remembers a [BreezeDialogState] and keeps it in sync with [visible].
 *
 * The boolean form lets callers keep a plain `Boolean` while still animating out on close. Pass
 * `visible = false` (the default) and drive [BreezeDialogState.show] / [BreezeDialogState.hide]
 * for imperative control.
 */
@Composable
fun rememberBreezeDialogState(visible: Boolean = false): BreezeDialogState {
    val state = remember { BreezeDialogState(visible) }
    LaunchedEffect(visible) {
        if (visible) state.show() else state.hide()
    }
    return state
}
