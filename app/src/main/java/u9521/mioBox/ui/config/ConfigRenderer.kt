package u9521.mioBox.ui.config

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import u9521.mioBox.config.deobfuscation.DexFeatureKeys
import u9521.mioBox.config.deobfuscation.DexScopes
import u9521.mioBox.config.model.ConfigNode
import u9521.mioBox.config.model.DisplayState
import u9521.mioBox.config.store.ConfigStore
import u9521.mioBox.config.tree.ConfigTree
import u9521.mioBox.foundation.dexkit.DexKitRepository
import u9521.mioBox.ui.component.breeze.list.BreezeVerticalScrollbar
import u9521.mioBox.ui.component.breeze.list.LocalSegmentedItemColors
import u9521.mioBox.ui.component.breeze.list.LocalSegmentedItemShapes
import u9521.mioBox.ui.component.breeze.list.RowAlphaEnterSpec
import u9521.mioBox.ui.component.breeze.list.RowAlphaExitSpec
import u9521.mioBox.ui.component.breeze.list.RowCornerSpec
import u9521.mioBox.ui.component.breeze.list.RowFoldCameraDistance
import u9521.mioBox.ui.component.breeze.list.RowFoldDegrees
import u9521.mioBox.ui.component.breeze.list.RowFoldEnterSpec
import u9521.mioBox.ui.component.breeze.list.RowFoldExitSpec
import u9521.mioBox.ui.component.breeze.list.RowFoldRise
import u9521.mioBox.ui.component.breeze.list.RowFoldScale
import u9521.mioBox.ui.component.breeze.list.RowSizeEnterSpec
import u9521.mioBox.ui.component.breeze.list.RowSizeExitSpec
import u9521.mioBox.ui.component.breeze.list.SegmentedNavItem
import u9521.mioBox.ui.config.widget.ConfigWidgetHost
import u9521.mioBox.ui.config.widget.HighlightSignal
import u9521.mioBox.ui.icons.MaterialSymbols
import u9521.mioBox.ui.util.onlyHorizontal
import kotlin.time.Duration.Companion.milliseconds
import androidx.compose.ui.util.lerp as lerpFloat

/** Opacity of a gated row in help mode, matching the disabled look it keeps. */
private const val DisabledRowAlpha = 0.38f

/**
 * Length of each leg of the help-mode crossfade.
 *
 * Both legs run the same duration on purpose: an unequal pair would let the outgoing row finish
 * before the incoming one is opaque, and the gap would show the page through the row's own
 * background — a blink, not a fade.
 */
private const val HelpFadeMillis = 165

/** One leg of a highlight pulse, in milliseconds. */
private const val HighlightPulseMillis = 260

/** Peak tint of a highlight pulse; a full primary fill would read as a selection. */
private const val HighlightTintAlpha = 0.35f

/** Peak tint of a category outer-background pulse. */
private const val CategoryHighlightAlpha = 0.22f

/** How many times a row flashes when a search result points at it. */
private const val HighlightPulses = 3

/** Let the page arrive before the list starts moving: the nav transition runs 500ms. */
private val HighlightJumpDelay = 550.milliseconds

/** Extra space above a heading-less group, matching a titled group's heading top padding. */
private val GroupGap = 16.dp
private val GroupTitleTopPadding = 16.dp

/** Halo around a highlighted category's title and cards, and its outer corner radius. */
private val CategoryHighlightHalo = 8.dp
private val CategoryHighlightCorner = 20.dp

/** Outer / inner corner radii of a segmented row, matching SegmentedListGroup. */
private val OuterCorner = 16.dp
private val InnerCorner = 4.dp

/** Node a search result navigated to. */
private val LocalHighlightedNodeKey = compositionLocalOf<String?> { null }

/** Current colour of the pulse, or the plain surface when no jump is running. */
private val LocalHighlightTint = compositionLocalOf<Color?> { null }

/** Current pulse amplitude (0..1) of a running search jump, handed to widgets via [HighlightSignal]. */
private val LocalHighlightFraction = compositionLocalOf { 0f }

/** Category a search result navigated to, when highlighting its outer container instead of a row. */
private val LocalHighlightedCategoryKey = compositionLocalOf<String?> { null }

