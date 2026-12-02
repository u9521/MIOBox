package u9521.mioBox.hook.components.systemui

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.Disposer
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.ReadOnlySignal
import java.lang.reflect.Method
import java.util.WeakHashMap
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/** Overrides the one-handed mode vertical offset ratio. */
object SingleHandModeOffset : FeaturePlugin<SingleHandModeOffset.Config> {
    data class Config(
        val enabled: Boolean,
        val offsetFraction: Float,
    )

    override val id: String = "SingleHandModeOffset"
    override val configSpec: ConfigSpec<Config> = object : ConfigSpec<Config> {
        override fun project(snapshot: ConfigSnapshot): Config = Config(
            enabled = snapshot[Keys.SystemUI.aospSinglehandmodeAdjust],
            offsetFraction = snapshot[Keys.SystemUI.aospSinglehandmodeOffsetPercent].coerceIn(10, 80) / 100f,
        )

        override fun needsRemount(oldConfig: Config, newConfig: Config): Boolean = false
    }

    override fun isEnabled(config: Config): Boolean = config.enabled

    private const val CLS_ONE_HANDED_CONTROLLER = "com.android.wm.shell.onehanded.OneHandedController"
    private const val CLS_ONE_HANDED_CONTROLLER_ZTE = "com.zte.feature.onehanded.OneHandedControllerZte"
    private const val CLS_ONE_HANDED_TUTORIAL_HANDLER = "com.android.wm.shell.onehanded.OneHandedTutorialHandler"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val stateLock = Any()
    private val generation = AtomicInteger(0)

    @Volatile
    private var mountDisposed = false

    /** Tracks controllers whose mOffSetFraction was modified for restore on dispose. */
    private val originalFractions = WeakHashMap<Any, Float>()

