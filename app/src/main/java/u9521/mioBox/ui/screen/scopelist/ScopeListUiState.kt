package u9521.mioBox.ui.screen.scopelist

import androidx.compose.runtime.Immutable
import u9521.mioBox.foundation.system.LspServiceState

/** One scope row on the scope list tab. */
@Immutable
data class ScopeItemUiModel(
    val scopeId: String,
    val title: String,
    val summary: String?,
    val packageName: String,
)

/** One configuration node hit of the cross-scope search. */
@Immutable
data class SearchHitUiModel(
    val nodeKey: String,
    val scopeId: String,
    val scopeTitle: String,
    /** Category the node lives under, empty when it sits at the scope root. */
    val sectionTitle: String,
    val title: String,
    val summary: String?,
    /** Resolves to HIDE under the current values; picking it reveals it read-only in the page. */
    val hidden: Boolean = false,
)

/** State of the scope list tab. */
@Immutable
data class ScopeListUiState(
    val scopes: List<ScopeItemUiModel> = emptyList(),
    val searchQuery: String = "",
    val searchResults: List<SearchHitUiModel> = emptyList(),
    val serviceState: LspServiceState = LspServiceState.Binding,
)