/** Current outer-background colour for [LocalHighlightedCategoryKey], or null when idle. */
private val LocalCategoryHighlightColor = compositionLocalOf<Color?> { null }

/** Package name of the scope currently rendered, used to tint rows whose DexKit query failed. */
val LocalDexScopePackage = compositionLocalOf<String?> { null }

/** Trailing help affordance used while help mode is on. */
@Composable
internal fun InfoGlyph() {
    Icon(
        imageVector = MaterialSymbols.Filled.Rounded.Info,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** One rendered slot of a configuration list: a group heading or one leaf row. */
private sealed interface ConfigListEntry {
    val key: String

    /** Whether the slot draws at all; a hidden row is retained so it can fold shut / open. */
    val visible: Boolean

    /** Owning [ConfigNode.Category.key], or null for ungrouped top-level rows. */
    val categoryKey: String?

    data class Header(
        override val key: String,
        val title: String,
        override val visible: Boolean,
        /** Whether a SegmentedGap sits above this heading (it follows another visible entry). */
        val leadingGap: Boolean,
        override val categoryKey: String?,
        val isCategoryStart: Boolean = false,
        val isCategoryEnd: Boolean = false,
    ) : ConfigListEntry

    data class Row(
        override val key: String,
        val node: ConfigNode,
        override val visible: Boolean,
        /** Hidden by its display condition, but force-shown read-only because a search pointed here. */
        val revealed: Boolean,
        /** SHOW and interactive; DISABLED and HIDE are both non-interactive (HIDE only reachable via reveal). */
        val enabled: Boolean,
        /** First / last of the visible subset of its group; drives the animated 16dp outer corners. */
        val isFirstVisible: Boolean,
        val isLastVisible: Boolean,
        /** Whether a SegmentedGap sits above this row (it follows another visible entry). */
        val leadingGap: Boolean,
        /** Extra space above this row when it opens a heading-less group. */
        val topGap: Dp = 0.dp,
        override val categoryKey: String?,
        val isCategoryStart: Boolean = false,
        val isCategoryEnd: Boolean = false,
    ) : ConfigListEntry
}

/**
 * Flattens and renders the configuration tree into a single [LazyColumn] so group corners and
 * fold animations track the first and last visible rows of each section.
 *
 * Hidden rows (`DisplayState.HIDE`) remain as zero-height entries to fold smoothly using
 * `SegmentedMotion` specs.
 *
 * @param helpMode when true, rows stop editing and open [onOpenHelp] on tap.
 * @param highlightNodeKey node targeted by a search jump; hidden targets are revealed read-only.
 */
@Composable
fun ConfigRenderer(
    nodes: List<ConfigNode>,
    configTree: ConfigTree,
    store: ConfigStore,
    modifier: Modifier = Modifier,
    innerPadding: PaddingValues = PaddingValues(0.dp),
    listState: LazyListState = rememberLazyListState(),
    showScrollbar: Boolean = true,
    horizontalPadding: Dp = 16.dp,
    helpMode: Boolean = false,
    /** Node a search result pointed at; the list scrolls to it and pulses its row once. */
    highlightNodeKey: String? = null,
    /**
     * The page's top bar, so a search jump can collapse it first.
     *
     * A programmatic scroll does not travel through the nested-scroll connection the bar listens
     * on, so the bar would stay expanded and paint its translucent surface over the rows the jump
     * just scrolled underneath it. Collapsing first makes the bar opaque and shrinks the top inset
     * to the height the jump should actually clear.
     */
    topBarScrollBehavior: TopAppBarScrollBehavior? = null,
    headerContent: (@Composable () -> Unit)? = null,
    onOpenSubPage: (String) -> Unit,
    onOpenHelp: (ConfigNode) -> Unit = {},
) {
    val context = LocalContext.current
    // Editing state belongs to the list, not to the page: the dialog edits one row of whatever list
    // is on screen, and a page that owned it would have to know which row types are inputs.
    var inputRequest by remember { mutableStateOf<ConfigInputRequest?>(null) }
    var rangeRequest by remember { mutableStateOf<ConfigRangeInputRequest?>(null) }
    // A search jump that landed on a hidden node reveals that one row until the user leaves the page
    // (or the node's condition flips to SHOW, at which point it is an ordinary row again).
    val revealedKey: String? = highlightNodeKey?.let { key ->
        if (configTree.resolveDisplayState(key) == DisplayState.HIDE) key else null
    }
    // Rebuilt on every composition on purpose: display states read store-backed snapshot state, so
    // caching the list in remember would freeze the folded rows at their first value.
    val entries = buildList {
        // Emission state shared across the recursive walk, tracked over VISIBLE content only so a
        // group made purely of hidden rows does not steal the next group's top gap.
        var anyVisibleEmitted = false
        var lastVisibleWasRow = false

        fun isRowVisible(node: ConfigNode): Boolean =
            configTree.resolveDisplayState(node.key) != DisplayState.HIDE || node.key == revealedKey

        fun subtreeHasVisible(node: ConfigNode): Boolean = when (node) {
            is ConfigNode.Category -> node.children.any { subtreeHasVisible(it) }
            else -> isRowVisible(node)
        }

        fun addHeader(key: String, title: String, visible: Boolean) {
            add(
                ConfigListEntry.Header(
                    key = "heading:$key",
                    title = title,
                    visible = visible,
                    leadingGap = visible && anyVisibleEmitted,
                    categoryKey = key,
                ),
            )
            if (visible) {
                anyVisibleEmitted = true
                lastVisibleWasRow = false
            }
        }

        fun addGroup(rows: List<ConfigNode>, categoryKey: String?) {
            if (rows.isEmpty()) return
            val vis = rows.map { isRowVisible(it) }
            val firstVisible = vis.indexOfFirst { it }
            val lastVisible = vis.indexOfLast { it }
            val preAny = anyVisibleEmitted
            val preLastWasRow = lastVisibleWasRow
            rows.forEachIndexed { index, child ->
                val state = configTree.resolveDisplayState(child.key)
                val visible = vis[index]
                add(
                    ConfigListEntry.Row(
                        key = child.key,
                        node = child,
                        visible = visible,
                        revealed = child.key == revealedKey && state == DisplayState.HIDE,
                        enabled = state == DisplayState.SHOW,
                        isFirstVisible = visible && index == firstVisible,
                        isLastVisible = visible && index == lastVisible,
                        leadingGap = visible && anyVisibleEmitted,
                        // First visible row of a heading-less group keeps its 16dp separation, unless
                        // it directly follows a heading (the heading already spaced it).
                        topGap = if (index == firstVisible && (!preAny || preLastWasRow)) GroupGap else 0.dp,
                        categoryKey = categoryKey,
                    ),
                )
                if (visible) {
                    anyVisibleEmitted = true
                    lastVisibleWasRow = true
                }
            }
        }

        // Recursively flatten one container into headings and segments. Consecutive leaves become one
        // implicit group (a sub page's own children, which the DSL leaves unwrapped), and a nested
        // category contributes its heading followed by its own flattened children.
        fun flattenContainer(container: List<ConfigNode>, categoryKey: String? = null) {
            val loose = mutableListOf<ConfigNode>()
            fun flush() {
                if (loose.isEmpty()) return
                addGroup(loose.toList(), categoryKey)
                loose.clear()
            }
            container.forEach { node ->
                when (node) {
                    is ConfigNode.Category -> {
                        flush()
                        val title = node.name.resolve(context)
                        if (title.isNotBlank()) addHeader(node.key, title, subtreeHasVisible(node))
                        flattenContainer(node.children, categoryKey = node.key)
                    }

                    else -> loose += node
                }
            }
            flush()
        }

        flattenContainer(nodes)
    }.markCategoryEdges()

    // Hoisted above LazyColumn so rows leaving the viewport do not reset or replay the pulse.
    val pulse = remember { Animatable(0f) }

    LaunchedEffect(highlightNodeKey) {
        val target = highlightNodeKey ?: return@LaunchedEffect
        val headerOffset = if (headerContent != null) 1 else 0
        val entryIndex = entries.indexOfFirst { it.key == target }
            .takeIf { it >= 0 }
            ?: entries.indexOfFirst { it.visible && it.categoryKey == target }
                .takeIf { it >= 0 }
            ?: entries.indexOfFirst { it.categoryKey == target }
        if (entryIndex < 0) return@LaunchedEffect
        val index = entryIndex + headerOffset

        pulse.snapTo(0f)

        // Let the push transition finish first, so the page is already in place when the list starts
        // travelling. Scrolling while the page is still sliding reads as the list jumping under a
        // moving frame instead of the page opening onto the row.
        delay(HighlightJumpDelay)

        // Collapse the bar before aiming: a programmatic scroll never travels through the nested
        // scroll connection the bar listens on, so an expanded bar would stay expanded and leave the
        // target row under its title.
        topBarScrollBehavior?.let { behavior ->
            behavior.state.heightOffset = behavior.state.heightOffsetLimit
        }
        // One frame for the bar to settle on its collapsed offset, one for the list to observe the
        // shrunken content inset. Also covers the first composition, where nothing is measured yet.
        snapshotFlow { listState.layoutInfo.beforeContentPadding }.first { it >= 0 }
        withFrameNanos { }
        withFrameNanos { }

        // Animate scroll so the user sees where the target row sits on the page.
        listState.animateScrollToItem(index)

        repeat(HighlightPulses) {
            pulse.animateTo(1f, tween(HighlightPulseMillis, easing = LinearEasing))
            pulse.animateTo(0f, tween(HighlightPulseMillis, easing = LinearEasing))
        }
    }

    val isCategoryHighlight = highlightNodeKey != null &&
        entries.none { it.key == highlightNodeKey } &&
        entries.any { it.categoryKey == highlightNodeKey }
    val scheme = MaterialTheme.colorScheme
    // null rather than the resting surface colour on purpose: a row that resolves its own colours
    // gets Material3's default disabled tone, and handing it an explicit surfaceBright would make
    // the one disabled row that used to be highlighted permanently lighter than its neighbours.
    val tint = if (!isCategoryHighlight && pulse.value > 0f) {
        lerp(scheme.surfaceBright, scheme.primary, pulse.value * HighlightTintAlpha)
    } else {
        null
    }
    val categoryTint = if (isCategoryHighlight && pulse.value > 0f) {
        scheme.primary.copy(alpha = pulse.value * CategoryHighlightAlpha)
    } else {
        null
    }
    CompositionLocalProvider(
        // Owned here, not by the page: the tint is a property of the list's own row decoration, and
        // a page-supplied local would let a caller highlight a key this list never renders.
        LocalHighlightedNodeKey provides if (isCategoryHighlight) null else highlightNodeKey,
        LocalHighlightTint provides tint,
        LocalHighlightFraction provides if (isCategoryHighlight) 0f else pulse.value,
        LocalHighlightedCategoryKey provides if (isCategoryHighlight) highlightNodeKey else null,
        LocalCategoryHighlightColor provides categoryTint,
    ) {
        Box(modifier = modifier.fillMaxSize()) {
            // Horizontal padding moves into each item so a category highlight can draw an outer halo
            // outside the 16dp card margins without clipping.
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding.onlyHorizontal()),
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding(),
                    bottom = innerPadding.calculateBottomPadding() + 16.dp,
                ),
            ) {
                if (headerContent != null) {
                    item(key = "header_content", contentType = "banner") {
                        Box(modifier = Modifier.padding(horizontal = horizontalPadding)) {
                            headerContent()
                        }
                    }
                }
                items(
                    items = entries, key = { it.key },
                    contentType = { entry ->
                        when (entry) {
                            is ConfigListEntry.Header -> "header"
                            is ConfigListEntry.Row -> entry.node::class.simpleName.orEmpty()
                        }
                    },
                ) { entry ->
                    when (entry) {
                        is ConfigListEntry.Header -> HeaderHost(entry, horizontalPadding)
                        is ConfigListEntry.Row -> RowHost(
                            entry = entry,
                            horizontalPadding = horizontalPadding,
                            store = store,
                            helpMode = helpMode,
                            onOpenSubPage = onOpenSubPage,
                            onOpenHelp = onOpenHelp,
                            onEdit = { request -> inputRequest = request },
                            onRangeEdit = { request -> rangeRequest = request },
                        )
                    }
                }
            }

            if (showScrollbar) {
                BreezeVerticalScrollbar(
                    listState = listState,
                    topBarScrollBehavior = topBarScrollBehavior,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .padding(
                            top = innerPadding.calculateTopPadding(),
                            bottom = innerPadding.calculateBottomPadding(),
                        ),
                )
            }

            ConfigInputSheet(
                request = inputRequest,
                onDismiss = { inputRequest = null },
            )

            ConfigRangeInputSheet(
                request = rangeRequest,
                onDismiss = { rangeRequest = null },
            )
        }
    }
}

