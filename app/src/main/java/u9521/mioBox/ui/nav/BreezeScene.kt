package u9521.mioBox.ui.nav

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import u9521.mioBox.ui.animation.IosPageEasing
import u9521.mioBox.ui.util.LocalPaneSlot
import u9521.mioBox.ui.util.LocalSplitRatio
import u9521.mioBox.ui.util.LocalSplitRatioSource
import u9521.mioBox.ui.util.PaneSlot
import u9521.mioBox.ui.util.isRailNavbar
import u9521.mioBox.ui.util.rememberSingleSplitRatioSource
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** How long a page takes to travel one slot along the strip. */
private const val SPLIT_PAGE_DURATION = 400

/** How long the column seam takes to open or close; slightly shorter so the columns settle first. */
private const val SPLIT_SEAM_DURATION = 340

/**
 * How long a page takes to slide in over the page it replaces. Shortest of the three: it never
 * travels past its own column, so the full duration would read as a pause rather than a slide.
 */
private const val SPLIT_COVER_DURATION = 320

/** Portion of a cover travel the shadow holds at full strength, before fading out as the page lands. */
private const val SHADOW_FADE_FROM = 4f

private enum class StripGestureChannel {
    Cursor,
    Seam,
}

private class StripVelocities {
    var cursor: Float = 0f
    var seam: Float = 0f
}

/**
 * Shows the trailing run of pairable entries as one strip of pages under a moving viewport.
 *
 * The whole run lives in [entries] and [key] is its oldest entry, so drilling deeper never leaves
 * the scene: the pages slide inside one composition instead of the scene transition animating, and
 * only the pages around the viewport are composed at a time.
 */
internal class BreezeListDetailScene<T : Any>(
    override val key: Any,
    override val previousEntries: List<NavEntry<T>>,
    override val metadata: Map<String, Any>,
    /** Every entry this scene owns, oldest first. */
    override val entries: List<NavEntry<T>>,
    val onBack: () -> Unit,
) : Scene<T> {

    override val content: @Composable () -> Unit = {
        val fallbackSource = rememberSingleSplitRatioSource()
        val source = LocalSplitRatioSource.current ?: fallbackSource
        val stack = entries.deduped()
        val startEntry = stack.getOrNull(stack.lastIndex - 1) ?: stack.first()
        // Read per pair, and only here: the ratio must not take part in the scene identity, or
        // the outer nav host would rebuild the scene instead of resizing the columns.
        val ratio = source.ratioFor(startEntry.contentKey, stack.last().contentKey)

        val effectiveOnBack = LocalNavBackCallback.current ?: onBack
        CompositionLocalProvider(LocalSplitRatio provides ratio) {
            BreezeStripLayout(
                modifier = Modifier.fillMaxSize(),
                entries = stack,
                ratio = ratio,
                onBack = effectiveOnBack,
            )
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || this::class != other::class) return false

        other as BreezeListDetailScene<*>

        return key == other.key &&
            entries == other.entries &&
            previousEntries == other.previousEntries
    }

    override fun hashCode(): Int {
        var result = key.hashCode()
        result = 31 * result + entries.hashCode()
        result = 31 * result + previousEntries.hashCode()
        return result
    }
}

/**
 * Builds a [BreezeListDetailScene] for the trailing run of pairable entries.
 *
 * A lone pane host is taken over too and rendered as one full-width page, which keeps its key - and
 * the composition - alive across `[List] <-> [List | Detail]`; leaving that to
 * `SinglePaneSceneStrategy` would change the scene class and turn the split into a scene transition.
 */
@Composable
fun <T : Any> rememberBreezeListDetailSceneStrategy(): SceneStrategy<T> {
    val useRail = isRailNavbar()
    return remember(useRail) { BreezeListDetailSceneStrategy(useRail) }
}

