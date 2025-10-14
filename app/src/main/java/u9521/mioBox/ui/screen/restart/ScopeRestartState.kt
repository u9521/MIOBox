package u9521.mioBox.ui.screen.restart

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import u9521.mioBox.R
import u9521.mioBox.foundation.system.RestartKind
import u9521.mioBox.foundation.system.RestartResult
import u9521.mioBox.foundation.system.RestartTarget
import u9521.mioBox.foundation.system.ScopeRestarter
import u9521.mioBox.ui.util.UiMessage

/**
 * Restart state of one scope page: the target awaiting confirmation, plus the one-shot feedback
 * message after the command runs. The [target] itself is fixed for the page's lifetime.
 */
@Stable
class ScopeRestartState(val target: RestartTarget?) {

    /** Target whose confirm dialog is open, or `null` when it is closed. */
    var pending by mutableStateOf<RestartTarget?>(null)
        private set

    /** One-shot result message fed to the scaffold's snackbar. */
    var message by mutableStateOf<UiMessage?>(null)
        private set

    /** Asks the user to confirm restarting this scope. No-op when the scope has no target. */
    fun request() {
        target?.let { pending = it }
    }

    /** Closes the confirm dialog without restarting. */
    fun dismiss() {
        pending = null
    }

    /** Clears [message] once its snackbar has been shown. */
    fun consumeMessage(id: Long) {
        if (message?.id == id) message = null
    }

    internal fun takePending(): RestartTarget? = pending.also { pending = null }

    internal fun post(text: String) {
        message = UiMessage(text = text)
    }
}

/** Remembers a [ScopeRestartState] for a page whose [target] is fixed at composition. */
@Composable
fun rememberScopeRestartState(target: RestartTarget?): ScopeRestartState =
    remember(target) { ScopeRestartState(target) }

/**
 * Wires a [ScopeRestartState]'s confirm action to [ScopeRestarter]: runs the command off the main
 * thread and posts the outcome as a one-shot message.
 *
 * Kept out of the `*Entry` so the coroutine scope and string lookup live in one place; the entry
 * keeps only `rememberScopeRestartState` plus this callback.
 */
@Composable
fun rememberScopeRestartExecutor(state: ScopeRestartState): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(state, context) {
        {
            state.takePending()?.let { target ->
                scope.launch {
                    val result = ScopeRestarter.restart(target)
                    state.post(restartMessage(context, result, target))
                }
            }
        }
    }
}

private fun restartMessage(context: Context, result: RestartResult, target: RestartTarget): String =
    when (result) {
        RestartResult.Success -> when (target.kind) {
            RestartKind.ForceStop -> context.getString(R.string.force_stopped, target.title)
            else -> context.getString(R.string.scope_restarted, target.title)
        }

        RestartResult.NotInstalled -> context.getString(R.string.restart_scope_not_installed)
        RestartResult.NoRoot -> context.getString(R.string.restart_scope_no_root)
        is RestartResult.Failed -> context.getString(R.string.restart_scope_failed)
    }