private fun List<ConfigListEntry>.markCategoryEdges(): List<ConfigListEntry> {
    val firstByCategory = HashMap<String, Int>()
    val lastByCategory = HashMap<String, Int>()
    forEachIndexed { index, entry ->
        val catKey = entry.categoryKey ?: return@forEachIndexed
        if (!entry.visible) return@forEachIndexed
        firstByCategory.putIfAbsent(catKey, index)
        lastByCategory[catKey] = index
    }
    if (firstByCategory.isEmpty()) return this
    return mapIndexed { index, entry ->
        val catKey = entry.categoryKey ?: return@mapIndexed entry
        if (!entry.visible) return@mapIndexed entry
        val isStart = firstByCategory[catKey] == index
        val isEnd = lastByCategory[catKey] == index
        when (entry) {
            is ConfigListEntry.Header -> entry.copy(isCategoryStart = isStart, isCategoryEnd = isEnd)
            is ConfigListEntry.Row -> entry.copy(isCategoryStart = isStart, isCategoryEnd = isEnd)
        }
    }
}

@Composable
private fun categoryHighlightColor(categoryKey: String?): Color? {
    if (categoryKey == null || LocalHighlightedCategoryKey.current != categoryKey) return null
    return LocalCategoryHighlightColor.current
}

/**
 * Paints a continuous outer-background highlight across an item wrapper without shifting layout.
 * Joined category edges stay flush (0dp corners, 0dp top/bottom gap) so adjacent items form one card.
 */
