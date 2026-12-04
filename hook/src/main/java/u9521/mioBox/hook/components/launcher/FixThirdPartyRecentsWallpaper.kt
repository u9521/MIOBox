package u9521.mioBox.hook.components.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.SurfaceControl
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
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
import u9521.mioBox.hook.kernel.ReloadPolicy
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * com.zte.mifavor.launcher: restores the system Overview scrim translucency and background blur on
 * the fallback Recents screen when a third-party launcher owns the default home.
 *
 * `RecentsState#getScrimColor` returns the opaque theme scrim (`0xFF000000` / `0xFFFFFFFF`) instead of
 * the alpha-reduced color system Launcher uses in `OverviewState`, painting over the wallpaper.
 * `ScrimView#setBackgroundColor` is the single animation sink for the Recents scrim, so the AOSP
 * `SurfaceControl` background blur (`BaseDepthController` / `SplitActivity`) is replayed from there.
 */
object FixThirdPartyRecentsWallpaper : FeaturePlugin<ConfigSnapshot> {
    private const val CLASS_RECENTS_STATE = "com.android.quickstep.fallback.RecentsState"
    private const val CLASS_SCRIM_VIEW = "com.android.launcher3.views.ScrimView"
    private const val CLASS_RECENTS_ACTIVITY = "com.android.quickstep.RecentsActivity"
    private const val CLASS_FALLBACK_STATE_CONTROLLER =
        "com.android.quickstep.fallback.FallbackRecentsStateController"
    private const val CLASS_FALLBACK_ACTIVITY_INTERFACE = "com.android.quickstep.FallbackActivityInterface"
    private const val CLASS_FALLBACK_WINDOW_INTERFACE = "com.android.quickstep.FallbackWindowInterface"

    private const val SETTING_DISPLAY_GAUSSIAN_BLUR = "display_gaussian_blur"
    private const val PROP_DISABLE_BLUR = "persist.sysui.disableBlur"
    private const val RES_MAX_DEPTH_BLUR = "max_depth_blur_radius"
    private const val MAX_DEPTH_BLUR_FALLBACK_PX = 200
    private const val RESULT_ALPHA_BLUR = 51
    private const val RESULT_ALPHA_NO_BLUR = 76
    private const val RGB_MASK = 0x00FFFFFF
    private const val BLUR_ACTIVE_TTL_MS = 500L

