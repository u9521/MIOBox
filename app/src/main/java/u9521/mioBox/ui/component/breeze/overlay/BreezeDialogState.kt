package u9521.mioBox.ui.component.breeze.overlay

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first

/** Whether a [BreezeAlertDialog] is shown or hidden. */
enum class DialogValue { Hidden, Visible }

/**
 * Show/hide state of a [BreezeAlertDialog], the dialog counterpart of Material3's `SheetState`.
 *
 * The dialog keeps its card animation: [show] and [hide] flip [isVisible], which the dialog's
 * `AnimatedVisibility` already tracks, so callers drive the same fade/slide with a suspending API
 * instead of a `visible` parameter. Hold a state and call [show] / [hide] to animate; drop the state
 * (or let [hide] return) to let the dialog unmount once its exit finishes.
 *
 * [isVisible] is a snapshot-backed `State`, so a caller flipping it inside composition (via
 * [rememberBreezeDialogState]'s boolean form) recomposes the dialog exactly like the old parameter.
 */
@Stable
class BreezeDialogState internal constructor(initialVisible: Boolean) {
    /** Card transition the dialog feeds to its `AnimatedVisibility`; shared with the caller. */
    internal val motion = MutableTransitionState(initialVisible)

    /** Whether the dialog should be shown; read by the dialog to gate mounting and the backdrop. */
    var isVisible: Boolean by mutableStateOf(initialVisible)
        private set

    /** Settled value; [DialogValue.Visible] only once the enter animation finished. */
    var currentValue: DialogValue = if (initialVisible) DialogValue.Visible else DialogValue.Hidden
        private set

    /** Requested value; follows [show] / [hide] immediately. */
    var targetValue: DialogValue = currentValue
        private set

    /** Animate in and suspend until the enter transition settles. */
    suspend fun show() {
        if (isVisible) return
        targetValue = DialogValue.Visible
        isVisible = true
        motion.targetState = true
        snapshotFlow { motion.isIdle }.first { it }
        currentValue = DialogValue.Visible
    }

    /** Animate out and suspend until the exit transition settles. */
    suspend fun hide() {
        if (!isVisible) return
        targetValue = DialogValue.Hidden
        isVisible = false
        motion.targetState = false
        snapshotFlow { motion.isIdle }.first { it }
        currentValue = DialogValue.Hidden
    }
}

/**
 * Remembers a [BreezeDialogState] and keeps it in sync with [visible].
 *
 * The boolean form is the ergonomic replacement for the old `visible` parameter: callers keep a
 * plain `Boolean` and the dialog still animates out, because the dialog stays composed and only its
 * card transition flips. Pass `visible = false` (the default) and drive the returned state with
 * [BreezeDialogState.show] / [BreezeDialogState.hide] for imperative control.
 */
@Composable
fun rememberBreezeDialogState(visible: Boolean = false): BreezeDialogState {
    val state = remember { BreezeDialogState(visible) }
    LaunchedEffect(visible) {
        if (visible) state.show() else state.hide()
    }
    return state
}
