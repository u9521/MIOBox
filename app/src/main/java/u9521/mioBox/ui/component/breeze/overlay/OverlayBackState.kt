package u9521.mioBox.ui.component.breeze.overlay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventHandler
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val BACK_DRAG_EPSILON = 1e-4f
private const val BACK_VISIBILITY_THRESHOLD = 0.0025f
private const val BACK_CANCEL_STIFFNESS = 800f
private const val BACK_STUCK_GRACE_MILLIS = 120L

private val PredictiveBackEasing: Easing = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)

/**
 * Predictive-back gesture state exposed to the topmost [BreezeOverlay] layer's content.
 *
 * Consumers read [progress] inside `graphicsLayer` so gesture updates invalidate draw only.
 */
@Stable
interface OverlayBackState {
    /** Decelerated gesture progress in `0f..1f`. */
    val progress: Float

    /** Screen edge where the back swipe started (`NavigationEvent.EDGE_*`). */
    val swipeEdge: Int

    /** True while dragging or springing back after cancellation. */
    val isGesturing: Boolean

    /** True after a drag-backed gesture committed and is playing out its exit. */
    val isCommitted: Boolean
}

private object NoOpOverlayBackState : OverlayBackState {
    override val progress: Float = 0f
    override val swipeEdge: Int = NavigationEvent.EDGE_NONE
    override val isGesturing: Boolean = false
    override val isCommitted: Boolean = false
}

/** Predictive-back state of the enclosing [BreezeOverlay] layer. */
val LocalOverlayBackState = staticCompositionLocalOf<OverlayBackState> { NoOpOverlayBackState }

/** Controller handle allowing overlay components to release a committed scale (e.g. sheet partial-expand or reopen). */
internal val LocalOverlayBackController = staticCompositionLocalOf<OverlayBackController?> { null }

private enum class BackPhase { Idle, Dragging, Cancelling, Committed }

/**
 * Coordinates predictive-back gestures for a single [BreezeOverlay] layer using odd/even
 * generation leases and an unbounded [Channel] so stale callbacks never overwrite active frames.
 */