class BreezeListDetailSceneStrategy<T : Any>(
    private val useRail: Boolean,
) : SceneStrategy<T> {

    override fun SceneStrategyScope<T>.calculateScene(entries: List<NavEntry<T>>): Scene<T>? {
        if (!useRail) return null
        val last = entries.lastOrNull() ?: return null
        if (!last.metadata.containsKey(PANE_MARKERS_KEY)) return null

        // Walk back over the pairs that really do pair. A marked entry that does not pair with its
        // predecessor starts a new run and must not be swallowed into this scene.
        var runStart = entries.lastIndex
        while (runStart > 0 && canPair(entries[runStart - 1], entries[runStart])) {
            runStart--
        }

        return BreezeListDetailScene(
            key = entries[runStart].contentKey,
            // One back press must pop one entry, so the scene always leaves exactly the top entry
            // behind.
            previousEntries = entries.dropLast(1),
            metadata = last.metadata,
            entries = entries.subList(runStart, entries.size).toList(),
            onBack = onBack,
        )
    }

    private fun canPair(start: NavEntry<T>, end: NavEntry<T>): Boolean {
        if (start.contentKey == end.contentKey) return false
        val startMarkers = start.metadata[PANE_MARKERS_KEY] as? PaneMarkers ?: return false
        val endMarkers = end.metadata[PANE_MARKERS_KEY] as? PaneMarkers ?: return false
        return startMarkers.hostGroups.any { it in endMarkers.detailGroups }
    }
}

/** One page of the strip, its column index, and whether it is sliding over the page it replaced. */
private class StripPage<T : Any>(
    val entry: NavEntry<T>,
    val index: Int,
    val covering: Boolean,
)

/**
 * One horizontal strip of pages with a camera cursor, drawn as a viewport over it.
 *
 * Page `i` sits at offset `i - cursor`: offset 0 is the start column, offset 1 the end column, and
 * only `[-1, 2]` can still show a pixel. Moving the cursor is all a push or a pop needs, and because
 * the column edge is exactly where offset 1 starts, adjacent pages share an edge at every fractional
 * cursor position - the seam cannot crack whatever the columns measure.
 *
 * Each [NavEntry.contentKey] must be composed exactly once: a duplicate collides in
 * `SaveableStateHolder` and crashes the app.
 */