private fun Modifier.drawCategoryHighlight(
    color: Color?,
    horizontalInset: Dp,
    topInset: Dp,
    bottomBleed: Dp,
    roundTop: Boolean,
    roundBottom: Boolean,
): Modifier {
    if (color == null) return this
    return drawBehind {
        if (size.height <= 0f) return@drawBehind
        val hInsetPx = horizontalInset.toPx()
        val topPx = topInset.toPx()
        val bottomPx = size.height + bottomBleed.toPx()
        val left = hInsetPx
        val right = size.width - hInsetPx
        if (right <= left || bottomPx <= topPx) return@drawBehind
        val topRadius = if (roundTop) CornerRadius(CategoryHighlightCorner.toPx()) else CornerRadius.Zero
        val bottomRadius = if (roundBottom) CornerRadius(CategoryHighlightCorner.toPx()) else CornerRadius.Zero
        drawOutline(
            outline = Outline.Rounded(
                RoundRect(
                    left = left,
                    top = topPx,
                    right = right,
                    bottom = bottomPx,
                    topLeftCornerRadius = topRadius,
                    topRightCornerRadius = topRadius,
                    bottomRightCornerRadius = bottomRadius,
                    bottomLeftCornerRadius = bottomRadius,
                ),
            ),
            color = color,
        )
    }
}

