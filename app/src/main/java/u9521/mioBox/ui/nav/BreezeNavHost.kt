package u9521.mioBox.ui.nav

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import androidx.navigation3.scene.SinglePaneSceneStrategy
import u9521.mioBox.ui.animation.NAV_TRANSITION_DURATION
import kotlin.math.abs
import kotlin.reflect.KClass

private const val LIFECYCLE_SETTLED_EPSILON = 1e-3f
private const val TOUCH_SETTLED_EPSILON = 0.02f

/**
 * Whether the hosting scene is the active top scene in [BreezeNavHost]. Nested back handlers such
 * as [BreezeListDetailScene] read this so they never intercept back while buried under another scene.
 */
internal val LocalNavSceneActive = compositionLocalOf { true }

/**
 * Back callback supplied by [BreezeNavHost] because `SceneStrategyScope(onBack)` is library-internal
 * in navigation3-ui.
 */
internal val LocalNavBackCallback = compositionLocalOf<(() -> Unit)?> { null }

private data class SceneIdentity(
    val sceneClass: KClass<*>,
    val key: Any,
)

private fun <T : Any> Scene<T>.identity(): SceneIdentity = SceneIdentity(this::class, key)

private class PresentedScene<T : Any>(
    val identity: SceneIdentity,
    scene: Scene<T>,
    index: Int,
    isRemoving: Boolean,
) {
    var scene: Scene<T> by mutableStateOf(scene)
    var index: Int by mutableIntStateOf(index)
    var isRemoving: Boolean by mutableStateOf(isRemoving)
}

private class NavHostState<T : Any> {
    var lastSceneStack: List<Scene<T>>? = null
    var presentedScenes by mutableStateOf<List<PresentedScene<T>>>(emptyList())
    var pendingSnapTarget: Float? by mutableStateOf(null)
    var pendingPreAnimateSnap: Float? by mutableStateOf(null)
    var snapVersion by mutableIntStateOf(0)
    var pendingVelocity: Float = 0f
}

/**
 * Continuous-depth navigation host driving a single linear depth axis (`animatedTop`) over
 * Navigation3 `Scene` stacks with grab-anchor predictive back, stable exiting-scene retention,
 * and `LifecycleOwner` capping.
 */
