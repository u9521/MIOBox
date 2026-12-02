package u9521.mioBox.hook.components.launcher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.util.FloatProperty
import android.view.View
import android.view.animation.Interpolator
import android.view.animation.PathInterpolator
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/**
 * com.zte.mifavor.launcher: restores Workspace/Hotseat scale and background depth after
 * committing a predictive back gesture to Home.
 *
 * `LauncherBackAnimationController#tryStartBackAnimation` scales Workspace/Hotseat down to 0.85f
 * and pushes `BaseDepthController.stateDepth` to 1.0f. When back is committed, `startTransition`
 * only passes the closing target to `QuickstepTransitionManager`, which short-circuits and skips
 * `WorkspaceRevealAnim`, leaving Home permanently shrunk. Running OEM's reveal helper directly
 * flashes black (alpha=0) and overrides pivots, so this plugin smoothly animates scale back to
 * 1.0f and `stateDepth` back to 0.0f on commit.
 */
object FixPredictiveBackHomeScale : FeaturePlugin<ConfigSnapshot> {
    private const val CLASS_CONTROLLER = "com.android.quickstep.LauncherBackAnimationController"
    private const val CLASS_CALLBACK_STUB =
        $$"com.android.quickstep.LauncherBackAnimationController$OnBackInvokedCallbackStub"
    private const val CLASS_RUNNER_STUB =
        $$"com.android.quickstep.LauncherBackAnimationController$RemoteAnimationRunnerStub"
    private const val CLASS_WORKSPACE = "com.android.launcher3.Workspace"
    private const val CLASS_HOTSEAT = "com.android.launcher3.Hotseat"
    private const val CLASS_BASE_DEPTH_CONTROLLER = "com.android.quickstep.util.BaseDepthController"

    private const val RESTORE_DURATION_MS = 350L
    private const val SCALE_EPSILON = 0.001f
    private const val DEPTH_EPSILON = 0.001f
    private const val MIN_ACTIVE_ALPHA = 0.5f