/** A group heading that folds in / out with its rows when the group empties or refills. */
@Composable
private fun HeaderHost(
    entry: ConfigListEntry.Header,
    horizontalPadding: Dp,
) {
    val leadingGap = if (entry.leadingGap) ListItemDefaults.SegmentedGap else 0.dp
    val highlightColor = if (entry.visible) categoryHighlightColor(entry.categoryKey) else null

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .drawCategoryHighlight(
                color = highlightColor,
                horizontalInset = (horizontalPadding - CategoryHighlightHalo).coerceAtLeast(0.dp),
                topInset = leadingGap + GroupTitleTopPadding - CategoryHighlightHalo,
                bottomBleed = if (entry.isCategoryEnd) CategoryHighlightHalo else 0.dp,
                roundTop = entry.isCategoryStart,
                roundBottom = entry.isCategoryEnd,
            ),
    ) {
        AnimatedVisibility(
            visible = entry.visible,
            enter = expandVertically(RowSizeEnterSpec, expandFrom = Alignment.Top) +
                fadeIn(RowAlphaEnterSpec),
            exit = shrinkVertically(RowSizeExitSpec, shrinkTowards = Alignment.Top) +
                fadeOut(RowAlphaExitSpec),
        ) {
            // The gap lives inside the animated content so it folds away with the heading instead of
            // leaving a stray SegmentedGap behind (same reason the row gap is applied inside RowHost).
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPadding)
                    .padding(top = leadingGap),
            ) {
                GroupTitle(entry.title)
            }
        }
    }
}