@Stable
internal class OverlayBackController(
    private val scope: CoroutineScope,
    private val onBack: () -> Unit,
) {
    private val progressAnim = Animatable(0f)
    private var phase by mutableStateOf(BackPhase.Idle)
    private var swipeEdge by mutableIntStateOf(NavigationEvent.EDGE_NONE)

    // Even = idle/cancelling/committed, odd = active drag gesture.
    private var generation: Int = 0
    private var progressChannel: Channel<NavigationEvent>? = null
    private var gestureJob: Job? = null
    private var hadDragProgress: Boolean = false
    private var isCommittingDrain: Boolean = false
    private var sawDisabledWhileCommitted: Boolean = false
    private var lastObservedEnabled: Boolean = false

    val state: OverlayBackState = object : OverlayBackState {
        override val progress: Float get() = progressAnim.value
        override val swipeEdge: Int get() = this@OverlayBackController.swipeEdge
        override val isGesturing: Boolean
            get() = phase == BackPhase.Dragging || phase == BackPhase.Cancelling
        override val isCommitted: Boolean
            get() = phase == BackPhase.Committed
    }

    fun createHandler(initialEnabled: Boolean): NavigationEventHandler<NavigationEventInfo> =
        object : NavigationEventHandler<NavigationEventInfo>(NavigationEventInfo.None, initialEnabled) {
            override fun onBackStarted(event: NavigationEvent) = handleStart(event)
            override fun onBackProgressed(event: NavigationEvent) = handleProgress(event)
            override fun onBackCompleted() = handleComplete()
            override fun onBackCancelled() = handleCancel()
        }

    fun syncEnabled(enabled: Boolean) {
        lastObservedEnabled = enabled
        when {
            !enabled && isCommittingDrain -> Unit
            !enabled && phase == BackPhase.Committed -> sawDisabledWhileCommitted = true
            !enabled && phase == BackPhase.Dragging -> releaseToIdle()
            !enabled && phase == BackPhase.Cancelling -> Unit
            enabled && phase == BackPhase.Committed && sawDisabledWhileCommitted -> releaseToIdle()
        }
    }

    /** Springs progress smoothly back to 0 when the layer stays open (e.g. sheet partial-expand or reopen). */
    fun releaseToIdle() {
        if (phase != BackPhase.Committed && phase != BackPhase.Dragging) return
        val token = if (generation % 2 == 0) generation + 2 else generation + 1
        generation = token
        isCommittingDrain = false
        sawDisabledWhileCommitted = false
        val channel = progressChannel
        val prevJob = gestureJob
        channel?.close()
        progressChannel = null
        phase = BackPhase.Cancelling

        gestureJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            prevJob?.cancelAndJoin()
            if (generation != token) return@launch
            springBackToZero(token)
        }
    }

    fun abort() {
        val token = if (generation % 2 == 0) generation + 2 else generation + 1
        generation = token
        isCommittingDrain = false
        sawDisabledWhileCommitted = false
        hadDragProgress = false
        val channel = progressChannel
        val prevJob = gestureJob
        channel?.close()
        progressChannel = null
        gestureJob = null
        phase = BackPhase.Idle
        swipeEdge = NavigationEvent.EDGE_NONE
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            prevJob?.cancelAndJoin()
            if (generation == token) {
                progressAnim.snapTo(0f)
            }
        }
    }

    private fun handleStart(event: NavigationEvent) {
        val token = if (generation % 2 == 0) generation + 1 else generation + 2
        generation = token
        isCommittingDrain = false
        sawDisabledWhileCommitted = false
        progressChannel?.close()
        val prevJob = gestureJob

        val channel = Channel<NavigationEvent>(Channel.UNLIMITED)
        progressChannel = channel
        swipeEdge = event.swipeEdge
        phase = BackPhase.Dragging
        val initialEased = mapProgress(event.progress)
        hadDragProgress = initialEased > BACK_DRAG_EPSILON

        gestureJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            prevJob?.cancelAndJoin()
            if (generation != token) return@launch
            progressAnim.stop()
            progressAnim.snapTo(initialEased)
            for (frame in channel) {
                if (generation != token) return@launch
                val eased = mapProgress(frame.progress)
                if (eased > BACK_DRAG_EPSILON) hadDragProgress = true
                progressAnim.snapTo(eased)
            }
        }
    }

    private fun handleProgress(event: NavigationEvent) {
        if (generation % 2 == 0 || isCommittingDrain) return
        progressChannel?.trySend(event)
    }

    private fun handleComplete() {
        if (isCommittingDrain) return
        if (generation % 2 == 0) {
            if (phase == BackPhase.Committed) return
            // Complete-only back (targetSdk <= 35, 3-button nav, key back) skips `onBackStarted`.
            val token = generation + 2
            generation = token
            sawDisabledWhileCommitted = false
            hadDragProgress = false
            progressChannel?.close()
            progressChannel = null
            val prevJob = gestureJob
            gestureJob = null
            if (prevJob == null || !prevJob.isActive) {
                phase = BackPhase.Idle
                swipeEdge = NavigationEvent.EDGE_NONE
                if (progressAnim.value != 0f) {
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        if (generation == token) progressAnim.snapTo(0f)
                    }
                }
                onBack()
            } else {
                val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    prevJob.cancelAndJoin()
                    if (generation != token) return@launch
                    progressAnim.snapTo(0f)
                    phase = BackPhase.Idle
                    swipeEdge = NavigationEvent.EDGE_NONE
                    if (gestureJob === coroutineContext[Job]) {
                        gestureJob = null
                    }
                    onBack()
                }
                if (job.isActive) {
                    gestureJob = job
                }
            }
            return
        }
        val token = generation
        // Keep `generation` odd while draining so a concurrent cancel cannot drop `onBack()`.
        isCommittingDrain = true
        val channel = progressChannel
        val drainJob = gestureJob
        channel?.close()
        progressChannel = null

        gestureJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            drainJob?.join()
            if (generation != token || !isCommittingDrain) return@launch
            isCommittingDrain = false
            val commitToken = ++generation
            val committedDrag = hadDragProgress && progressAnim.value > BACK_DRAG_EPSILON
            hadDragProgress = false

            if (!committedDrag) {
                // Non-drag completions (3-button / key back) take the standard dismiss path cleanly.
                progressAnim.snapTo(0f)
                phase = BackPhase.Idle
                swipeEdge = NavigationEvent.EDGE_NONE
                gestureJob = null
                onBack()
                return@launch
            }

            phase = BackPhase.Committed
            sawDisabledWhileCommitted = false
            gestureJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                progressAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = OverlayExitMillis, easing = OverlayExitEasing),
                )
                // Guard: if the caller ignored `onBack()` and stayed enabled, recover cleanly to 0f.
                delay(BACK_STUCK_GRACE_MILLIS)
                if (generation == commitToken && phase == BackPhase.Committed && lastObservedEnabled) {
                    releaseToIdle()
                }
            }
            onBack()
        }
    }

    private fun handleCancel() {
        if (generation % 2 == 0 || isCommittingDrain) return
        val token = ++generation
        val channel = progressChannel
        val prevJob = gestureJob
        channel?.close()
        progressChannel = null
        phase = BackPhase.Cancelling

        gestureJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            prevJob?.cancelAndJoin()
            if (generation != token) return@launch
            springBackToZero(token)
        }
    }

    private suspend fun springBackToZero(token: Int) {
        try {
            progressAnim.updateBounds(lowerBound = 0f, upperBound = 1f)
            progressAnim.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = BACK_CANCEL_STIFFNESS,
                    visibilityThreshold = BACK_VISIBILITY_THRESHOLD,
                ),
            )
        } finally {
            progressAnim.updateBounds(lowerBound = null, upperBound = null)
            if (generation == token) {
                hadDragProgress = false
                sawDisabledWhileCommitted = false
                phase = BackPhase.Idle
                swipeEdge = NavigationEvent.EDGE_NONE
                gestureJob = null
            }
        }
    }

    private fun mapProgress(raw: Float): Float =
        PredictiveBackEasing.transform(raw.coerceIn(0f, 1f))
}

@Composable
internal fun rememberOverlayBackController(
    enabled: Boolean,
    onBack: () -> Unit,
): OverlayBackController {
    val scope = rememberCoroutineScope()
    val currentOnBack by rememberUpdatedState(onBack)
    val controller = remember(scope) {
        OverlayBackController(scope = scope, onBack = { currentOnBack() })
    }
    val owner = LocalNavigationEventDispatcherOwner.current
    if (owner != null) {
        val dispatcher = owner.navigationEventDispatcher
        val handler = remember(controller) { controller.createHandler(enabled) }
        SideEffect {
            handler.isBackEnabled = enabled
            controller.syncEnabled(enabled)
        }
        DisposableEffect(dispatcher, handler) {
            dispatcher.addHandler(handler)
            onDispose {
                handler.remove()
                controller.abort()
            }
        }
    }
    return controller
}