@Composable
fun <T : Any> BreezeNavHost(
    backStack: List<T>,
    entryDecorators: List<NavEntryDecorator<T>>,
    sceneStrategies: List<SceneStrategy<T>>,
    entryProvider: (T) -> NavEntry<T>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    require(backStack.isNotEmpty()) { "BreezeNavHost backStack cannot be empty" }

    val currentOnBack by rememberUpdatedState(onBack)
    val decoratedEntries = rememberDecoratedNavEntries(
        backStack = backStack,
        entryDecorators = entryDecorators,
        entryProvider = entryProvider,
    )
    val sceneStack = remember(decoratedEntries, sceneStrategies) {
        buildSceneStack(decoratedEntries, sceneStrategies)
    }
    val topIndex = sceneStack.lastIndex.coerceAtLeast(0)
    val topIndexState = rememberUpdatedState(topIndex)

    val hostState = remember { NavHostState<T>() }
    val animatedTop = remember { Animatable(topIndex.toFloat()) }

    val controller = rememberPredictiveBackController(
        enabled = sceneStack.size > 1,
        selectTarget = {
            if (sceneStack.size <= 1) {
                null
            } else {
                PredictiveBackTarget(
                    key = Unit,
                    animatable = animatedTop,
                    targetValue = { topIndexState.value.toFloat() },
                    onVelocity = { hostState.pendingVelocity = it },
                )
            }
        },
        onBack = { currentOnBack() },
    )

    if (hostState.lastSceneStack != sceneStack) {
        hostState.lastSceneStack = sceneStack
        reconcileScenes(
            hostState = hostState,
            newSceneStack = sceneStack,
            currentAnimatedTop = animatedTop.value,
            isGestureActive = controller.isGestureActive,
            abortGesture = { controller.abort() },
        )
    }

    val activeIdentities = remember(sceneStack) { sceneStack.map { it.identity() } }

    LaunchedEffect(activeIdentities, hostState.snapVersion, controller.isGestureActive) {
        val snapTarget = hostState.pendingSnapTarget
        if (snapTarget != null) {
            animatedTop.snapTo(snapTarget)
            hostState.pendingSnapTarget = null
            hostState.pendingVelocity = 0f
            return@LaunchedEffect
        }
        if (controller.isGestureActive) return@LaunchedEffect

        val target = topIndexState.value.toFloat()
        val preAnimateSnap = hostState.pendingPreAnimateSnap
        if (preAnimateSnap != null) {
            animatedTop.snapTo(preAnimateSnap)
            hostState.pendingPreAnimateSnap = null
        } else if (animatedTop.value > target && hostState.presentedScenes.none { it.isRemoving }) {
            animatedTop.snapTo((target - 1f).coerceAtLeast(0f))
        }
        val velocity = hostState.pendingVelocity.takeIf { it != 0f } ?: animatedTop.velocity
        hostState.pendingVelocity = 0f
        animateDepthSettle(
            animatable = animatedTop,
            target = target,
            rawVelocity = velocity,
            fullDurationMs = NAV_TRANSITION_DURATION,
        )
    }

    // Prune removing scenes only once they have fully exited and no gesture can scrub them back.
    LaunchedEffect(hostState, controller) {
        snapshotFlow {
            if (controller.isGestureActive) return@snapshotFlow null
            val currentTop = hostState.pendingSnapTarget ?: hostState.pendingPreAnimateSnap ?: animatedTop.value
            val currentScenes = hostState.presentedScenes
            if (currentScenes.none { it.isRemoving && currentTop - it.index <= -1f + 1e-4f }) {
                null
            } else {
                currentScenes.filter { !it.isRemoving || currentTop - it.index > -1f + 1e-4f }
            }
        }.collect { pruned ->
            if (pruned != null) {
                hostState.presentedScenes = pruned
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        hostState.presentedScenes.forEach { presentedScene ->
            key(presentedScene) {
                val isVisible by remember(presentedScene, hostState, controller, animatedTop) {
                    derivedStateOf {
                        val effectiveTop = hostState.pendingSnapTarget
                            ?: hostState.pendingPreAnimateSnap
                            ?: animatedTop.value
                        val d = effectiveTop - presentedScene.index
                        if (presentedScene.isRemoving) {
                            controller.isGestureActive || d > -1f
                        } else {
                            d > -1f && (d < 1f || (controller.isGestureActive && d <= 1.001f))
                        }
                    }
                }
                if (isVisible) {
                    NavSceneLayer(
                        presentedScene = presentedScene,
                        topIndexState = topIndexState,
                        effectiveTopProvider = {
                            hostState.pendingSnapTarget
                                ?: hostState.pendingPreAnimateSnap
                                ?: animatedTop.value
                        },
                        isGestureActiveProvider = { controller.isGestureActive },
                        onBack = { currentOnBack() },
                    )
                }
            }
        }
    }
}

@Composable
private fun <T : Any> NavSceneLayer(
    presentedScene: PresentedScene<T>,
    topIndexState: State<Int>,
    effectiveTopProvider: () -> Float,
    isGestureActiveProvider: () -> Boolean,
    onBack: () -> Unit,
) {
    val isSceneTop by remember(presentedScene, topIndexState) {
        derivedStateOf { !presentedScene.isRemoving && presentedScene.index == topIndexState.value }
    }
    val isInteractiveTop by remember(presentedScene, topIndexState) {
        derivedStateOf {
            !presentedScene.isRemoving &&
                presentedScene.index == topIndexState.value &&
                !isGestureActiveProvider() &&
                abs(effectiveTopProvider() - presentedScene.index) <= LIFECYCLE_SETTLED_EPSILON
        }
    }
    val isTouchAllowed by remember(presentedScene, topIndexState) {
        derivedStateOf {
            !presentedScene.isRemoving &&
                presentedScene.index == topIndexState.value &&
                !isGestureActiveProvider() &&
                abs(effectiveTopProvider() - presentedScene.index) <= TOUCH_SETTLED_EPSILON
        }
    }
    val maxLifecycle = if (isInteractiveTop) Lifecycle.State.RESUMED else Lifecycle.State.STARTED
    val lifecycleOwner = rememberLifecycleOwner(maxLifecycle = maxLifecycle)
    val scrimColor = MaterialTheme.colorScheme.scrim

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val d = effectiveTopProvider() - presentedScene.index
                translationX = when {
                    d <= -1f -> size.width
                    d < 0f -> (-d) * size.width
                    d > 0f -> -d.coerceAtMost(1f) * (size.width / 3f)
                    else -> 0f
                }
                if (d <= -1f) alpha = 0f
            }
            .drawWithContent {
                val d = effectiveTopProvider() - presentedScene.index
                if (d > -1f && d < 0f) {
                    drawPageLeadingShadow(scrimColor, strength = 1f + d)
                }
                drawContent()
                if (d > 0f) {
                    drawCoveredPageDim(scrimColor, coveredFraction = d)
                }
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (!isTouchAllowed) {
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
            },
    ) {
        CompositionLocalProvider(
            LocalLifecycleOwner provides lifecycleOwner,
            LocalNavSceneActive provides isSceneTop,
            LocalNavBackCallback provides onBack,
        ) {
            presentedScene.scene.content()
        }
    }
}

private fun <T : Any> buildSceneStack(
    entries: List<NavEntry<T>>,
    sceneStrategies: List<SceneStrategy<T>>,
): List<Scene<T>> {
    if (entries.isEmpty()) return emptyList()
    val scope = SceneStrategyScope<T>()
    val descending = ArrayList<Scene<T>>()
    var cursor = entries
    var lastIdentity: SceneIdentity? = null
    while (cursor.isNotEmpty()) {
        val scene = calculateScene(cursor, sceneStrategies, scope)
        val identity = scene.identity()
        // A nested strip scene peels only one entry per back step; skip duplicate identities so
        // internal strip pops never re-push the same scene onto the outer stack.
        if (identity != lastIdentity) {
            descending += scene
            lastIdentity = identity
        }
        val prev = scene.previousEntries
        if (prev.isEmpty() || prev.size >= cursor.size) break
        cursor = prev
    }
    return descending.asReversed()
}

private fun <T : Any> calculateScene(
    entries: List<NavEntry<T>>,
    sceneStrategies: List<SceneStrategy<T>>,
    scope: SceneStrategyScope<T>,
): Scene<T> {
    for (strategy in sceneStrategies) {
        val scene = with(strategy) { scope.calculateScene(entries) }
        if (scene != null) return scene
    }
    return with(SinglePaneSceneStrategy<T>()) { scope.calculateScene(entries) }
}

private fun <T : Any> reconcileScenes(
    hostState: NavHostState<T>,
    newSceneStack: List<Scene<T>>,
    currentAnimatedTop: Float,
    isGestureActive: Boolean,
    abortGesture: () -> Unit,
) {
    val newIds = newSceneStack.map { it.identity() }
    val newTopIndex = newSceneStack.lastIndex.coerceAtLeast(0)
    val newContentKeys = HashSet<Any>().apply {
        newSceneStack.forEach { scene -> scene.entries.forEach { add(it.contentKey) } }
    }

    val oldPresented = hostState.presentedScenes
    if (oldPresented.isEmpty()) {
        hostState.presentedScenes = newSceneStack.mapIndexed { index, scene ->
            PresentedScene(newIds[index], scene, index, isRemoving = false)
        }
        hostState.pendingSnapTarget = newTopIndex.toFloat()
        hostState.snapVersion += 1
        return
    }

    val oldActive = oldPresented.filter { !it.isRemoving }.sortedBy { it.index }
    val oldRemoving = oldPresented.filter { it.isRemoving }.sortedBy { it.index }
    val oldActiveIds = oldActive.map { it.identity }

    when {
        // Same scene identities (e.g. TabRoute switch or internal split-strip change): update in place.
        oldActiveIds == newIds -> {
            oldActive.forEachIndexed { index, presented ->
                presented.scene = newSceneStack[index]
                presented.index = index
                presented.isRemoving = false
            }
            val safeRemoving = filterSafeRemoving(oldRemoving, newContentKeys)
            if (safeRemoving.size != oldRemoving.size) {
                hostState.presentedScenes = (oldActive + safeRemoving).sortedBy { it.index }
            }
        }

        // Pure pop: demote popped scenes to removing in place so predictive back never drops them.
        newIds.size < oldActiveIds.size && oldActiveIds.take(newIds.size) == newIds -> {
            if (isGestureActive) abortGesture()
            val keptActive = oldActive.take(newIds.size).onEachIndexed { index, presented ->
                presented.scene = newSceneStack[index]
                presented.index = index
                presented.isRemoving = false
            }
            val demoted = oldActive.drop(newIds.size).onEach { it.isRemoving = true }
            val safeRemoving = filterSafeRemoving(demoted + oldRemoving, newContentKeys)
            hostState.presentedScenes = (keptActive + safeRemoving).sortedBy { it.index }
        }

        // Pure push: revive a matching removing scene mid-exit or append new active scenes.
        newIds.size > oldActiveIds.size && newIds.take(oldActiveIds.size) == oldActiveIds -> {
            if (isGestureActive) abortGesture()
            val keptActive = oldActive.onEachIndexed { index, presented ->
                presented.scene = newSceneStack[index]
                presented.index = index
                presented.isRemoving = false
            }
            val removingByIndex = oldRemoving.associateBy { it.index }.toMutableMap()
            val added = ArrayList<PresentedScene<T>>(newIds.size - oldActiveIds.size)
            for (index in oldActiveIds.size until newIds.size) {
                val candidate = removingByIndex[index]
                if (candidate != null && candidate.identity == newIds[index]) {
                    removingByIndex.remove(index)
                    candidate.scene = newSceneStack[index]
                    candidate.isRemoving = false
                    added += candidate
                } else {
                    removingByIndex.remove(index)
                    added += PresentedScene(newIds[index], newSceneStack[index], index, isRemoving = false)
                }
            }
            // Drop any remaining removing scenes beyond the new top if they would leave depth > top,
            // and align the pre-animate cursor on frame 1 so the newly pushed scene enters from right.
            val newTopFloat = newTopIndex.toFloat()
            val trailingRemoving = if (currentAnimatedTop > newTopFloat) {
                hostState.pendingPreAnimateSnap = (newTopIndex - 1).coerceAtLeast(0).toFloat()
                hostState.pendingVelocity = 0f
                emptyList()
            } else {
                hostState.pendingPreAnimateSnap = null
                filterSafeRemoving(
                    removingByIndex.values.filter { it.index >= newSceneStack.size },
                    newContentKeys,
                )
            }
            hostState.presentedScenes = (keptActive + added + trailingRemoving).sortedBy { it.index }
        }

        // Divergence, replacement, or narrow <-> wide mode switch: evict conflicting scenes and snap.
        else -> {
            if (isGestureActive) abortGesture()
            var prefix = 0
            while (prefix < oldActiveIds.size && prefix < newIds.size && oldActiveIds[prefix] == newIds[prefix]) {
                prefix++
            }
            val keptPrefix = oldActive.take(prefix).onEachIndexed { index, presented ->
                presented.scene = newSceneStack[index]
                presented.index = index
                presented.isRemoving = false
            }
            val replacedTail = (prefix until newIds.size).map { index ->
                PresentedScene(newIds[index], newSceneStack[index], index, isRemoving = false)
            }
            hostState.presentedScenes = keptPrefix + replacedTail
            hostState.pendingPreAnimateSnap = null
            hostState.pendingSnapTarget = newTopIndex.toFloat()
            hostState.snapVersion += 1
        }
    }
}

/**
 * Enforces single-frame `contentKey` uniqueness by evicting any removing scene that overlaps active
 * [newContentKeys] or another removing scene (keeping the newer/higher-index removing scene).
 */
private fun <T : Any> filterSafeRemoving(
    candidates: List<PresentedScene<T>>,
    newContentKeys: Set<Any>,
): List<PresentedScene<T>> {
    if (candidates.isEmpty()) return emptyList()
    val used = HashSet<Any>(newContentKeys)
    val kept = ArrayList<PresentedScene<T>>(candidates.size)
    for (scene in candidates.sortedByDescending { it.index }) {
        val keys = scene.scene.entries.map { it.contentKey }
        if (keys.any { it in used }) continue
        used.addAll(keys)
        kept += scene
    }
    return kept.sortedBy { it.index }
}