    override val id: String = "FixThirdPartyRecentsWallpaper"
    override val reloadPolicy: ReloadPolicy = ReloadPolicy.HOT
    override val configSpec: ConfigSpec<ConfigSnapshot> =
        KeyedConfigSpec(Keys.Launcher.fixThirdPartyRecentsWallpaper)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Launcher.fixThirdPartyRecentsWallpaper]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Launcher.fixThirdPartyRecentsWallpaper]) return
        val cl = ctx.classLoader

        val getScrimColor = HookHelpers.method(cl, CLASS_RECENTS_STATE, "getScrimColor", Context::class.java)
        if (getScrimColor == null) {
            HookLog.w(id, "target_method_miss target=$CLASS_RECENTS_STATE#getScrimColor")
            return
        }
        val setBackgroundColor =
            HookHelpers.method(cl, CLASS_SCRIM_VIEW, "setBackgroundColor", Int::class.javaPrimitiveType!!)
        val onStop = HookHelpers.method(cl, CLASS_RECENTS_ACTIVITY, "onStop")

        // Fallback state/interface callers may inline getScrimColor, so deopt them too.
        Deopt.methods(ctx.module, cl, CLASS_RECENTS_STATE, "getScrimColor")
        Deopt.methods(ctx.module, cl, CLASS_SCRIM_VIEW, "setBackgroundColor")
        Deopt.methods(ctx.module, cl, CLASS_FALLBACK_STATE_CONTROLLER, "setProperties")
        Deopt.methods(ctx.module, cl, CLASS_FALLBACK_ACTIVITY_INTERFACE, "getOverviewScrimColorForState")
        Deopt.methods(ctx.module, cl, CLASS_FALLBACK_WINDOW_INTERFACE, "getOverviewScrimColorForState")

        val handles = if (setBackgroundColor != null) ReflectionHandles.resolve() else null
        val state = PluginState(handles)
        ctx.onDispose { state.dispose() }

        // Hook A: replace only the alpha channel, keeping the theme black/white RGB.
        ctx.hook(getScrimColor).intercept { chain ->
            val original = chain.proceed() as? Int ?: return@intercept 0
            if (original == 0) return@intercept 0
            val context = chain.args.getOrNull(0) as? Context
            val blurActive = context != null && state.refreshBlurActive(context)
            val alpha = if (blurActive) RESULT_ALPHA_BLUR else RESULT_ALPHA_NO_BLUR
            (original and RGB_MASK) or (alpha shl 24)
        }

        // Hook B: the single animation sink (ObjectAnimator / direct setter) for the Recents scrim.
        if (setBackgroundColor != null && handles != null) {
            ctx.hook(setBackgroundColor).intercept { chain ->
                val view = chain.thisObject as? View
                val color = chain.args.getOrNull(0) as? Int
                val ret = chain.proceed()
                if (view != null && color != null) {
                    state.onScrimColorChanged(view, color)
                }
                ret
            }
        } else {
            // Blur cannot run: keep the more opaque scrim so the wallpaper stays readable.
            state.markBlurUnavailable("missing_scrim_or_reflection_handles")
        }

        // Clear the blur when the Recents activity leaves the foreground.
        onStop?.let { method ->
            ctx.hook(method).intercept { chain ->
                val ret = chain.proceed()
                state.clearActivityImmediate(chain.thisObject as? Activity)
                ret
            }
        }
    }

    /** Resolved hidden-API handles for the SurfaceControl blur transaction. */
    private class ReflectionHandles(
        val viewGetViewRootImpl: Method,
        val viewRootGetSurfaceControl: Method,
        val txSetBackgroundBlurRadius: Method,
        val txSetOpaque: Method,
    ) {
        companion object {
            @SuppressLint("PrivateApi", "BlockedPrivateApi", "DiscouragedPrivateApi")
            fun resolve(): ReflectionHandles? {
                val viewGetViewRootImpl = runCatching {
                    View::class.java.getDeclaredMethod("getViewRootImpl").apply { isAccessible = true }
                }.getOrNull()
                val viewRootGetSurfaceControl = runCatching {
                    Class.forName("android.view.ViewRootImpl")
                        .getDeclaredMethod("getSurfaceControl")
                        .apply { isAccessible = true }
                }.getOrNull()
                val txCls = SurfaceControl.Transaction::class.java
                val txSetBackgroundBlurRadius = runCatching {
                    txCls.getDeclaredMethod(
                        "setBackgroundBlurRadius",
                        SurfaceControl::class.java,
                        Int::class.javaPrimitiveType!!,
                    ).apply { isAccessible = true }
                }.getOrNull()
                val txSetOpaque = runCatching {
                    txCls.getDeclaredMethod(
                        "setOpaque",
                        SurfaceControl::class.java,
                        Boolean::class.javaPrimitiveType!!,
                    ).apply { isAccessible = true }
                }.getOrNull()
                if (viewGetViewRootImpl == null ||
                    viewRootGetSurfaceControl == null ||
                    txSetBackgroundBlurRadius == null ||
                    txSetOpaque == null
                ) {
                    return null
                }
                return ReflectionHandles(
                    viewGetViewRootImpl,
                    viewRootGetSurfaceControl,
                    txSetBackgroundBlurRadius,
                    txSetOpaque,
                )
            }
        }
    }

    private class BlurState {
        var targetRadius: Int = 0
        var lastAppliedRadius: Int = Int.MIN_VALUE
        var lastSurface: WeakReference<SurfaceControl>? = null
        var attachListener: View.OnAttachStateChangeListener? = null
        var preDrawListener: ViewTreeObserver.OnPreDrawListener? = null
    }

    private class PluginState(private val handles: ReflectionHandles?) {
        private val mainHandler = Handler(Looper.getMainLooper())
        private val states = WeakHashMap<View, BlurState>()

        @Volatile
        private var disposed = false

        // Blur is assumed available until a reflection failure (or missing handles) proves otherwise.
        @Volatile
        private var blurHardwareFailed = false

        @Volatile
        private var hardwareFailureLogged = false

        // Resolved once and reused on every animation frame.
        @Volatile
        private var cachedMaxBlurPx = 0

        // Short TTL keeps Hook B IPC-free mid-animation; Hook A refreshes it on state changes.
        @Volatile
        private var blurActiveCache = false

        @Volatile
        private var blurActiveCacheAt = 0L

        fun markBlurUnavailable(reason: String) {
            blurHardwareFailed = true
            logHardwareFailure("blur_unavailable reason=$reason", null)
        }

        private fun degrade(t: Throwable) {
            blurHardwareFailed = true
            logHardwareFailure("blur_hardware_failed; falling back to no-blur scrim alpha", t)
        }

        private fun logHardwareFailure(message: String, t: Throwable?) {
            if (hardwareFailureLogged) return
            hardwareFailureLogged = true
            if (t != null) HookLog.w(id, message, t) else HookLog.w(id, message)
        }

        @SuppressLint("PrivateApi", "BlockedPrivateApi", "DiscouragedPrivateApi")
        private fun crossWindowBlurEnabled(context: Context): Boolean =
            runCatching {
                context.getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled == true
            }.getOrElse {
                runCatching {
                    val cls = Class.forName("android.view.CrossWindowBlurListeners", false, context.classLoader)
                    val inst = cls.getMethod("getInstance").invoke(null)
                    cls.getMethod("isCrossWindowBlurEnabled").invoke(inst) as? Boolean == true
                }.getOrDefault(false)
            }

        private fun blurDisabledByProperty(): Boolean = runCatching {
            systemPropertiesGetBoolean?.invoke(null, PROP_DISABLE_BLUR, false) as? Boolean == true
        }.getOrDefault(false)

        /** TTL-cached blur state for the animation hot path (no IPC / resource lookup per frame). */
        fun isBlurActive(context: Context): Boolean {
            if (blurHardwareFailed) return false
            val now = SystemClock.uptimeMillis()
            if (now - blurActiveCacheAt < BLUR_ACTIVE_TTL_MS) return blurActiveCache
            return refreshBlurActive(context)
        }

        /** Recomputes blur state now and refreshes the TTL cache; Hook A calls this on state changes. */
        fun refreshBlurActive(context: Context): Boolean {
            val globalBlur = runCatching {
                Settings.Global.getInt(context.contentResolver, SETTING_DISPLAY_GAUSSIAN_BLUR, 0)
            }.getOrDefault(0)
            val active = !blurHardwareFailed &&
                crossWindowBlurEnabled(context) &&
                globalBlur == 0 &&
                !blurDisabledByProperty()
            blurActiveCache = active
            blurActiveCacheAt = SystemClock.uptimeMillis()
            return active
        }

        @SuppressLint("DiscouragedApi")
        private fun resolveMaxBlurRadiusPx(context: Context): Int {
            val cached = cachedMaxBlurPx
            if (cached > 0) return cached
            val id = context.resources.getIdentifier(RES_MAX_DEPTH_BLUR, "integer", context.packageName)
            val value = if (id != 0) runCatching { context.resources.getInteger(id) }.getOrDefault(0) else 0
            val px = if (value > 0) value else MAX_DEPTH_BLUR_FALLBACK_PX
            cachedMaxBlurPx = px
            return px
        }

        private fun computeTargetRadius(context: Context, color: Int): Int {
            if (!isBlurActive(context)) return 0
            val progress = (Color.alpha(color) / RESULT_ALPHA_BLUR.toFloat()).coerceIn(0f, 1f)
            return (resolveMaxBlurRadiusPx(context) * progress).roundToInt()
        }

        fun onScrimColorChanged(view: View, color: Int) {
            if (disposed) return
            if (view.javaClass.name != CLASS_SCRIM_VIEW) return
            val activity = findActivity(view.context) ?: return
            if (activity.javaClass.name != CLASS_RECENTS_ACTIVITY) return
            val blurState = synchronized(states) { states.getOrPut(view) { BlurState() } }
            installAttachListener(view, blurState)
            blurState.targetRadius = computeTargetRadius(view.context, color)
            requestApply(view, blurState)
        }

        private fun requestApply(view: View, blurState: BlurState) {
            if (disposed || blurHardwareFailed) return
            if (tryApply(view, blurState)) {
                removePreDraw(view, blurState)
                return
            }
            installAttachListener(view, blurState)
            installPreDraw(view, blurState)
        }

        private fun tryApply(view: View, blurState: BlurState): Boolean {
            val h = handles ?: return false
            val root = runCatching { h.viewGetViewRootImpl.invoke(view) }.getOrNull() ?: return false
            val surface = runCatching { h.viewRootGetSurfaceControl.invoke(root) as? SurfaceControl }
                .getOrNull() ?: return false
            if (!surface.isValid) return false
            val radius = blurState.targetRadius
            if (blurState.lastSurface?.get() === surface && blurState.lastAppliedRadius == radius) return true
            if (!applyBlur(view, surface, radius, immediate = false)) return true
            blurState.lastSurface = WeakReference(surface)
            blurState.lastAppliedRadius = radius
            return true
        }

        /**
         * Applies [radius] blur to [surface]. When not [immediate], the transaction is handed to the
         * draw pipeline via [View.getRootSurfaceControl] (which consumes/merges it, so it must not be
         * closed). Otherwise it is applied immediately and closed, matching the AOSP convention.
         */
        private fun applyBlur(view: View, surface: SurfaceControl, radius: Int, immediate: Boolean): Boolean {
            val h = handles ?: return false
            val tx = SurfaceControl.Transaction()
            try {
                h.txSetBackgroundBlurRadius.invoke(tx, surface, radius)
                h.txSetOpaque.invoke(tx, surface, false)
            } catch (t: Throwable) {
                runCatching { tx.close() }
                degrade(t)
                return false
            }
            val rootSurfaceControl = if (immediate) null else runCatching { view.rootSurfaceControl }.getOrNull()
            if (rootSurfaceControl != null) {
                val consumed = try {
                    rootSurfaceControl.applyTransactionOnDraw(tx)
                } catch (t: Throwable) {
                    runCatching { tx.close() }
                    degrade(t)
                    return false
                }
                if (consumed) return true
                // Not attached: fall through to an immediate apply.
            }
            return try {
                tx.apply()
                true
            } catch (t: Throwable) {
                degrade(t)
                false
            } finally {
                runCatching { tx.close() }
            }
        }

        private fun clearViewImmediate(view: View, blurState: BlurState) {
            blurState.targetRadius = 0
            if (blurHardwareFailed) return
            val h = handles ?: return
            val root = runCatching { h.viewGetViewRootImpl.invoke(view) }.getOrNull() ?: return
            val surface = runCatching { h.viewRootGetSurfaceControl.invoke(root) as? SurfaceControl }
                .getOrNull() ?: return
            if (!surface.isValid) return
            if (applyBlur(view, surface, 0, immediate = true)) {
                blurState.lastSurface = WeakReference(surface)
                blurState.lastAppliedRadius = 0
            }
        }

        /** Clears the blur of every tracked view; used when the owning activity is unknown. */
        fun clearAllImmediate() {
            val snapshot = synchronized(states) { states.entries.map { it.key to it.value } }
            snapshot.forEach { (view, blurState) ->
                removePreDraw(view, blurState)
                clearViewImmediate(view, blurState)
            }
        }

        /** Clears only the tracked views owned by [activity], or all views when it is null. */
        fun clearActivityImmediate(activity: Activity?) {
            if (activity == null) {
                clearAllImmediate()
                return
            }
            val snapshot = synchronized(states) { states.entries.map { it.key to it.value } }
            snapshot.forEach { (view, blurState) ->
                if (findActivity(view.context) === activity) {
                    removePreDraw(view, blurState)
                    clearViewImmediate(view, blurState)
                }
            }
        }

        private fun installAttachListener(view: View, blurState: BlurState) {
            if (blurState.attachListener != null) return
            val listener = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    v.post {
                        requestApply(v, blurState)
                        v.invalidate()
                    }
                }

                override fun onViewDetachedFromWindow(v: View) {
                    onDetached(v, blurState)
                }
            }
            blurState.attachListener = listener
            view.addOnAttachStateChangeListener(listener)
        }

        private fun removeAttachListener(view: View, blurState: BlurState) {
            val listener = blurState.attachListener ?: return
            blurState.attachListener = null
            runCatching { view.removeOnAttachStateChangeListener(listener) }
        }

        private fun installPreDraw(view: View, blurState: BlurState) {
            if (blurState.preDrawListener != null) return
            val observer = runCatching { view.viewTreeObserver }.getOrNull() ?: return
            if (!observer.isAlive) return
            val listener = ViewTreeObserver.OnPreDrawListener {
                if (tryApply(view, blurState)) removePreDraw(view, blurState)
                true
            }
            blurState.preDrawListener = listener
            observer.addOnPreDrawListener(listener)
        }

        private fun removePreDraw(view: View, blurState: BlurState) {
            val listener = blurState.preDrawListener ?: return
            blurState.preDrawListener = null
            runCatching {
                val observer = view.viewTreeObserver
                if (observer.isAlive) observer.removeOnPreDrawListener(listener)
            }
        }

        private fun onDetached(view: View, blurState: BlurState) {
            removePreDraw(view, blurState)
            removeAttachListener(view, blurState)
            blurState.lastSurface = null
            blurState.lastAppliedRadius = Int.MIN_VALUE
            synchronized(states) { if (states[view] === blurState) states.remove(view) }
        }

        fun dispose() {
            disposed = true
            if (Looper.myLooper() == Looper.getMainLooper()) {
                doDispose()
            } else {
                mainHandler.post { doDispose() }
            }
        }

        private fun doDispose() {
            val snapshot = synchronized(states) {
                val entries = states.entries.map { it.key to it.value }
                states.clear()
                entries
            }
            snapshot.forEach { (view, blurState) ->
                removePreDraw(view, blurState)
                removeAttachListener(view, blurState)
                clearViewImmediate(view, blurState)
            }
        }

        @SuppressLint("PrivateApi", "BlockedPrivateApi", "DiscouragedPrivateApi")
        private val systemPropertiesGetBoolean: Method? = runCatching {
            Class.forName("android.os.SystemProperties")
                .getMethod("getBoolean", String::class.java, Boolean::class.javaPrimitiveType!!)
        }.getOrNull()
    }

    private fun findActivity(context: Context): Activity? {
        var current: Context = context
        var depth = 0
        while (depth < 10) {
            if (current is Activity) return current
            if (current is ContextWrapper) {
                current = current.baseContext
                depth++
            } else {
                return null
            }
        }
        return null
    }
}
