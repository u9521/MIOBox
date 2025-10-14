package u9521.mioBox.ui.screen.scope

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import u9521.mioBox.MIOBoxApp
import u9521.mioBox.config.scopes.PLAYGROUND_SCOPE_ID
import u9521.mioBox.foundation.system.ScopeRestarter
import u9521.mioBox.ui.config.LocalDexScopePackage
import u9521.mioBox.ui.nav.BreezeRoute
import u9521.mioBox.ui.nav.LocalBreezeNavigator
import u9521.mioBox.ui.screen.help.rememberHelpModeState
import u9521.mioBox.ui.screen.restart.rememberScopeRestartExecutor
import u9521.mioBox.ui.screen.restart.rememberScopeRestartState
import u9521.mioBox.ui.util.LocalPaneSlot
import u9521.mioBox.ui.util.PaneSlot

/** Connects [ScopeBreeze] to the config tree, help mode, scope restart and the navigator. */
@Composable
fun ScopeEntry(scopeId: String, highlightNodeKey: String? = null) {
    val navigator = LocalBreezeNavigator.current
    val host = MIOBoxApp.instance.configHostOf(scopeId)
    val scopeInfo = host.tree.getScope(scopeId) ?: return
    val help = rememberHelpModeState()
    val restartTarget = ScopeRestarter.resolve(
        scopeId = scopeId,
        title = scopeInfo.title.resolve(),
        packageName = scopeInfo.packageName,
        packageNames = scopeInfo.packageNames,
    )
    val restart = rememberScopeRestartState(restartTarget)
    val onConfirmRestart = rememberScopeRestartExecutor(restart)
    // Left column is the list/parent half of a split: picking another child swaps the detail instead
    // of stacking a level. A lone or right-column page is drilling in, so it pushes.
    val replaceDetail = LocalPaneSlot.current == PaneSlot.Start
    val serviceState by MIOBoxApp.instance.lspService.state.collectAsStateWithLifecycle()

    val state = ScopeUiState(
        scopeId = scopeId,
        title = scopeInfo.title.resolve(),
        nodes = scopeInfo.nodes,
        help = help,
        highlightNodeKey = highlightNodeKey,
        serviceState = if (scopeId == PLAYGROUND_SCOPE_ID) null else serviceState,
    )

    CompositionLocalProvider(LocalDexScopePackage provides scopeInfo.packageName) {
        ScopeBreeze(
            state = state,
            configTree = host.tree,
            store = host.store,
            restart = restart,
            onConfirmRestart = onConfirmRestart,
            onBack = { navigator.pop() },
            onOpenSubPage = { key ->
                val route = BreezeRoute.SubPage(scopeId = scopeId, subPageNodeKey = key)
                if (replaceDetail) navigator.replace(route) else navigator.push(route)
            },
        )
    }
}