@Composable
private fun <T : Any> BreezeStripLayout(
    modifier: Modifier = Modifier,
    entries: List<NavEntry<T>>,
    ratio: MutableFloatState,
    onBack: () -> Unit,
) {
    // Two back-to-back navigations to the same target leave the same content key in the stack
    // twice; collapse duplicates before composition so SaveableStateHolder never sees two copies.
    val stack = entries.deduped()

    // Pages on the strip. Equal to [stack], plus up to two extras: a popped page kept until it has
    // slid out, and the page a new top is currently sliding over.
    var pages by remember { mutableStateOf(stack) }
    // Content key of the page sliding over the one it replaced, or null when nothing is covering.
    var coveringKey by remember { mutableStateOf<Any?>(null) }
    // Incremented when the strip must snap in one frame (tab switch), read per channel independently.
    var snapVersion by remember { mutableIntStateOf(0) }
    val seen = remember { SeenEntries<T>() }
    val root = stack.first().pageIdentity()

    val targetCursor = (stack.size - 2).coerceAtLeast(0).toFloat()
    val targetSeam = if (stack.size >= 2) 1f else 0f
    val currentTargetCursor by rememberUpdatedState(targetCursor)
    val currentTargetSeam by rememberUpdatedState(targetSeam)

    val cursor = remember { Animatable(targetCursor) }
    val seam = remember { Animatable(targetSeam) }
    // Keyed on the page it covers, so every replacement starts from zero on its own first frame.
    val cover = remember(coveringKey) { Animatable(0f) }
    val velocities = remember { StripVelocities() }

    val isSceneActive = LocalNavSceneActive.current
    val controller = rememberPredictiveBackController(
        enabled = isSceneActive && stack.size >= 2,
        selectTarget = {
            if (stack.size < 2) {
                null
            } else if (stack.size >= 3) {
                PredictiveBackTarget(
                    key = StripGestureChannel.Cursor,
                    animatable = cursor,
                    targetValue = { currentTargetCursor },
                    clampValue = { it.coerceAtLeast(0f) },
                    onVelocity = { velocities.cursor = it },
                )
            } else {
                PredictiveBackTarget(
                    key = StripGestureChannel.Seam,
                    animatable = seam,
                    targetValue = { currentTargetSeam },
                    clampValue = { it.coerceIn(0f, 1f) },
                    onVelocity = { velocities.seam = it },
                )
            }
        },
        onBack = onBack,
    )

    if (seen.entries != stack) {
        val known = seen.entries
        val knownRoot = seen.root
        seen.entries = stack
        seen.root = root
        if (known != null) {
            val knownKeys = known.map { it.contentKey }
            val newKeys = stack.map { it.contentKey }
            if ((knownRoot != root || knownKeys != newKeys) && controller.isGestureActive) {
                controller.abort()
            }
            when {
                // A different tab now sits at the bottom: snap all channels in one frame.
                knownRoot != root -> {
                    pages = stack
                    coveringKey = null
                    snapVersion += 1
                }

                // Same content keys (entry instance or metadata refresh): refresh active entries
                // without dropping any exiting or covered tail pages.
                knownKeys == newKeys -> if (pages != stack) {
                    if (coveringKey == null && pages.size == stack.size) {
                        pages = stack
                    } else {
                        val refreshed = stack.associateBy { it.contentKey }
                        val updated = pages.map { refreshed[it.contentKey] ?: it }
                        if (updated != pages) pages = updated
                    }
                }

                // Replace: same depth, same prefix, one new top page covering the visible top.
                stack.size == known.size && stack.size >= 2 &&
                    knownKeys.dropLast(1) == newKeys.dropLast(1) ->
                    if (known.last().contentKey != stack.last().contentKey) {
                        pages = known + stack.last()
                        coveringKey = stack.last().contentKey
                    }

                // Pop: keep the covering page intact if a cover animation was mid-flight so the
                // covered page underneath never flashes in during the exit slide.
                stack.size < known.size && knownKeys.take(stack.size) == newKeys -> Unit

                // Push past a covering page promotes the logical stack plus new entries.
                stack.size > known.size && newKeys.take(known.size) == knownKeys -> {
                    pages = known + stack.drop(known.size)
                    coveringKey = null
                }

                else -> {
                    pages = stack
                    coveringKey = null
                }
            }
        }
    }

    val isCursorGesturing = controller.activeTargetKey == StripGestureChannel.Cursor
    val isSeamGesturing = controller.activeTargetKey == StripGestureChannel.Seam

    var lastCursorSnap by remember { mutableIntStateOf(0) }
    var lastSeamSnap by remember { mutableIntStateOf(0) }
    var lastCoverSnap by remember { mutableIntStateOf(0) }

    LaunchedEffect(targetCursor, snapVersion, isCursorGesturing) {
        if (lastCursorSnap != snapVersion) {
            lastCursorSnap = snapVersion
            cursor.snapTo(targetCursor)
            velocities.cursor = 0f
            return@LaunchedEffect
        }
        if (isCursorGesturing) return@LaunchedEffect

        val velocity = velocities.cursor.takeIf { it != 0f } ?: cursor.velocity
        velocities.cursor = 0f
        animateDepthSettle(
            animatable = cursor,
            target = targetCursor,
            rawVelocity = velocity,
            fullDurationMs = SPLIT_PAGE_DURATION,
        )
    }

    LaunchedEffect(targetSeam, snapVersion, isSeamGesturing) {
        if (lastSeamSnap != snapVersion) {
            lastSeamSnap = snapVersion
            seam.snapTo(targetSeam)
            velocities.seam = 0f
            return@LaunchedEffect
        }
        if (isSeamGesturing) return@LaunchedEffect

        val velocity = velocities.seam.takeIf { it != 0f } ?: seam.velocity
        velocities.seam = 0f
        animateDepthSettle(
            animatable = seam,
            target = targetSeam,
            rawVelocity = velocity,
            fullDurationMs = SPLIT_SEAM_DURATION,
        )
    }

    LaunchedEffect(coveringKey, snapVersion) {
        if (lastCoverSnap != snapVersion) {
            lastCoverSnap = snapVersion
            cover.snapTo(0f)
            return@LaunchedEffect
        }
        if (coveringKey != null) {
            cover.animateTo(
                targetValue = 1f,
                animationSpec = tween(SPLIT_COVER_DURATION, easing = IosPageEasing),
            )
        }
    }

    // Trim extra popped/covered pages only after all three independent channels have settled.
    val stackKeys = remember(stack) { stack.map { it.contentKey } }
    LaunchedEffect(stackKeys, root, controller) {
        snapshotFlow {
            if (controller.isGestureActive) return@snapshotFlow false
            if (cursor.isRunning || seam.isRunning || cover.isRunning) return@snapshotFlow false
            val cursorSettled = abs(cursor.value - currentTargetCursor) < 1e-4f
            val seamSettled = abs(seam.value - currentTargetSeam) < 1e-4f
            val coverSettled = coveringKey == null || cover.value >= 1f - 1e-4f
            cursorSettled && seamSettled && coverSettled && (pages != stack || coveringKey != null)
        }.collect { readyToTrim ->
            if (readyToTrim) {
                pages = stack
                coveringKey = null
            }
        }
    }

    val settledCursor by rememberUpdatedState(targetCursor)
    val jumping = lastCursorSnap != snapVersion || lastSeamSnap != snapVersion

    // Pages that can show a pixel. Only the integers of the cursor are read during composition, so a
    // whole travel recomposes the strip twice at most; the fraction is read by the layout phase,
    // which has to relayout anyway.
    val window by remember {
        derivedStateOf {
            val live = cursor.value
            val settled = settledCursor
            floor(min(live, settled)).toInt() to ceil(max(live, settled)).toInt() + 1
        }
    }

    val firstIndex = window.first.coerceIn(0, pages.lastIndex)
    val lastIndex = if (coveringKey != null) {
        pages.lastIndex
    } else {
        window.second.coerceIn(firstIndex, pages.lastIndex)
    }

    // Last line of defence: `SaveableStateHolder` throws if one content key is composed twice.
    val visible = remember(pages, firstIndex, lastIndex, coveringKey) {
        val used = HashSet<Any>()
        if (coveringKey != null) used.add(pages.last().contentKey)
        pages.subList(firstIndex, lastIndex + 1).mapIndexedNotNull { offset, entry ->
            val index = firstIndex + offset
            val covering = coveringKey != null && index == pages.lastIndex
            when {
                covering -> StripPage(entry, index, covering = true)
                used.add(entry.contentKey) -> StripPage(entry, index, covering = false)
                else -> null
            }
        }
    }

    val shadows = remember { StripShadows() }
    val scrim = MaterialTheme.colorScheme.scrim

    Layout(
        modifier = modifier
            .clipToBounds()
            .drawWithContent {
                drawContent()
                shadows.draw(this, scrim)
            },
        content = {
            visible.forEach { page ->
                key(page.entry.contentKey) {
                    StripPane(
                        entry = page.entry,
                        index = page.index,
                        cursor = cursor,
                        lone = stack.size == 1,
                    )
                }
            }
        },
    ) { measurables, constraints ->
        // Every page wraps a Box, so a dropped node is a bug here rather than an empty entry.
        check(measurables.size == visible.size) {
            "Strip expected ${visible.size} placeables, got ${measurables.size}"
        }
        val totalWidth = constraints.maxWidth
        val totalHeight = constraints.maxHeight
        val startFull = (totalWidth * ratio.floatValue).roundToInt().coerceIn(1, totalWidth - 1)
        val endFull = totalWidth - startFull

        // A pending jump still has the old tab's columns in the animatables: use the targets.
        val startWidth = totalWidth + (startFull - totalWidth) * if (jumping) targetSeam else seam.value
        val position = if (jumping) targetCursor else cursor.value

        fun anchor(offset: Float): Int =
            if (offset <= 1f) {
                (offset * startWidth).roundToInt()
            } else {
                (startWidth + (offset - 1f) * endFull).roundToInt()
            }

        shadows.clear()
        val placements = ArrayList<Pair<Placeable, Int>>(measurables.size)
        visible.forEachIndexed { slot, page ->
            val left: Int
            val width: Int
            if (page.covering) {
                // Anchor on the covered page's current offset so popping mid-cover moves both out together.
                val coveredOffset = (pages.lastIndex - 1).toFloat() - position
                width = endFull
                left = anchor(coveredOffset) + (endFull * (1f - cover.value)).roundToInt()
            } else {
                val offset = page.index - position
                left = anchor(offset)
                width = when {
                    offset >= 1f -> endFull
                    offset <= 0f -> startWidth.roundToInt()
                    else -> anchor(offset + 1f) - left
                }.coerceAtLeast(1)
            }
            placements += measurables[slot].measure(Constraints.fixed(width, totalHeight)) to left

            if (page.covering) {
                val strength = ((1f - cover.value) * SHADOW_FADE_FROM).coerceIn(0f, 1f)
                if (strength > 0f && left > 0) {
                    shadows.add(left.toFloat(), width.toFloat(), strength)
                }
            }
        }

        layout(totalWidth, totalHeight) {
            placements.forEach { (placeable, left) -> placeable.place(left, 0) }
        }
    }
}

