package u9521.mioBox.ui.screen.help

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import u9521.mioBox.config.deobfuscation.DexFeatureKeys
import u9521.mioBox.config.deobfuscation.DexScopes
import u9521.mioBox.config.help.toHelpMarkdown
import u9521.mioBox.config.model.ConfigNode
import u9521.mioBox.config.scopes.allScopes
import u9521.mioBox.config.tree.ConfigTree
import u9521.mioBox.foundation.dexkit.DexKitRepository
import u9521.mioBox.ui.component.breeze.markdown.LazyMarkdownContent
import u9521.mioBox.ui.component.breeze.markdown.rememberLazyMarkdownState
import u9521.mioBox.ui.component.breeze.markdown.style.BreezeMarkdownStyle
import u9521.mioBox.ui.component.breeze.markdown.style.Default
import u9521.mioBox.ui.component.breeze.overlay.BreezeOverlaySheet

/** Width the help sheet grows to before it stops widening on a large window. */
private val HelpSheetMaxWidth = 640.dp

/**
 * Help sheet for one configuration node.
 *
 * The body is generated from the node declaration and current DexKit query status, so this
 * composable only decides how it is hosted: a bottom sheet on a phone, capped in width on a tablet
 * rather than a second pane that would compete with the sub-page detail slot.
 */
@Composable
fun HelpSheet(
    node: ConfigNode?,
    configTree: ConfigTree,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val target = node ?: return
    val dexStatuses by DexKitRepository.status.collectAsStateWithLifecycle()

    val failedDexQueries = remember(target, dexStatuses) {
        val scopePkg = configTree.scopeOf(target.key)?.let { scopeId ->
            allScopes.firstOrNull { it.scopeId == scopeId }?.packageName?.ifEmpty { null }
        }
        val keys = when (target) {
            is ConfigNode.Field -> target.sources
            is ConfigNode.SubPage -> listOfNotNull(target.switchKey)
            is ConfigNode.Category -> emptyList()
        }
        keys.flatMap { DexFeatureKeys.queriesFor(it) }
            .distinct()
            .filter { queryId ->
                val pkg = DexScopes.packageOfQuery(queryId) ?: scopePkg ?: return@filter false
                !DexKitRepository.isQueryOk(pkg, queryId)
            }
    }

    BreezeOverlaySheet(
        onDismissRequest = onDismiss,
        modifier = modifier.statusBarsPadding(),
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        sheetMaxWidth = HelpSheetMaxWidth,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        val markdown = remember(target, failedDexQueries) {
            target.toHelpMarkdown(context, configTree, failedDexQueries)
        }
        val markdownState = rememberLazyMarkdownState(markdown)
        LazyMarkdownContent(
            content = markdown,
            style = BreezeMarkdownStyle.Default,
            state = markdownState,
            modifier = Modifier.fillMaxHeight(),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
        )
    }
}
