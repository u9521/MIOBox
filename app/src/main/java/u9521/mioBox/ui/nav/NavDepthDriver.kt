package u9521.mioBox.ui.nav

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventHandler
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import u9521.mioBox.ui.animation.IosPageEasing
import u9521.mioBox.ui.animation.NAV_TRANSITION_DURATION
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sqrt

internal const val DEPTH_VISIBILITY_THRESHOLD = 0.0025f
internal const val DEPTH_SETTLE_STIFFNESS = 700f
internal const val DEPTH_CANCEL_STIFFNESS = 800f
private const val VELOCITY_DECAY_STALE_MS = 50L
private const val MAX_FRAME_DELTA_SEC = 0.2f
private const val MIN_FRAME_DELTA_SEC = 0.001f

/** Target channel driven by a predictive-back gesture. */
internal class PredictiveBackTarget(
    val key: Any,
    val animatable: Animatable<Float, AnimationVector1D>,
    val targetValue: () -> Float,
    val clampValue: (Float) -> Float = { it },
    val onVelocity: (Float) -> Unit,
)

/**
 * Coordinates predictive-back gestures on a single-float continuous axis with odd/even generation
 * leases, atomic `stop()` + grab-anchor continuity, ordered channel progress collection, and
 * critically-damped cancel springs.
 */
internal class PredictiveBackController(
    private val scope: CoroutineScope,
    private val selectTarget: () -> PredictiveBackTarget?,
    private val onBack: () -> Unit,
) {
    /** Even = idle/cancelling, odd = active gesture; invalidates stale async callbacks. */
    private var generation: Int = 0
    private var progressChannel: Channel<NavigationEvent>? = null
    private var gestureJob: Job? = null
    private var currentTarget: PredictiveBackTarget? = null
    private var lastVelocity: Float = 0f
    private var isCommitting: Boolean = false

    var activeTargetKey: Any? by mutableStateOf(null)
        private set

    val isGestureActive: Boolean
        get() = activeTargetKey != null

    fun createHandler(initialEnabled: Boolean): NavigationEventHandler<NavigationEventInfo> =
        object : NavigationEventHandler<NavigationEventInfo>(NavigationEventInfo.None, initialEnabled) {
            override fun onBackStarted(event: NavigationEvent) = handleStart(event)
            override fun onBackProgressed(event: NavigationEvent) = handleProgress(event)
            override fun onBackCompleted() = handleComplete()
            override fun onBackCancelled() = handleCancel()
        }

    fun abort() {
        generation = if (generation % 2 == 1) generation + 1 else generation + 2
        isCommitting = false
        progressChannel?.close()
        progressChannel = null
        gestureJob?.cancel()
        gestureJob = null
        currentTarget = null
        lastVelocity = 0f
        activeTargetKey = null
    }

    private fun handleStart(event: NavigationEvent) {
        val target = selectTarget() ?: return
        val token = if (generation % 2 == 0) generation + 1 else generation + 2
        generation = token
        isCommitting = false

        val previousJob = gestureJob
        previousJob?.cancel()
        progressChannel?.close()

        val channel = Channel<NavigationEvent>(Channel.UNLIMITED)
        progressChannel = channel
        currentTarget = target
        lastVelocity = 0f
        activeTargetKey = target.key
        channel.trySend(event)

        gestureJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            // Wait for any previous cancel spring so its `finally` clears bounds before snapping.
            previousJob?.join()
            if (generation != token) return@launch

            target.animatable.stop()
            if (generation != token) return@launch

            val baseTarget = target.targetValue()
            val anchor = baseTarget - target.animatable.value
            val minAnchored = anchor.coerceAtMost(0f)

            var hasPrev = false
            var prevValue = target.animatable.value
            var prevTimeMs = 0L
            var smoothedVelocity = 0f

            for (frame in channel) {
                if (generation != token) break
                val anchored = (anchor + frame.progress).coerceIn(minAnchored, 0.999f)
                val nextValue = target.clampValue(baseTarget - anchored)
                val nowMs = if (frame.frameTimeMillis > 0L) {
                    frame.frameTimeMillis
                } else {
                    SystemClock.uptimeMillis()
                }
                if (hasPrev) {
                    val dtMs = nowMs - prevTimeMs
                    val dtSec = dtMs / 1000f
                    if (dtSec in MIN_FRAME_DELTA_SEC..MAX_FRAME_DELTA_SEC) {
                        val instant = (nextValue - prevValue) / dtSec
                        smoothedVelocity = if (dtMs > VELOCITY_DECAY_STALE_MS && nextValue == prevValue) {
                            smoothedVelocity * 0.4f
                        } else {
                            0.6f * instant + 0.4f * smoothedVelocity
                        }
                    } else if (dtMs > VELOCITY_DECAY_STALE_MS) {
                        smoothedVelocity *= 0.4f
                    }
                }
                hasPrev = true
                prevValue = nextValue
                prevTimeMs = nowMs
                lastVelocity = smoothedVelocity
                target.animatable.snapTo(nextValue)
            }
        }
    }

    private fun handleProgress(event: NavigationEvent) {
        if (generation % 2 == 0 || isCommitting) return
        progressChannel?.trySend(event)
    }

    private fun handleComplete() {
        if (isCommitting) return
        if (generation % 2 == 0) {
            // Complete-only back (targetSdk <= 35, 3-button nav, key back) skips `onBackStarted`.
            val token = generation + 2
            generation = token
            progressChannel?.close()
            progressChannel = null
            val prevJob = gestureJob
            gestureJob = null
            currentTarget = null
            lastVelocity = 0f
            if (prevJob == null || !prevJob.isActive) {
                activeTargetKey = null
                onBack()
            } else {
                isCommitting = true
                val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    prevJob.cancelAndJoin()
                    if (generation != token || !isCommitting) return@launch
                    isCommitting = false
                    activeTargetKey = null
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
        // Mark committing while keeping `generation` odd so the collector drains trailing frames
        // and any concurrent `onBackCancelled` during `job.join()` cannot swallow `onBack()`.
        isCommitting = true
        val channel = progressChannel
        val job = gestureJob
        val target = currentTarget
        channel?.close()
        progressChannel = null

        gestureJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            job?.join()
            if (generation != token || !isCommitting) return@launch
            isCommitting = false
            generation += 1
            target?.onVelocity?.invoke(lastVelocity)
            lastVelocity = 0f
            activeTargetKey = null
            gestureJob = null
            currentTarget = null
            onBack()
        }
    }

    private fun handleCancel() {
        if (generation % 2 == 0 || isCommitting) return
        val token = ++generation
        val channel = progressChannel
        val job = gestureJob
        val target = currentTarget
        channel?.close()
        progressChannel = null

        if (target == null) {
            job?.cancel()
            activeTargetKey = null
            gestureJob = null
            return
        }

        val cancelVelocity = lastVelocity
        lastVelocity = 0f

        gestureJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            job?.cancelAndJoin()
            if (generation != token) return@launch
            val settleTarget = target.targetValue()
            val current = target.animatable.value
            try {
                if (current <= settleTarget) {
                    target.animatable.updateBounds(upperBound = settleTarget)
                } else {
                    target.animatable.updateBounds(lowerBound = settleTarget)
                }
                target.animatable.animateTo(
                    targetValue = settleTarget,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = DEPTH_CANCEL_STIFFNESS,
                        visibilityThreshold = DEPTH_VISIBILITY_THRESHOLD,
                    ),
                    initialVelocity = cancelVelocity,
                )
            } finally {
                target.animatable.updateBounds(lowerBound = null, upperBound = null)
                if (generation == token) {
                    activeTargetKey = null
                    gestureJob = null
                    currentTarget = null
                }
            }
        }
    }
}