/**
 * The shadows pages cast on the page to their left, collected during measure and drawn in the same
 * frame on top of the strip so the caster's clipped bounds never clip the gradient.
 */
private class StripShadows {
    private val edges = ArrayList<FloatArray>(4)

    fun clear() = edges.clear()

    /** @param left leading edge of the casting page, in strip coordinates. */
    fun add(left: Float, width: Float, strength: Float) {
        edges.add(floatArrayOf(left, width, strength))
    }

    fun draw(scope: DrawScope, scrim: Color) {
        with(scope) {
            edges.forEach { edge ->
                val left = edge[0]
                val width = edge[1] * PAGE_SHADOW_WIDTH_FRACTION
                val strength = edge[2]
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, scrim.copy(alpha = PAGE_SHADOW_ALPHA * strength)),
                        startX = left - width,
                        endX = left,
                    ),
                    topLeft = Offset(left - width, 0f),
                    size = Size(width, size.height),
                )
            }
        }
    }
}

/**
 * The stack with repeated content keys collapsed, keeping the newest of each so
 * `SaveableStateHolder` never sees a duplicate key.
 */
private fun <T : Any> List<NavEntry<T>>.deduped(): List<NavEntry<T>> {
    val seen = HashSet<Any>(size)
    val kept = ArrayList<NavEntry<T>>(size)
    for (entry in this) {
        if (!seen.add(entry.contentKey)) {
            kept.removeAll { it.contentKey == entry.contentKey }
        }
        kept += entry
    }
    return kept
}

