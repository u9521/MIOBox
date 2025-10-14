package u9521.mioBox.ui.screen.playground

import androidx.compose.runtime.Stable
import u9521.mioBox.config.model.ConfigNode
import u9521.mioBox.ui.screen.help.HelpModeState

/** State of the config DSL playground page. */
@Stable
class PlaygroundUiState(
    val nodes: List<ConfigNode>,
    val help: HelpModeState,
    val highlightNodeKey: String? = null,
)
