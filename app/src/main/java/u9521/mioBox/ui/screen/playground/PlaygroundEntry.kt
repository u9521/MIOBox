package u9521.mioBox.ui.screen.playground

import androidx.compose.runtime.Composable
import u9521.mioBox.MIOBoxApp
import u9521.mioBox.config.scopes.PLAYGROUND_SCOPE_ID
import u9521.mioBox.ui.nav.BreezeRoute
import u9521.mioBox.ui.nav.LocalBreezeNavigator
import u9521.mioBox.ui.screen.help.rememberHelpModeState
import u9521.mioBox.ui.util.LocalPaneSlot
import u9521.mioBox.ui.util.PaneSlot

/** Connects [PlaygroundBreeze] to the registered playground config scope, help mode and navigator. */
@Composable
fun PlaygroundEntry(highlightNodeKey: String? = null) {
    val navigator = LocalBreezeNavigator.current
    val host = MIOBoxApp.instance.playgroundHost
    val scopeInfo = host.tree.getScope(PLAYGROUND_SCOPE_ID) ?: return
    // Left column is the list/parent half of a split: picking another child swaps the detail instead
    // of stacking a level. A lone or right-column page is drilling in, so it pushes.
    val replaceDetail = LocalPaneSlot.current == PaneSlot.Start
    val state = PlaygroundUiState(
        nodes = scopeInfo.nodes,
        help = rememberHelpModeState(),
        highlightNodeKey = highlightNodeKey,
    )

    PlaygroundBreeze(
        state = state,
        configTree = host.tree,
        store = host.store,
        onBack = { navigator.pop() },
        onOpenSubPage = { key ->
            val route = BreezeRoute.SubPage(scopeId = PLAYGROUND_SCOPE_ID, subPageNodeKey = key)
            if (replaceDetail) navigator.replace(route) else navigator.push(route)
        },
    )
}