/** The entries the strip was last reconciled against; bookkeeping only, never read by layout. */
private class SeenEntries<T : Any> {
    var entries: List<NavEntry<T>>? = null

    /** [pageIdentity] of the page at the bottom of [entries]. */
    var root: Any? = null
}

/**
 * What page an entry shows, for comparing two stacks that share every content key: tabs all publish
 * [BreezeMainHostContentKey], so only the route separates a tab swap from a re-render.
 */
private fun NavEntry<*>.pageIdentity(): Any = metadata[PANE_ROUTE_KEY] ?: contentKey

/**
 * One page of the strip.
 *
 * The column it claims flips once, when the cursor passes halfway across it, so a page moving from
 * the end column to the start column does not swap its own chrome on the first frame of the travel.
 */
@Composable
private fun <T : Any> StripPane(
    entry: NavEntry<T>,
    index: Int,
    cursor: Animatable<Float, *>,
    lone: Boolean,
) {
    // A single full-width page has no column beside it, so it reports null (the documented
    // contract). This is what lets the list tab tell "full screen" from "split, so show back".
    val slot by remember(index, lone) {
        derivedStateOf {
            when {
                lone -> null
                index - cursor.value <= 0.5f -> PaneSlot.Start
                else -> PaneSlot.End
            }
        }
    }

    // A page always contributes exactly one layout node, even when its own content renders nothing -
    // `ScopeEntry` and `SubPageEntry` both `return` early on a missing config node. The measure pass
    // below pairs `visible` with `measurables` by index, so a page that emitted no node would shift
    // every later page by one and read past the end of the list.
    Box(modifier = Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalPaneSlot provides slot) {
            entry.Content()
        }
    }
}
