package u9521.mioBox.ui.screen.scope

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import u9521.mioBox.config.store.ConfigStore
import u9521.mioBox.config.tree.ConfigTree
import u9521.mioBox.ui.component.breeze.bar.BreezeTopAppBar
import u9521.mioBox.ui.component.breeze.button.PaneBackButton
import u9521.mioBox.ui.component.breeze.button.SplitScreenRatioButton
import u9521.mioBox.ui.component.breeze.scaffold.BreezeScaffold
import u9521.mioBox.ui.config.ConfigRenderer
import u9521.mioBox.ui.screen.common.ServiceStatusBanner
import u9521.mioBox.ui.screen.help.HelpSheet
import u9521.mioBox.ui.screen.help.HelpToggleButton
import u9521.mioBox.ui.screen.restart.RestartScopeButton
import u9521.mioBox.ui.screen.restart.ScopeRestartDialog
import u9521.mioBox.ui.screen.restart.ScopeRestartState

/** One configuration scope: the whole scope rendered as a single lazy list. */
@Composable
fun ScopeBreeze(
    state: ScopeUiState,
    configTree: ConfigTree,
    store: ConfigStore,
    restart: ScopeRestartState,
    onConfirmRestart: () -> Unit,
    onBack: () -> Unit,
    onOpenSubPage: (String) -> Unit,
) {

    BreezeScaffold(
        message = restart.message,
        onMessageShown = restart::consumeMessage,
        topBar = {
            BreezeTopAppBar(
                title = { Text(state.title) },
                navigationIcon = {
                    PaneBackButton(
                        onClick = onBack,
                        collapseFraction = scrollBehavior.state.collapsedFraction,
                    )
                },
                actions = {
                    SplitScreenRatioButton()
                    RestartScopeButton(target = restart.target, onClick = restart::request)
                    HelpToggleButton(
                        helpMode = state.help.helpMode,
                        onClick = state.help::toggleHelpMode,
                    )
                },
            )
        },
    ) { innerPadding ->
        ConfigRenderer(
            nodes = state.nodes,
            configTree = configTree,
            store = store,
            innerPadding = innerPadding,
            listState = state.help.listState,
            helpMode = state.help.helpMode,
            highlightNodeKey = state.highlightNodeKey,
            topBarScrollBehavior = scrollBehavior,
            headerContent = state.serviceState?.let { serviceState ->
                {
                    ServiceStatusBanner(
                        serviceState = serviceState,
                        contentPadding = PaddingValues(top = 12.dp),
                    )
                }
            },
            onOpenSubPage = onOpenSubPage,
            onOpenHelp = state.help::openHelp,
        )
    }

    HelpSheet(
        node = state.help.helpNode,
        configTree = configTree,
        onDismiss = state.help::dismissHelp,
    )

    ScopeRestartDialog(
        pending = restart.pending,
        onDismiss = restart::dismiss,
        onConfirm = onConfirmRestart,
    )
}
