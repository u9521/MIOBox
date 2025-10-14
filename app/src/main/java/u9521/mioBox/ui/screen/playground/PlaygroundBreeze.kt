package u9521.mioBox.ui.screen.playground

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import u9521.mioBox.R
import u9521.mioBox.config.store.ConfigStore
import u9521.mioBox.config.tree.ConfigTree
import u9521.mioBox.ui.component.breeze.bar.BreezeTopAppBar
import u9521.mioBox.ui.component.breeze.button.PaneBackButton
import u9521.mioBox.ui.component.breeze.button.SplitScreenRatioButton
import u9521.mioBox.ui.component.breeze.scaffold.BreezeScaffold
import u9521.mioBox.ui.config.ConfigRenderer
import u9521.mioBox.ui.screen.help.HelpSheet
import u9521.mioBox.ui.screen.help.HelpToggleButton

/** Interactive catalogue of every config DSL control bound to throwaway `debug_` keys. */
@Composable
fun PlaygroundBreeze(
    state: PlaygroundUiState,
    configTree: ConfigTree,
    store: ConfigStore,
    onBack: () -> Unit,
    onOpenSubPage: (String) -> Unit,
) {

    BreezeScaffold(
        topBar = {
            BreezeTopAppBar(
                title = { Text(stringResource(R.string.debug_title)) },
                navigationIcon = {
                    PaneBackButton(
                        onClick = onBack,
                        collapseFraction = scrollBehavior.state.collapsedFraction,
                    )
                },
                actions = {
                    SplitScreenRatioButton()
                    HelpToggleButton(helpMode = state.help.helpMode, onClick = state.help::toggleHelpMode)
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
            onOpenSubPage = onOpenSubPage,
            onOpenHelp = state.help::openHelp,
        )
    }

    HelpSheet(
        node = state.help.helpNode,
        configTree = configTree,
        onDismiss = state.help::dismissHelp,
    )
}
