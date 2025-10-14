package u9521.mioBox.ui.screen.scope

import androidx.compose.runtime.Stable
import u9521.mioBox.config.model.ConfigNode
import u9521.mioBox.foundation.system.LspServiceState
import u9521.mioBox.ui.screen.help.HelpModeState

/** State of one configuration scope page. */
@Stable
class ScopeUiState(
    val scopeId: String,
    val title: String,
    val nodes: List<ConfigNode>,
    val help: HelpModeState,
    /** Node a search result pointed at; the page scrolls to it and pulses its row. */
    val highlightNodeKey: String? = null,
    val serviceState: LspServiceState? = null,
)
