package u9521.mioBox.ui.screen.help

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import u9521.mioBox.config.model.ConfigNode

/**
 * Help mode plus the list scroll position of one configuration page.
 *
 * Both scope pages and sub pages need the same three pieces of state, and help mode has to survive
 * the sheet it opens being dismissed, so it lives above the sheet rather than inside it.
 */
@Stable
class HelpModeState(
    val listState: LazyListState,
) {
    var helpMode by mutableStateOf(false)
        private set

    /** Node whose help sheet is open, or `null` when it is closed. */
    var helpNode by mutableStateOf<ConfigNode?>(null)
        private set

    fun toggleHelpMode() {
        helpMode = !helpMode
        // Leaving help mode also drops the sheet it opened; keeping it would strand a modal layer
        // whose whole purpose was to explain a mode that is no longer on.
        if (!helpMode) helpNode = null
    }

    fun openHelp(node: ConfigNode) {
        helpNode = node
    }

    fun dismissHelp() {
        helpNode = null
    }
}

/** Remembers a [HelpModeState] with a fresh scroll position. */
@Composable
fun rememberHelpModeState(): HelpModeState {
    val listState = rememberLazyListState()
    return remember(listState) { HelpModeState(listState) }
}