@Composable
private fun GroupTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmallEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = GroupTitleTopPadding, bottom = 8.dp),
    )
}

/** One row: 3D fold on show/hide, animated corners, and the help / reveal crossfade. */
@Composable
private fun RowHost(
    entry: ConfigListEntry.Row,
    horizontalPadding: Dp,
    store: ConfigStore,
    helpMode: Boolean,
    onOpenSubPage: (String) -> Unit,
    onOpenHelp: (ConfigNode) -> Unit,
    onEdit: (ConfigInputRequest) -> Unit,
    onRangeEdit: (ConfigRangeInputRequest) -> Unit,
) {
    val rowTopPadding = entry.topGap +
        if (entry.leadingGap) ListItemDefaults.SegmentedGap else 0.dp
    val highlightColor = if (entry.visible) categoryHighlightColor(entry.categoryKey) else null

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .drawCategoryHighlight(
                color = highlightColor,
                horizontalInset = (horizontalPadding - CategoryHighlightHalo).coerceAtLeast(0.dp),
                topInset = if (entry.isCategoryStart) {
                    (rowTopPadding - CategoryHighlightHalo).coerceAtLeast(0.dp)
                } else {
                    0.dp
                },
                bottomBleed = if (entry.isCategoryEnd) CategoryHighlightHalo else 0.dp,
                roundTop = entry.isCategoryStart,
                roundBottom = entry.isCategoryEnd,
            ),
    ) {
        AnimatedVisibility(
            visible = entry.visible,
            enter = expandVertically(RowSizeEnterSpec, expandFrom = Alignment.Top) +
                fadeIn(RowAlphaEnterSpec),
            exit = shrinkVertically(RowSizeExitSpec, shrinkTowards = Alignment.Top) +
                fadeOut(RowAlphaExitSpec),
        ) {
            // Freeze edge flags while exiting so outer corners do not sharpen mid-fold.
            val exiting = transition.targetState == EnterExitState.PostExit
            val frozenFirst = remember { mutableStateOf(entry.isFirstVisible) }
            val frozenLast = remember { mutableStateOf(entry.isLastVisible) }
            SideEffect {
                if (!exiting) {
                    frozenFirst.value = entry.isFirstVisible
                    frozenLast.value = entry.isLastVisible
                }
            }
            val first = if (exiting) frozenFirst.value else entry.isFirstVisible
            val last = if (exiting) frozenLast.value else entry.isLastVisible

            // The row components read their radii from composition locals, so the host owns the whole
            // per-position decoration here instead of every row type taking a shapes parameter.
            val shapes = animatedRowShapes(first, last)
            val scopePkg = LocalDexScopePackage.current
            val depFail = (entry.node as? ConfigNode.Field)?.let { f ->
                f.sources.any { s ->
                    DexFeatureKeys.queriesFor(s).any { q ->
                        val pkg = DexScopes.packageOfQuery(q) ?: scopePkg ?: return@any false
                        !DexKitRepository.isQueryOk(pkg, q)
                    }
                }
            } == true
            val colors = if (depFail) {
                ListItemDefaults.segmentedColors(
                    containerColor = MaterialTheme.colorScheme.surfaceBright,
                    contentColor = MaterialTheme.colorScheme.error,
                    leadingContentColor = MaterialTheme.colorScheme.error,
                    trailingContentColor = MaterialTheme.colorScheme.error,
                    supportingContentColor = MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
                )
            } else rowColors(entry.key)

            // 1f = flat, 0f = folded; same fold language as SegmentedRowHost.
            val fold by transition.animateFloat(
                transitionSpec = {
                    if (targetState == EnterExitState.Visible) RowFoldEnterSpec else RowFoldExitSpec
                },
            ) { state -> if (state == EnterExitState.Visible) 1f else 0f }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        rotationX = RowFoldDegrees * (1f - fold)
                        scaleX = lerpFloat(RowFoldScale, 1f, fold)
                        scaleY = lerpFloat(RowFoldScale, 1f, fold)
                        translationY = -RowFoldRise.toPx() * (1f - fold)
                        cameraDistance = RowFoldCameraDistance
                        transformOrigin = TransformOrigin(0.5f, 0f)
                    }
                    .padding(horizontal = horizontalPadding)
                    .padding(
                        // LazyColumn runs with no vertical arrangement; the inter-row SegmentedGap is
                        // carried by each row's own content so a folded row takes its gap with it.
                        top = rowTopPadding,
                    ),
            ) {
                CompositionLocalProvider(
                    LocalSegmentedItemShapes provides shapes,
                    LocalSegmentedItemColors provides colors,
                ) {
                    // Crossfade per row rather than once around the whole list: the list itself must not be
                    // rebuilt, or the scroll position would start over, and fading the page as one block
                    // would drag the headings and the scrollbar along with it. A revealed hidden row uses
                    // the help styling too, so the same crossfade carries it in and out of read-only.
                    Crossfade(
                        targetState = helpMode || entry.revealed,
                        animationSpec = tween(HelpFadeMillis, easing = LinearEasing),
                        label = "config_row_help_fade",
                    ) { help ->
                        RowContent(entry, store, help, shapes, onOpenSubPage, onOpenHelp, onEdit, onRangeEdit)
                    }
                }
            }
        }
    }
}