    override val id: String = "FixPredictiveBackHomeScale"
    override val configSpec: ConfigSpec<ConfigSnapshot> =
        KeyedConfigSpec(Keys.Launcher.fixPredictiveBackHomeScale)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Launcher.fixPredictiveBackHomeScale]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Launcher.fixPredictiveBackHomeScale]) return
        val cl = ctx.classLoader
        val controllerCls = HookHelpers.clazz(cl, CLASS_CONTROLLER) ?: run {
            HookLog.w(id, "target_class_miss class=$CLASS_CONTROLLER")
            return
        }
        val startTransitionMethod = HookHelpers.method(cl, CLASS_CONTROLLER, "startTransition") ?: run {
            HookLog.w(id, "target_method_miss target=$CLASS_CONTROLLER#startTransition")
            return
        }
        val tryStartMethod = HookHelpers.method(cl, CLASS_CONTROLLER, "tryStartBackAnimation")
        val onCancelFinishedMethod = HookHelpers.method(cl, CLASS_CONTROLLER, "onCancelFinished")
        val finishAnimationMethod = HookHelpers.method(cl, CLASS_CONTROLLER, "finishAnimation")
        val onAnimationCancelledMethod = HookHelpers.method(cl, CLASS_RUNNER_STUB, "onAnimationCancelled")

        Deopt.all(ctx.module, cl, CLASS_CONTROLLER, CLASS_CALLBACK_STUB, CLASS_RUNNER_STUB)

        val state = PluginState(ReflectionHandles(cl, controllerCls))
        ctx.onDispose { state.dispose() }

        tryStartMethod?.let { method ->
            ctx.hook(method).intercept { chain ->
                chain.thisObject?.let { state.cancelRestoreAnimator(it) }
                chain.proceed()
            }
        }

        ctx.hook(startTransitionMethod).intercept { chain ->
            val controller = chain.thisObject ?: return@intercept chain.proceed()
            val wasBackInProgress = state.handles.getBackInProgress(controller)
            state.setInStartTransition(controller, true)
            val result = try {
                chain.proceed()
            } finally {
                state.setInStartTransition(controller, false)
            }
            if (config.value[Keys.Launcher.fixPredictiveBackHomeScale]) {
                if (wasBackInProgress) {
                    state.maybeStartRestoreAnimation(controller)
                } else {
                    state.ensureRestoredIfIdle(controller, restoreDepth = false)
                }
            }
            result
        }

        onCancelFinishedMethod?.let { method ->
            ctx.hook(method).intercept { chain ->
                val result = chain.proceed()
                val controller = chain.thisObject
                if (controller != null && config.value[Keys.Launcher.fixPredictiveBackHomeScale]) {
                    state.ensureRestoredIfIdle(controller, restoreDepth = false)
                }
                result
            }
        }

        finishAnimationMethod?.let { method ->
            ctx.hook(method).intercept { chain ->
                val result = chain.proceed()
                val controller = chain.thisObject
                if (controller != null && config.value[Keys.Launcher.fixPredictiveBackHomeScale]) {
                    state.ensureRestoredIfIdle(controller, restoreDepth = false)
                }
                result
            }
        }

        onAnimationCancelledMethod?.let { method ->
            ctx.hook(method).intercept { chain ->
                val result = chain.proceed()
                val stub = chain.thisObject
                if (stub != null && config.value[Keys.Launcher.fixPredictiveBackHomeScale]) {
                    state.handles.getControllerFromStub(stub)?.let { controller ->
                        state.runOnMainThread {
                            state.ensureRestoredIfIdle(controller, restoreDepth = false)
                        }
                    }
                }
                result
            }
        }
    }

    private class PluginState(val handles: ReflectionHandles) {
        private val lock = Any()
        private val mainHandler = Handler(Looper.getMainLooper())
        private val activeAnimators = WeakHashMap<Any, Animator>()
        private val inStartTransition = WeakHashMap<Any, Boolean>()
        private val restoreInterpolator: Interpolator = PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f)

        @Volatile
        private var disposed = false

        fun runOnMainThread(action: () -> Unit) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                action()
            } else {
                mainHandler.post { if (!disposed) action() }
            }
        }

        fun setInStartTransition(controller: Any, active: Boolean) {
            synchronized(lock) {
                if (active) {
                    inStartTransition[controller] = true
                } else {
                    inStartTransition.remove(controller)
                }
            }
        }

        fun cancelRestoreAnimator(controller: Any) {
            val running = synchronized(lock) { activeAnimators.remove(controller) } ?: return
            runOnMainThread { running.cancel() }
        }

        fun maybeStartRestoreAnimation(controller: Any) {
            runOnMainThread {
                if (disposed) return@runOnMainThread
                val launcher = handles.getLauncher(controller) ?: return@runOnMainThread
                if ((launcher as? Activity)?.isDestroyed == true) return@runOnMainThread
                val workspace = handles.getWorkspace(launcher) ?: return@runOnMainThread
                // If an external reveal animation already hid alpha to 0, do not interfere.
                if (workspace.alpha < MIN_ACTIVE_ALPHA) return@runOnMainThread
                val hotseat = handles.getHotseat(launcher)
                val startScale = minOf(workspace.scaleX, hotseat?.scaleX ?: workspace.scaleX)
                if (startScale >= 1.0f - SCALE_EPSILON) return@runOnMainThread

                val startDepth = handles.getStateDepth(launcher)?.takeIf { it > DEPTH_EPSILON }
                val shouldRestoreDepth = startDepth != null

                cancelRestoreAnimator(controller)

                val animator = ValueAnimator.ofFloat(0.0f, 1.0f).apply {
                    duration = RESTORE_DURATION_MS
                    interpolator = restoreInterpolator
                    addUpdateListener { anim ->
                        if (disposed) return@addUpdateListener
                        val fraction = anim.animatedValue as Float
                        val scale = startScale + (1.0f - startScale) * fraction
                        handles.applyScale(controller, launcher, scale)
                        if (startDepth != null) {
                            handles.setStateDepth(launcher, startDepth * (1.0f - fraction))
                        }
                    }
                    addListener(
                        object : AnimatorListenerAdapter() {
                            private var cancelled = false

                            override fun onAnimationCancel(animation: Animator) {
                                cancelled = true
                                synchronized(lock) {
                                    if (activeAnimators[controller] === animation) {
                                        activeAnimators.remove(controller)
                                    }
                                }
                            }

                            override fun onAnimationEnd(animation: Animator) {
                                val isCurrent = synchronized(lock) {
                                    if (activeAnimators[controller] === animation) {
                                        activeAnimators.remove(controller)
                                        true
                                    } else {
                                        false
                                    }
                                }
                                // Never write 1.0f when cancelled (e.g., preempted by a new tryStartBackAnimation).
                                if (!cancelled && isCurrent && !disposed) {
                                    handles.applyScale(controller, launcher, 1.0f)
                                    if (shouldRestoreDepth) {
                                        handles.setStateDepth(launcher, 0.0f)
                                    }
                                }
                            }
                        },
                    )
                }
                synchronized(lock) {
                    activeAnimators[controller] = animator
                }
                animator.start()
                HookLog.d(
                    id,
                    "restore_start startScale=$startScale startDepth=$startDepth restoreDepth=$shouldRestoreDepth",
                )
            }
        }

        fun ensureRestoredIfIdle(controller: Any, restoreDepth: Boolean) {
            if (disposed) return
            val busy = synchronized(lock) {
                inStartTransition[controller] == true || activeAnimators[controller]?.isRunning == true
            }
            if (busy) return
            val launcher = handles.getLauncher(controller) ?: return
            if ((launcher as? Activity)?.isDestroyed == true) return
            val workspace = handles.getWorkspace(launcher) ?: return
            if (workspace.alpha < MIN_ACTIVE_ALPHA) return
            val hotseat = handles.getHotseat(launcher)
            val needsScaleReset =
                workspace.scaleX < 1.0f - SCALE_EPSILON ||
                    workspace.scaleY < 1.0f - SCALE_EPSILON ||
                    (hotseat != null && (hotseat.scaleX < 1.0f - SCALE_EPSILON || hotseat.scaleY < 1.0f - SCALE_EPSILON))
            if (needsScaleReset) {
                handles.applyScale(controller, launcher, 1.0f)
            }
            if (restoreDepth) {
                val depth = handles.getStateDepth(launcher)
                if (depth != null && depth > DEPTH_EPSILON) {
                    handles.setStateDepth(launcher, 0.0f)
                }
            }
        }

        fun dispose() {
            disposed = true
            val toCancel = synchronized(lock) {
                val list = activeAnimators.values.toList()
                activeAnimators.clear()
                inStartTransition.clear()
                list
            }
            if (toCancel.isEmpty()) return
            if (Looper.myLooper() == Looper.getMainLooper()) {
                toCancel.forEach { it.cancel() }
            } else {
                mainHandler.post { toCancel.forEach { it.cancel() } }
            }
        }
    }

    private class ReflectionHandles(cl: ClassLoader, controllerCls: Class<*>) {
        private val mLauncherField: Field? = findField(controllerCls, "mLauncher")
        private val mBackInProgressField: Field? = findField(controllerCls, "mBackInProgress")
        private val setLauncherScaleMethod: Method? =
            HookHelpers.method(cl, CLASS_CONTROLLER, "setLauncherScale", Float::class.javaPrimitiveType!!)
        private val runnerControllerRefField: Field? =
            HookHelpers.clazz(cl, CLASS_RUNNER_STUB)?.let { findField(it, "mControllerRef") }

        private val workspaceCls: Class<*>? = HookHelpers.clazz(cl, CLASS_WORKSPACE)
        private val hotseatCls: Class<*>? = HookHelpers.clazz(cl, CLASS_HOTSEAT)
        private val baseDepthControllerCls: Class<*>? = HookHelpers.clazz(cl, CLASS_BASE_DEPTH_CONTROLLER)
        private val stateDepthField: Field? = baseDepthControllerCls?.let { findField(it, "stateDepth") }

        @Volatile
        private var launcherAccessors: LauncherAccessors? = null

        @Volatile
        private var stateDepthAccessors: StateDepthAccessors? = null

        @Volatile
        private var loggedDepthMiss = false

        fun getBackInProgress(controller: Any): Boolean =
            runCatching { mBackInProgressField?.getBoolean(controller) == true }.getOrDefault(false)

        fun getLauncher(controller: Any): Any? =
            runCatching { mLauncherField?.get(controller) }.getOrNull()

        fun getControllerFromStub(stub: Any): Any? =
            runCatching { (runnerControllerRefField?.get(stub) as? WeakReference<*>)?.get() }.getOrNull()

        fun getWorkspace(launcher: Any): View? =
            ensureLauncherAccessors(launcher.javaClass).workspace?.get(launcher) as? View

        fun getHotseat(launcher: Any): View? =
            ensureLauncherAccessors(launcher.javaClass).hotseat?.get(launcher) as? View

        fun applyScale(controller: Any, launcher: Any, scale: Float) {
            val m = setLauncherScaleMethod
            if (m != null) {
                val ok = runCatching { m.invoke(controller, scale) }.isSuccess
                if (ok) return
            }
            getWorkspace(launcher)?.apply {
                scaleX = scale
                scaleY = scale
            }
            getHotseat(launcher)?.apply {
                scaleX = scale
                scaleY = scale
            }
        }

        fun getStateDepth(launcher: Any): Float? {
            val propObj = resolveStateDepthObject(launcher) ?: return null
            return ensureStateDepthAccessors(propObj.javaClass)?.get(propObj)
        }

        fun setStateDepth(launcher: Any, value: Float) {
            val propObj = resolveStateDepthObject(launcher) ?: return
            ensureStateDepthAccessors(propObj.javaClass)?.set(propObj, value)
        }

        private fun resolveStateDepthObject(launcher: Any): Any? {
            val depthController = ensureLauncherAccessors(launcher.javaClass).depthController?.get(launcher)
            if (depthController == null) {
                if (!loggedDepthMiss && baseDepthControllerCls != null) {
                    loggedDepthMiss = true
                    HookLog.d(id, "depth_controller_unavailable launcher=${launcher.javaClass.name}")
                }
                return null
            }
            return runCatching { stateDepthField?.get(depthController) }.getOrNull()
        }

        private fun ensureLauncherAccessors(launcherCls: Class<*>): LauncherAccessors {
            launcherAccessors?.let { return it }
            val resolved = LauncherAccessors(
                workspace = workspaceCls?.let { findMemberAccessor(launcherCls, it, exactMatch = true) },
                hotseat = hotseatCls?.let { findMemberAccessor(launcherCls, it, exactMatch = true) },
                depthController = baseDepthControllerCls?.let {
                    findMemberAccessor(launcherCls, it, exactMatch = false)
                },
            )
            launcherAccessors = resolved
            return resolved
        }

        private fun ensureStateDepthAccessors(propCls: Class<*>): StateDepthAccessors? {
            stateDepthAccessors?.let { return it }
            val multiProp = propCls.enclosingClass?.let { enclosing ->
                runCatching {
                    enclosing.getDeclaredField("MULTI_PROPERTY_VALUE").apply { isAccessible = true }.get(null)
                }.getOrNull()
            }

            @Suppress("UNCHECKED_CAST")
            val floatProp = multiProp as? FloatProperty<Any>
            val resolved = if (floatProp != null) {
                StateDepthAccessors.ByProperty(floatProp)
            } else {
                val getter = propCls.declaredMethods.singleOrNull { m ->
                    !m.isBridge && !m.isSynthetic && m.parameterCount == 0 && m.returnType == Float::class.javaPrimitiveType
                }?.apply { isAccessible = true }
                val setter = propCls.declaredMethods.singleOrNull { m ->
                    !m.isBridge &&
                        !m.isSynthetic &&
                        m.parameterCount == 1 &&
                        m.parameterTypes[0] == Float::class.javaPrimitiveType &&
                        m.returnType == Void.TYPE
                }?.apply { isAccessible = true }
                if (getter != null && setter != null) {
                    StateDepthAccessors.ByMethods(getter, setter)
                } else {
                    if (!loggedDepthMiss) {
                        loggedDepthMiss = true
                        HookLog.d(id, "state_depth_accessor_miss cls=${propCls.name}")
                    }
                    null
                }
            }
            stateDepthAccessors = resolved
            return resolved
        }

        private fun findField(cls: Class<*>, name: String): Field? {
            var c: Class<*>? = cls
            while (c != null && c != Any::class.java) {
                try {
                    return c.getDeclaredField(name).apply { isAccessible = true }
                } catch (_: NoSuchFieldException) {
                    c = c.superclass
                } catch (_: Throwable) {
                    return null
                }
            }
            return null
        }

        private fun findMemberAccessor(
            ownerCls: Class<*>,
            targetCls: Class<*>,
            exactMatch: Boolean,
        ): MemberAccessor? {
            fun matches(candidate: Class<*>): Boolean =
                if (exactMatch) candidate == targetCls else targetCls.isAssignableFrom(candidate)

            val methods = mutableListOf<Method>()
            var c: Class<*>? = ownerCls
            while (c != null && c != Activity::class.java && c != Any::class.java) {
                c.declaredMethods.filterTo(methods) { m ->
                    !m.isBridge && !m.isSynthetic && m.parameterCount == 0 && matches(m.returnType)
                }
                c = c.superclass
            }
            val chosenMethod = methods.firstOrNull { Modifier.isPublic(it.modifiers) } ?: methods.firstOrNull()
            if (chosenMethod != null) {
                chosenMethod.isAccessible = true
                return MemberAccessor.ByMethod(chosenMethod)
            }

            c = ownerCls
            while (c != null && c != Activity::class.java && c != Any::class.java) {
                val field = c.declaredFields.firstOrNull { f -> !f.isSynthetic && matches(f.type) }
                if (field != null) {
                    field.isAccessible = true
                    return MemberAccessor.ByField(field)
                }
                c = c.superclass
            }
            return null
        }
    }

    private sealed interface MemberAccessor {
        fun get(owner: Any): Any?

        class ByMethod(private val method: Method) : MemberAccessor {
            override fun get(owner: Any): Any? = runCatching { method.invoke(owner) }.getOrNull()
        }

        class ByField(private val field: Field) : MemberAccessor {
            override fun get(owner: Any): Any? = runCatching { field.get(owner) }.getOrNull()
        }
    }

    private sealed interface StateDepthAccessors {
        fun get(propObj: Any): Float?
        fun set(propObj: Any, value: Float)

        class ByProperty(private val property: FloatProperty<Any>) : StateDepthAccessors {
            override fun get(propObj: Any): Float? = runCatching { property.get(propObj) }.getOrNull()
            override fun set(propObj: Any, value: Float) {
                runCatching { property.setValue(propObj, value) }
            }
        }

        class ByMethods(private val getter: Method, private val setter: Method) : StateDepthAccessors {
            override fun get(propObj: Any): Float? = runCatching { getter.invoke(propObj) as? Float }.getOrNull()
            override fun set(propObj: Any, value: Float) {
                runCatching { setter.invoke(propObj, value) }
            }
        }
    }

    private class LauncherAccessors(
        val workspace: MemberAccessor?,
        val hotseat: MemberAccessor?,
        val depthController: MemberAccessor?,
    )
}
