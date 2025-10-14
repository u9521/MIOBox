package u9521.mioBox.ui.screen.scopelist

import android.content.Context
import u9521.mioBox.R
import u9521.mioBox.config.model.ConfigNode
import u9521.mioBox.config.model.DisplayState
import u9521.mioBox.config.scopes.allScopes
import u9521.mioBox.config.tree.ConfigTree

/** Upper bound on returned search hits. */
private const val MaxSearchResults = 40

/**
 * Searches every named node of the config tree by display name.
 *
 * Named categories and sub pages are indexed alongside leaf fields: picking a category scrolls to
 * its section and pulses its outer background, while picking a sub page pulses its entry row on the
 * parent page. Unnamed categories (blank title) are skipped.
 *
 * Matching is name-only on purpose: the summary is prose the user has not read yet, so matching it
 * would surface rows whose titles bear no resemblance to the query.
 */
fun ConfigTree.searchNodes(context: Context, query: String): List<SearchHitUiModel> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return emptyList()

    val hits = mutableListOf<SearchHitUiModel>()
    for (scope in allScopes) {
        val scopeTitle = scope.title.resolve(context)
        ConfigTree.walkNodesWithPath(scope.nodes) { node, path ->
            if (hits.size >= MaxSearchResults) return@walkNodesWithPath
            if (node is ConfigNode.Category) {
                val title = node.name.resolve(context)
                if (title.isBlank() || !title.contains(trimmed, ignoreCase = true)) {
                    return@walkNodesWithPath
                }
                hits += SearchHitUiModel(
                    nodeKey = node.key,
                    scopeId = scope.scopeId,
                    scopeTitle = scopeTitle,
                    sectionTitle = if (path.isNotEmpty()) {
                        path.last().name.resolve(context)
                    } else {
                        context.getString(R.string.search_category)
                    },
                    title = title,
                    summary = node.summary?.resolve(context),
                    hidden = !hasVisibleDescendant(node),
                )
                return@walkNodesWithPath
            }
            val nameMatch = node.name.resolve(context).contains(trimmed, ignoreCase = true)
            // A node may widen what the search index matches (e.g. selected apps, a stored value).
            val extraMatch = (node as? ConfigNode.Field)
                ?.extraSearchText?.invoke(context, store)?.contains(trimmed, ignoreCase = true) == true
            if (!nameMatch && !extraMatch) {
                return@walkNodesWithPath
            }
            hits += SearchHitUiModel(
                nodeKey = node.key,
                scopeId = scope.scopeId,
                scopeTitle = scopeTitle,
                sectionTitle = path.lastOrNull()?.name?.resolve(context).orEmpty(),
                title = node.name.resolve(context),
                summary = node.summary?.resolve(context),
                // A hidden node is still indexed (its row exists in the declaration); flag it so the
                // results list can say it will be revealed read-only when picked.
                hidden = resolveDisplayState(node.key) == DisplayState.HIDE,
            )
        }
    }
    return hits
}

private fun ConfigTree.hasVisibleDescendant(node: ConfigNode): Boolean = when (node) {
    is ConfigNode.Category -> node.children.any { hasVisibleDescendant(it) }
    else -> resolveDisplayState(node.key) != DisplayState.HIDE
}
