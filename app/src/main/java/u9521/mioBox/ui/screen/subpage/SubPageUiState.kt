package u9521.mioBox.ui.screen.subpage

import androidx.compose.runtime.Stable
import u9521.mioBox.config.model.ConfigNode
import u9521.mioBox.foundation.system.LspServiceState
import u9521.mioBox.ui.screen.help.HelpModeState

/** State of one sub page. */
@Stable
class SubPageUiState(
    val title: String,
    val nodes: List<ConfigNode>,
    @Suppress("unused") val subPageNodeKey: String,
    val help: HelpModeState,
    /** Node a search result pointed at; the page scrolls to it and pulses its row once. */
    val highlightNodeKey: String? = null,
    val serviceState: LspServiceState? = null,
)