@Composable
internal fun rememberPredictiveBackController(
    enabled: Boolean,
    selectTarget: () -> PredictiveBackTarget?,
    onBack: () -> Unit,
): PredictiveBackController {
    val scope = rememberCoroutineScope()
    val currentSelectTarget by rememberUpdatedState(selectTarget)
    val currentOnBack by rememberUpdatedState(onBack)
    val controller = remember(scope) {
        PredictiveBackController(
            scope = scope,
            selectTarget = { currentSelectTarget() },
            onBack = { currentOnBack() },
        )
    }
    val owner = LocalNavigationEventDispatcherOwner.current
    if (owner != null) {
        val dispatcher = owner.navigationEventDispatcher
        val handler = remember(controller) { controller.createHandler(enabled) }
        SideEffect {
            handler.isBackEnabled = enabled
            if (!enabled && controller.isGestureActive) {
                controller.abort()
            }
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

/**
 * Dual-mode settle: stationary full-step travels preserve the 500ms `IosPageEasing` curve, while
 * interrupted travels or gesture releases switch to a critically-damped spring with clamped speed.
 */
internal suspend fun animateDepthSettle(
    animatable: Animatable<Float, AnimationVector1D>,
    target: Float,
    rawVelocity: Float,
    fullDurationMs: Int = NAV_TRANSITION_DURATION,
) {
    val current = animatable.value
    val distance = abs(target - current)
    if (distance < 1e-4f) {
        animatable.snapTo(target)
        return
    }
    if (rawVelocity == 0f && distance >= 0.999f) {
        animatable.animateTo(
            targetValue = target,
            animationSpec = tween(durationMillis = fullDurationMs, easing = IosPageEasing),
        )
    } else {
        val maxSpeed = sqrt(DEPTH_SETTLE_STIFFNESS) * distance
        val clampedVelocity = if (target < current) {
            // Clamp pop speed to -sqrt(stiffness) * remainingDistance to avoid overshoot bounce.
            rawVelocity.coerceAtLeast(-maxSpeed)
        } else {
            rawVelocity.coerceAtMost(maxSpeed)
        }
        animatable.animateTo(
            targetValue = target,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = DEPTH_SETTLE_STIFFNESS,
                visibilityThreshold = DEPTH_VISIBILITY_THRESHOLD,
            ),
            initialVelocity = clampedVelocity,
        )
    }
}
