package u9521.mioBox.ui.nav

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch
import u9521.mioBox.R
import u9521.mioBox.config.model.ConfigNode
import u9521.mioBox.config.scopes.PLAYGROUND_SCOPE_ID
import u9521.mioBox.config.tree.ConfigTree

private const val SCHEME = "miobox"
private const val HOST_HOME = "home"
private const val HOST_SCOPES = "scopes"
private const val HOST_SETTINGS = "settings"
private const val HOST_ABOUT = "about"
private const val HOST_THEME = "theme"
private const val HOST_PALETTE = "palette"
private const val HOST_PLAYGROUND = "playground"
private const val HOST_SCOPE = "scope"
private const val HOST_SUBPAGE = "subpage"
private const val HOST_NODE = "node"
private const val PATH_PLAYGROUND_NODE = "/node"
private const val PARAM_ID = "id"
private const val PARAM_NODE = "node"

/** Outcome of resolving a `miobox://` deep link URI. */
internal sealed interface DeepLinkResult {
    data class Navigate(val stack: List<BreezeRoute>) : DeepLinkResult
    data class TargetNotFound(val target: String) : DeepLinkResult
    data object Invalid : DeepLinkResult
}

/** Collects incoming [Intent]s and replaces the stack with resolved `miobox://` routes. */
@Composable
fun BreezeIntentRouter(
    intentChannel: ReceiveChannel<Intent>,
    pagerState: PagerState,
    configTree: ConfigTree,
    playgroundTree: () -> ConfigTree,
) {
    val navigator = LocalBreezeNavigator.current
    val context = LocalContext.current
    val currentResources by rememberUpdatedState(LocalResources.current)
    val currentConfigTree by rememberUpdatedState(configTree)
    val currentPlaygroundTree by rememberUpdatedState(playgroundTree)

    LaunchedEffect(intentChannel, navigator, pagerState) {
        var pagerSyncJob: Job? = null
        for (intent in intentChannel) {
            when (val result = resolveDeepLink(intent.data, currentConfigTree, currentPlaygroundTree)) {
                null -> Unit
                is DeepLinkResult.Navigate -> {
                    navigator.replaceAll(result.stack)
                    pagerSyncJob?.cancel()
                    val rootTab = result.stack.firstOrNull() as? BreezeRoute.TabRoute
                    if (rootTab != null && pagerState.currentPage != rootTab.ordinal) {
                        pagerSyncJob = launch { pagerState.scrollToPage(rootTab.ordinal) }
                    }
                }

                is DeepLinkResult.TargetNotFound -> {
                    Toast.makeText(
                        context,
                        currentResources.getString(R.string.deeplink_target_not_found, result.target),
                        Toast.LENGTH_SHORT,
                    ).show()
                }

                DeepLinkResult.Invalid -> {
                    Toast.makeText(
                        context,
                        currentResources.getString(R.string.deeplink_invalid),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }
}

/**
 * Parses `miobox://` deep links into a target back stack or an explicit error outcome.
 * Returns `null` for non-`miobox://` intents so normal launches are silently ignored.
 */
internal fun resolveDeepLink(
    uri: Uri?,
    configTree: ConfigTree,
    playgroundTree: () -> ConfigTree,
): DeepLinkResult? {
    if (uri == null || uri.scheme != SCHEME) return null

    val path = uri.path.orEmpty()
    val isRootPath = path.isEmpty() || path == "/"

    return when (uri.host) {
        HOST_HOME -> if (isRootPath) {
            DeepLinkResult.Navigate(listOf(BreezeRoute.TabRoute.Home))
        } else {
            DeepLinkResult.Invalid
        }

        HOST_SCOPES -> if (isRootPath) {
            DeepLinkResult.Navigate(listOf(BreezeRoute.TabRoute.Scope))
        } else {
            DeepLinkResult.Invalid
        }

        HOST_SETTINGS -> if (isRootPath) {
            DeepLinkResult.Navigate(listOf(BreezeRoute.TabRoute.Settings))
        } else {
            DeepLinkResult.Invalid
        }

        HOST_ABOUT -> if (isRootPath) {
            DeepLinkResult.Navigate(listOf(BreezeRoute.TabRoute.Settings, BreezeRoute.About))
        } else {
            DeepLinkResult.Invalid
        }

        HOST_THEME, HOST_PALETTE -> if (isRootPath) {
            DeepLinkResult.Navigate(listOf(BreezeRoute.TabRoute.Settings, BreezeRoute.ColorPalette))
        } else {
            DeepLinkResult.Invalid
        }

        HOST_PLAYGROUND -> when {
            isRootPath -> DeepLinkResult.Navigate(
                listOf(BreezeRoute.TabRoute.Settings, BreezeRoute.Playground()),
            )

            path == PATH_PLAYGROUND_NODE -> resolvePlaygroundNode(uri, playgroundTree)
            else -> DeepLinkResult.Invalid
        }

        HOST_SCOPE -> if (isRootPath) resolveScope(uri, configTree) else DeepLinkResult.Invalid

        HOST_SUBPAGE -> if (isRootPath) resolveSubPage(uri, configTree) else DeepLinkResult.Invalid

        HOST_NODE -> if (isRootPath) resolveNode(uri, configTree) else DeepLinkResult.Invalid

        else -> DeepLinkResult.Invalid
    }
}

private fun resolvePlaygroundNode(
    uri: Uri,
    playgroundTree: () -> ConfigTree,
): DeepLinkResult {
    val nodeKey = uri.getQueryParameter(PARAM_NODE)?.takeIf { it.isNotBlank() }
        ?: return DeepLinkResult.Invalid
    val tree = playgroundTree()
    if (tree.findNode(nodeKey) == null) return DeepLinkResult.TargetNotFound(nodeKey)
    val ancestors = tree.subPageAncestors(nodeKey)
    val stack = if (ancestors.isEmpty()) {
        listOf(BreezeRoute.TabRoute.Settings, BreezeRoute.Playground(highlightNodeKey = nodeKey))
    } else {
        listOf(BreezeRoute.TabRoute.Settings, BreezeRoute.Playground()) +
            highlightedSubPageChain(PLAYGROUND_SCOPE_ID, ancestors, nodeKey)
    }
    return DeepLinkResult.Navigate(stack)
}

private fun resolveScope(uri: Uri, configTree: ConfigTree): DeepLinkResult {
    val scopeId = uri.getQueryParameter(PARAM_ID)?.takeIf { it.isNotBlank() }
        ?: return DeepLinkResult.Invalid
    if (configTree.getScope(scopeId) == null) return DeepLinkResult.TargetNotFound(scopeId)
    return DeepLinkResult.Navigate(listOf(BreezeRoute.TabRoute.Scope, BreezeRoute.Scope(scopeId)))
}

private fun resolveSubPage(uri: Uri, configTree: ConfigTree): DeepLinkResult {
    val subPageKey = uri.getQueryParameter(PARAM_NODE)?.takeIf { it.isNotBlank() }
        ?: return DeepLinkResult.Invalid
    val node = configTree.findNode(subPageKey)
    val scopeId = configTree.scopeOf(subPageKey)
    if (node !is ConfigNode.SubPage || scopeId == null) {
        return DeepLinkResult.TargetNotFound(subPageKey)
    }
    val ancestors = configTree.subPageAncestors(subPageKey)
    val stack = listOf(BreezeRoute.TabRoute.Scope, BreezeRoute.Scope(scopeId)) +
        ancestors.map { BreezeRoute.SubPage(scopeId, it) } +
        BreezeRoute.SubPage(scopeId, subPageKey)
    return DeepLinkResult.Navigate(stack)
}

private fun resolveNode(uri: Uri, configTree: ConfigTree): DeepLinkResult {
    val nodeKey = uri.getQueryParameter(PARAM_NODE)?.takeIf { it.isNotBlank() }
        ?: return DeepLinkResult.Invalid
    val node = configTree.findNode(nodeKey)
    val scopeId = configTree.scopeOf(nodeKey)
    if (node == null || scopeId == null) return DeepLinkResult.TargetNotFound(nodeKey)
    val ancestors = configTree.subPageAncestors(nodeKey)
    val stack = if (ancestors.isEmpty()) {
        listOf(
            BreezeRoute.TabRoute.Scope,
            BreezeRoute.Scope(scopeId, highlightNodeKey = nodeKey),
        )
    } else {
        listOf(BreezeRoute.TabRoute.Scope, BreezeRoute.Scope(scopeId)) +
            highlightedSubPageChain(scopeId, ancestors, nodeKey)
    }
    return DeepLinkResult.Navigate(stack)
}

private fun ConfigTree.subPageAncestors(nodeKey: String): List<String> =
    ancestorsOf(nodeKey).filterIsInstance<ConfigNode.SubPage>().map { it.key }

private fun highlightedSubPageChain(
    scopeId: String,
    ancestors: List<String>,
    highlightNodeKey: String,
): List<BreezeRoute.SubPage> =
    ancestors.dropLast(1).map { BreezeRoute.SubPage(scopeId, it) } +
        BreezeRoute.SubPage(scopeId, ancestors.last(), highlightNodeKey = highlightNodeKey)
