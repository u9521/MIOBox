package u9521.mioBox.ui.screen.scopelist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import u9521.mioBox.R
import u9521.mioBox.ui.component.breeze.bar.SearchAppBarBreeze
import u9521.mioBox.ui.component.breeze.button.PaneBackButton
import u9521.mioBox.ui.component.breeze.list.SegmentedAppIconItem
import u9521.mioBox.ui.component.breeze.list.SegmentedListGroup
import u9521.mioBox.ui.component.breeze.list.segmentedListShapes
import u9521.mioBox.ui.component.breeze.scaffold.BreezeScaffold
import u9521.mioBox.ui.component.breeze.scaffold.BreezeScrollColumn
import u9521.mioBox.ui.screen.common.ServiceStatusBanner
import u9521.mioBox.ui.util.LocalPaneSlot

/** Side inset of the search result list, matching the catalogue it searches. */
private val SearchResultHorizontalPadding = 16.dp

class ScopeListActions(
    val onScopeClick: (String) -> Unit,
    val onSearchHitClick: (SearchHitUiModel) -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onClearSearch: () -> Unit,
    val onBack: () -> Unit,
)

/**
 * Scope list tab: one icon-led row per scope.
 *
 * The top bar is the app's single search entry, because this tab *is* the scope catalogue;
 * searching for a setting is a way to reach a scope you cannot name.
 */
@Composable
fun ScopeListBreeze(
    state: ScopeListUiState,
    actions: ScopeListActions,
) {
    BreezeScaffold(
        topBar = {
            SearchAppBarBreeze(
                title = { Text(stringResource(R.string.tab_scope)) },
                // Only while this catalogue shares the screen with a scope: there the back closes
                // the detail to the right; full screen it is a plain tab root and has no back.
                navigationIcon = {
                    if (LocalPaneSlot.current != null) {
                        PaneBackButton(
                            onClick = actions.onBack,
                            collapseFraction = scrollBehavior.state.collapsedFraction,
                        )
                    }
                },
                searchText = state.searchQuery,
                onSearchTextChange = actions.onSearchQueryChange,
                onClearClick = actions.onClearSearch,
                searchContent = { bottomPadding, closeSearch ->
                    SearchResults(
                        results = state.searchResults,
                        bottomPadding = bottomPadding,
                        onHitClick = { hit ->
                            closeSearch()
                            actions.onSearchHitClick(hit)
                        },
                    )
                },
            )
        },
    ) { innerPadding ->
        BreezeScrollColumn(innerPadding) {
            ServiceStatusBanner(serviceState = state.serviceState)
            SegmentedListGroup {
                state.scopes.forEach { scope ->
                    item(key = scope.scopeId) {
                        SegmentedAppIconItem(
                            title = scope.title,
                            summary = scope.summary,
                            packageName = scope.packageName,
                            onClick = { actions.onScopeClick(scope.scopeId) },
                        )
                    }
                }
            }
        }
    }
}

/** Full-screen search results list rendered inside `SearchAppBarBreeze`. */
@Composable
private fun SearchResults(
    results: List<SearchHitUiModel>,
    bottomPadding: Dp,
    onHitClick: (SearchHitUiModel) -> Unit,
) {
    val listState = rememberLazyListState()
    if (results.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.no_results),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    // One group per scope: a hit is a place inside a scope, so grouping by scope keeps the
    // result list reading like the catalogue the search replaced, instead of a flat pile.
    val groups = results.groupBy { it.scopeId }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = SearchResultHorizontalPadding),
        contentPadding = PaddingValues(
            top = 8.dp,
            bottom = bottomPadding + 16.dp,
        ),
        // Groups are separated by the header's own top spacing; the arrangement only spaces rows
        // inside a group, so the last row of a group and the next heading never get a stray gap.
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        groups.forEach { (scopeId, hits) ->
            item(key = "header_$scopeId", contentType = "header") {
                Text(
                    text = hits.first().scopeTitle,
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                )
            }
            itemsIndexed(items = hits, key = { _, hit -> hit.nodeKey }) { index, hit ->
                SegmentedListItem(
                    onClick = { onHitClick(hit) },
                    shapes = segmentedListShapes(index, hits.size),
                    colors = ListItemDefaults.segmentedColors(
                        containerColor = MaterialTheme.colorScheme.surfaceBright,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    supportingContent = {
                        Text(
                            hit.sectionTitle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingContent = if (hit.hidden) {
                        {
                            Text(
                                text = stringResource(R.string.search_hidden),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        null
                    },
                ) {
                    Text(hit.title)
                }
            }
        }
    }
}
