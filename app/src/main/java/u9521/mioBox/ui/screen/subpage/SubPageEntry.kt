package u9521.mioBox.ui.screen.subpage

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import u9521.mioBox.MIOBoxApp
import u9521.mioBox.config.model.ConfigNode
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

/** Connects [SubPageBreeze] to one `ConfigNode.SubPage` of the config tree. */
@Composable
fun SubPageEntry(
    scopeId: String,
    subPageNodeKey: String,
    highlightNodeKey: String? = null,
) {
    val navigator = LocalBreezeNavigator.current
    val context = LocalContext.current
    val host = MIOBoxApp.instance.configHostOf(scopeId)
    val subPage = host.tree.findNode(subPageNodeKey) as? ConfigNode.SubPage ?: return
    // A sub page restarts the scope it lives in.
    val scopeInfo = host.tree.getScope(scopeId)
    val scopeTitle = scopeInfo?.title?.resolve()
    val restartTarget = if (scopeInfo != null && scopeTitle != null) {
        ScopeRestarter.resolve(
            scopeInfo.scopeId,
            scopeTitle,
            scopeInfo.packageName,
            scopeInfo.packageNames,
        )
    } else {
        null
    }
    val restart = rememberScopeRestartState(restartTarget)
    val onConfirmRestart = rememberScopeRestartExecutor(restart)
    // Left column is the list/parent half of a split: picking another child swaps the detail instead
    // of stacking a level. A lone or right-column page is drilling in, so it pushes.
    val replaceDetail = LocalPaneSlot.current == PaneSlot.Start
    val serviceState by MIOBoxApp.instance.lspService.state.collectAsStateWithLifecycle()

    val state = SubPageUiState(
        title = subPage.name.resolve(context),
        nodes = subPage.children,
        subPageNodeKey = subPageNodeKey,
        help = rememberHelpModeState(),
        highlightNodeKey = highlightNodeKey,
        serviceState = if (scopeId == PLAYGROUND_SCOPE_ID) null else serviceState,
    )

    CompositionLocalProvider(LocalDexScopePackage provides scopeInfo?.packageName) {
        SubPageBreeze(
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