    /** Tracks tutorial handlers whose mTutorialHeightRatio was modified for restore on dispose. */
    private val originalTutorialRatios = WeakHashMap<Any, Float>()

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<Config>) {
        mountDisposed = false
        val mountGen = generation.incrementAndGet()
        var subscription: Disposer? = null

        // Registered before hooks so EffectScope LIFO unhooks everything before restoring stock state.
        ctx.onDispose {
            val disposeGen = generation.incrementAndGet()
            mountDisposed = true
            subscription?.dispose()
            subscription = null

            val controllerSnapshot: List<Pair<Any, Float>>
            val tutorialSnapshot: MutableMap<Any, Float>
            synchronized(stateLock) {
                controllerSnapshot = originalFractions.entries.map { it.key to it.value }
                tutorialSnapshot = HashMap(originalTutorialRatios)
                originalFractions.clear()
                originalTutorialRatios.clear()
            }

            controllerSnapshot.forEach { (controller, origFraction) ->
                val handler = HookHelpers.getField(controller, "mTutorialHandler")
                val origTutorialRatio = if (handler != null) tutorialSnapshot.remove(handler) else null
                dispatchToController(controller) {
                    if (generation.get() == disposeGen) {
                        applyFractionToController(
                            controller = controller,
                            fraction = origFraction,
                            syncActive = true,
                            tutorialFraction = origTutorialRatio ?: origFraction,
                        )
                    }
                }
            }
            tutorialSnapshot.forEach { (handler, origRatio) ->
                mainHandler.post {
                    if (generation.get() == disposeGen) {
                        applyFractionToTutorial(handler, origRatio, updateAttachedView = true)
                    }
                }
            }
        }

        installHooks(ctx, config)
        discoverExistingController(ctx.classLoader, config.value.offsetFraction, mountGen)

        val sub = config.observe { next ->
            val controllers: List<Any>
            val tutorials: List<Any>
            synchronized(stateLock) {
                if (mountDisposed || generation.get() != mountGen) return@observe
                controllers = originalFractions.keys.toList()
                tutorials = originalTutorialRatios.keys.toList()
            }

            val handledTutorials = HashSet<Any>()
            controllers.forEach { controller ->
                HookHelpers.getField(controller, "mTutorialHandler")?.let { handledTutorials.add(it) }
                dispatchToController(controller) {
                    if (!mountDisposed && generation.get() == mountGen) {
                        applyFractionToController(controller, next.offsetFraction, syncActive = true)
                    }
                }
            }
            tutorials.filter { it !in handledTutorials }.forEach { handler ->
                mainHandler.post {
                    if (!mountDisposed && generation.get() == mountGen) {
                        applyFractionToTutorial(handler, next.offsetFraction, updateAttachedView = true)
                    }
                }
            }
        }
        subscription = sub
        if (mountDisposed) {
            sub.dispose()
        }
    }

    private fun installHooks(ctx: FeatureContext, config: ReadOnlySignal<Config>) {
        val cl = ctx.classLoader

        Deopt.method(ctx.module, cl, CLS_ONE_HANDED_CONTROLLER_ZTE, $$"startAospOneHanded$lambda$0")

        HookHelpers.method(cl, CLS_ONE_HANDED_CONTROLLER, "startOneHanded")?.let { m ->
            ctx.hook(m).intercept { chain ->
                chain.thisObject?.let { controller ->
                    trackController(controller)
                    applyFractionToController(controller, config.value.offsetFraction, syncActive = false)
                }
                chain.proceed()
            }
        } ?: HookLog.w(id, "method_missing target=$CLS_ONE_HANDED_CONTROLLER#startOneHanded")

        HookHelpers.clazz(cl, CLS_ONE_HANDED_CONTROLLER)?.let { controllerCls ->
            controllerCls.declaredConstructors.forEach { ctor ->
                ctx.hook(ctor).intercept { chain ->
                    val result = chain.proceed()
                    if (!mountDisposed) {
                        chain.thisObject?.let { controller ->
                            trackController(controller)
                            applyFractionToController(controller, config.value.offsetFraction, syncActive = false)
                        }
                    }
                    result
                }
            }
        } ?: HookLog.w(id, "class_missing target=$CLS_ONE_HANDED_CONTROLLER")

        HookHelpers.methodsNamed(cl, CLS_ONE_HANDED_TUTORIAL_HANDLER, "onDisplayChanged")
            .firstOrNull { it.parameterCount == 1 }
            ?.let { m ->
                ctx.hook(m).intercept { chain ->
                    chain.thisObject?.let { handler ->
                        trackTutorialHandler(handler)
                        HookHelpers.setField(handler, "mTutorialHeightRatio", config.value.offsetFraction)
                    }
                    chain.proceed()
                }
            } ?: HookLog.w(id, "method_missing target=$CLS_ONE_HANDED_TUTORIAL_HANDLER#onDisplayChanged")

        HookHelpers.method(cl, CLS_ONE_HANDED_TUTORIAL_HANDLER, "getTutorialTargetLayoutParams")?.let { m ->
            ctx.hook(m).intercept { chain ->
                val handler = chain.thisObject
                val fraction = config.value.offsetFraction
                if (handler != null) {
                    trackTutorialHandler(handler)
                    HookHelpers.setField(handler, "mTutorialHeightRatio", fraction)
                }
                val result = chain.proceed()
                val lp = result as? WindowManager.LayoutParams
                val bounds = handler?.let { HookHelpers.getField(it, "mDisplayBounds") as? Rect }
                if (handler != null && lp != null && bounds != null && bounds.height() > 0) {
                    val height = (bounds.height() * fraction).roundToInt()
                    lp.height = height
                    HookHelpers.setField(handler, "mTutorialAreaHeight", height)
                    HookHelpers.setField(handler, "mAlphaTransitionStart", height * 0.6f)
                }
                result
            }
        } ?: HookLog.w(id, "method_missing target=$CLS_ONE_HANDED_TUTORIAL_HANDLER#getTutorialTargetLayoutParams")
    }

    private fun discoverExistingController(cl: ClassLoader, fraction: Float, expectedGen: Int) {
        val zteCls = HookHelpers.clazz(cl, CLS_ONE_HANDED_CONTROLLER_ZTE) ?: return
        val controller = runCatching {
            zteCls.getDeclaredField("instance").apply { isAccessible = true }.get(null)
        }
            .onFailure { HookLog.d(id, "zte_instance_miss err=${it.javaClass.simpleName}") }
            .getOrNull() ?: return
        trackController(controller)
        dispatchToController(controller) {
            if (!mountDisposed && generation.get() == expectedGen) {
                applyFractionToController(controller, fraction, syncActive = true)
            }
        }
    }

    private fun trackController(controller: Any) {
        synchronized(stateLock) {
            if (mountDisposed) return
            if (!originalFractions.containsKey(controller)) {
                (HookHelpers.getField(controller, "mOffSetFraction") as? Float)?.let { orig ->
                    originalFractions[controller] = orig
                }
            }
        }
        HookHelpers.getField(controller, "mTutorialHandler")?.let { trackTutorialHandler(it) }
    }

    private fun trackTutorialHandler(handler: Any) {
        synchronized(stateLock) {
            if (mountDisposed) return
            if (!originalTutorialRatios.containsKey(handler)) {
                (HookHelpers.getField(handler, "mTutorialHeightRatio") as? Float)?.let { orig ->
                    originalTutorialRatios[handler] = orig
                }
            }
        }
    }

    private fun dispatchToController(controller: Any, action: () -> Unit) {
        val executor = HookHelpers.getField(controller, "mMainExecutor") as? Executor
        if (executor != null) {
            runCatching { executor.execute(action) }
                .onFailure {
                    HookLog.w(id, "main_executor_dispatch_failed", it)
                    mainHandler.post(action)
                }
        } else {
            mainHandler.post(action)
        }
    }

    private fun applyFractionToController(
        controller: Any,
        fraction: Float,
        syncActive: Boolean,
        tutorialFraction: Float = fraction,
    ) {
        HookHelpers.setField(controller, "mOffSetFraction", fraction)
        HookHelpers.getField(controller, "mTutorialHandler")?.let { handler ->
            applyFractionToTutorial(handler, tutorialFraction, updateAttachedView = syncActive)
        }
        if (!syncActive) return

        runCatching {
            val state = HookHelpers.getField(controller, "mState") ?: return@runCatching
            val isInOneHanded = (findMethod(state.javaClass, "isInOneHanded")
                ?: error("isInOneHanded not found"))
                .invoke(state) as? Boolean ?: false
            val isTransitioning = (findMethod(state.javaClass, "isTransitioning")
                ?: error("isTransitioning not found"))
                .invoke(state) as? Boolean ?: true
            if (!isInOneHanded || isTransitioning) return@runCatching

            val organizer = HookHelpers.getField(controller, "mDisplayAreaOrganizer") ?: return@runCatching
            val displayLayout = (findMethod(organizer.javaClass, "getDisplayLayout")
                ?: error("getDisplayLayout not found"))
                .invoke(organizer) ?: return@runCatching
            val isLandscape = (findMethod(displayLayout.javaClass, "isLandscape")
                ?: error("isLandscape not found"))
                .invoke(displayLayout) as? Boolean ?: false
            val height = (findMethod(displayLayout.javaClass, "height")
                ?: error("height not found"))
                .invoke(displayLayout) as? Int ?: 0
            if (isLandscape || height <= 0) return@runCatching

            val newOffsetPx = (height * fraction).roundToInt()
            (findMethod(organizer.javaClass, "resetWindowsOffset")
                ?: error("resetWindowsOffset not found"))
                .invoke(organizer)
            (findMethod(organizer.javaClass, "scheduleOffset", Integer.TYPE, Integer.TYPE)
                ?: error("scheduleOffset not found"))
                .invoke(organizer, 0, newOffsetPx)
        }.onFailure {
            HookLog.w(id, "sync_active_offset_failed", it)
        }
    }

    private fun applyFractionToTutorial(
        handler: Any,
        fraction: Float,
        updateAttachedView: Boolean,
    ) {
        HookHelpers.setField(handler, "mTutorialHeightRatio", fraction)
        val bounds = HookHelpers.getField(handler, "mDisplayBounds") as? Rect
        if (bounds != null && bounds.height() > 0) {
            val h = (bounds.height() * fraction).roundToInt()
            HookHelpers.setField(handler, "mTutorialAreaHeight", h)
            HookHelpers.setField(handler, "mAlphaTransitionStart", h * 0.6f)
        }
        if (!updateAttachedView) return

        val container = HookHelpers.getField(handler, "mTargetViewContainer") as? View
        val wm = HookHelpers.getField(handler, "mWindowManager") as? WindowManager
        if (container != null && container.isAttachedToWindow && wm != null) {
            runCatching {
                val getLp = findMethod(handler.javaClass, "getTutorialTargetLayoutParams")
                    ?: error("getTutorialTargetLayoutParams not found")
                val lp = getLp.invoke(handler) as? WindowManager.LayoutParams
                if (lp != null) {
                    wm.updateViewLayout(container, lp)
                }
            }.onFailure {
                HookLog.w(id, "tutorial_layout_update_failed", it)
            }
        }
    }

    private fun findMethod(startCls: Class<*>, name: String, vararg params: Class<*>): Method? {
        var c: Class<*>? = startCls
        while (c != null) {
            try {
                return c.getDeclaredMethod(name, *params).apply { isAccessible = true }
            } catch (_: NoSuchMethodException) {
                c = c.superclass
            } catch (t: Throwable) {
                HookLog.d(id, "method_miss cls=${startCls.name} method=$name err=${t.javaClass.simpleName}")
                return null
            }
        }
        return null
    }
}