/** Segmented shapes whose top/bottom radius animates as a row becomes/stops being the group edge. */
@Composable
private fun animatedRowShapes(isFirst: Boolean, isLast: Boolean): ListItemShapes {
    val top by animateDpAsState(
        targetValue = if (isFirst) OuterCorner else InnerCorner,
        animationSpec = RowCornerSpec,
        label = "configRowTopCorner",
    )
    val bottom by animateDpAsState(
        targetValue = if (isLast) OuterCorner else InnerCorner,
        animationSpec = RowCornerSpec,
        label = "configRowBottomCorner",
    )
    val shape = RoundedCornerShape(
        topStart = top,
        topEnd = top,
        bottomStart = bottom,
        bottomEnd = bottom,
    )
    // Every interaction state must keep the row's own animated corners; the default expressive
    // pressed/focused shapes are fully rounded and would break the segment.
    return ListItemDefaults.shapes(shape = shape).copy(
        selectedShape = shape,
        pressedShape = shape,
        focusedShape = shape,
        hoveredShape = shape,
        draggedShape = shape,
    )
}

/**
 * Surface colour of a row, tinted while [LocalHighlightTint] says the jump is on it.
 *
 * The animation is owned by [ConfigRenderer], not here: a row that scrolls out of the viewport is
 * disposed, and a per-row animation would start over every time the row came back.
 *
 * The tint also paints [ListItemColors.disabledContainerColor]. A search hit can land on a gated
 * row — that is exactly the row a user searches for when they cannot find why it is off — and
 * ListItem resolves the container colour through disabledContainerColor whenever it is disabled, so
 * tinting only the enabled slots would leave every gated hit flashing invisibly.
 */
@Composable
private fun rowColors(nodeKey: String): ListItemColors {
    val surface = ListItemDefaults.segmentedColors(
        containerColor = MaterialTheme.colorScheme.surfaceBright,
    )
    if (LocalHighlightedNodeKey.current != nodeKey) return surface
    val tint = LocalHighlightTint.current ?: return surface
    return ListItemDefaults.segmentedColors(
        containerColor = tint,
        selectedContainerColor = tint,
        draggedContainerColor = tint,
        disabledContainerColor = tint,
    )
}

