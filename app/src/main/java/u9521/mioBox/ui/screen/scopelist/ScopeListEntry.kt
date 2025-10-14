package u9521.mioBox.ui.screen.scopelist

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import u9521.mioBox.MIOBoxApp
import u9521.mioBox.config.model.ConfigNode
import u9521.mioBox.config.scopes.allScopes
import u9521.mioBox.ui.nav.BreezeRoute
import u9521.mioBox.ui.nav.LocalBreezeNavigator

/** Connects [ScopeListBreeze] to the config scope catalogue, the search index and the navigator. */
@Composable
fun ScopeListEntry() {
    val context = LocalContext.current
    val navigator = LocalBreezeNavigator.current
    val configTree = MIOBoxApp.instance.configTree
    val serviceState by MIOBoxApp.instance.lspService.state.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }

    val state = ScopeListUiState(
        scopes = allScopes.map { scope ->
            ScopeItemUiModel(
                scopeId = scope.scopeId,
                title = scope.title.resolve(context),
                summary = scope.summary?.resolve(context),
                packageName = scope.packageName.ifEmpty { context.packageName },
            )
        },
        searchQuery = searchQuery,
        searchResults = remember(searchQuery) { configTree.searchNodes(context, searchQuery) },
        serviceState = serviceState,
    )

    // Opening a scope replaces the detail column instead of pushing a second Scope: two pushed
    // Scopes pair with each other and render two scope columns, and a pushed Scope can never reach
    // a node that lives inside a sub page. The stack becomes the list tab plus the target chain
    // (scope + its sub page ancestors), so there is at most one detail and the highlight lands on
    // the page that actually owns the node.
    fun openScope(scopeId: String, highlightNodeKey: String? = null) {
        val root: NavKey = navigator.backStack.firstOrNull() as? BreezeRoute.TabRoute
            ?: BreezeRoute.TabRoute.Scope
        val keys = mutableListOf(root)
        val chain = highlightNodeKey
            ?.let { key -> configTree.ancestorsOf(key).filterIsInstance<ConfigNode.SubPage>().map { it.key } }
            .orEmpty()
        if (chain.isEmpty()) {
            keys += BreezeRoute.Scope(scopeId, highlightNodeKey = highlightNodeKey)
        } else {
            keys += BreezeRoute.Scope(scopeId)
            chain.forEachIndexed { index, subKey ->
                keys += BreezeRoute.SubPage(
                    scopeId = scopeId,
                    subPageNodeKey = subKey,
                    highlightNodeKey = if (index == chain.lastIndex) highlightNodeKey else null,
                )
            }
        }
        navigator.replaceAll(keys)
    }

    ScopeListBreeze(
        state = state,
        actions = ScopeListActions(
            onScopeClick = { scopeId -> openScope(scopeId) },
            onSearchHitClick = { hit -> openScope(hit.scopeId, hit.nodeKey) },
            onSearchQueryChange = { searchQuery = it },
            onClearSearch = { searchQuery = "" },
            onBack = { navigator.pop() },
        ),
    )
}