@Composable
private fun RowContent(
    entry: ConfigListEntry.Row,
    store: ConfigStore,
    help: Boolean,
    shapes: ListItemShapes,
    onOpenSubPage: (String) -> Unit,
    onOpenHelp: (ConfigNode) -> Unit,
    onEdit: (ConfigInputRequest) -> Unit,
    onRangeEdit: (ConfigRangeInputRequest) -> Unit,
) {
    val context = LocalContext.current
    val title = entry.node.name.resolve(context)
    val summary = entry.node.summary?.resolve(context)

    if (help) {
        // Deliberately ignores entry.enabled for the tap: a gated or hidden row is the one a user
        // cannot operate, so it is the one whose explanation they most need. The row stays dimmed
        // (a revealed hidden row is not enabled either), and a tap opens its help sheet.
        SegmentedNavItem(
            title = title,
            summary = summary,
            trailing = { InfoGlyph() },
            onClick = { onOpenHelp(entry.node) },
            modifier = if (entry.enabled) Modifier else Modifier.alpha(DisabledRowAlpha),
        )
        return
    }

    when (val node = entry.node) {
        is ConfigNode.SubPage -> SegmentedNavItem(
            title = title,
            summary = summary,
            enabled = entry.enabled,
            trailing = {},
            onClick = { onOpenSubPage(node.key) },
        )

        // Every data leaf renders through the widget registry, keyed by its type-safe WidgetTag. The
        // built-ins and any custom widget implement the same contract; the host passes the locked
        // shapes, colors and the search-jump highlight signal.
        is ConfigNode.Field -> ConfigWidgetHost(
            node = node,
            title = title,
            summary = summary,
            enabled = entry.enabled,
            shapes = shapes,
            highlight = if (LocalHighlightedNodeKey.current == node.key) {
                HighlightSignal(LocalHighlightFraction.current)
            } else {
                HighlightSignal(0f)
            },
            store = store,
            onRequestEdit = onEdit,
            onRequestRangeEdit = onRangeEdit,
            onOpenHelp = onOpenHelp,
        )

        is ConfigNode.Category -> Unit
    }
}

/**
 * Row showing a node's current value, editable when [onEdit] is supplied.
 *
 * A 72dp segmented row cannot host a caret without either turning into a text field or growing
 * taller than its neighbours, so an editable row invites a tap and hands the whole edit to
 * [ConfigInputSheet]. Rows without [onEdit] stay read-only: their node type has no editor yet.
 */
@Composable
internal fun ValueRow(
    value: String,
    title: String,
    summary: String?,
    enabled: Boolean,
    shapes: ListItemShapes,
    onEdit: (() -> Unit)? = null,
) {
    val colors = LocalSegmentedItemColors.current ?: ListItemDefaults.segmentedColors(
        containerColor = MaterialTheme.colorScheme.surfaceBright,
    )
    val supporting: (@Composable () -> Unit)? = summary?.let { text ->
        { Text(text, maxLines = MaxSummaryLines, overflow = TextOverflow.Ellipsis) }
    }
    // An editable row shows its value in the primary colour, the same affordance the dropdown row
    // uses for its selection, so "this one opens something" is visible before the first tap.
    val trailing: (@Composable () -> Unit)? = when {
        value.isEmpty() -> null
        onEdit != null -> {
            {
                Text(
                    text = value,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    // Same size as the summary/supporting text: the trailing slot's own token is
                    // smaller than supportingContent's, which read as a cramped value next to it.
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = TrailingValueMaxWidth),
                )
            }
        }

        else -> {
            {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = TrailingValueMaxWidth),
                )
            }
        }
    }
    if (onEdit == null) {
        SegmentedListItem(
            shapes = shapes,
            // Must read the host-supplied colors, or this row type would be the one place a
            // highlight or a future per-position tint silently fails to apply.
            colors = colors,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.defaultMinSize(minHeight = RowHeight),
            enabled = enabled,
            supportingContent = supporting,
            trailingContent = trailing,
        ) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else {
        SegmentedListItem(
            onClick = onEdit,
            shapes = shapes,
            colors = colors,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.defaultMinSize(minHeight = RowHeight),
            enabled = enabled,
            supportingContent = supporting,
            trailingContent = trailing,
        ) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Minimum height every leaf row settles on; matches the min height the list components use. */
private val RowHeight = 72.dp

/** Max summary lines before ellipsis; System Update's "Default\n…" needs two lines. */
private const val MaxSummaryLines = 3

/** Caps trailing value width so long values do not crowd out the title. */
private val TrailingValueMaxWidth = 160.dp
