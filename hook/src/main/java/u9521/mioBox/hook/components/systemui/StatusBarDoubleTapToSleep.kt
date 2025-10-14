package u9521.mioBox.hook.components.systemui

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.abs

/** Hot-reloadable status bar double-tap to sleep. */
object StatusBarDoubleTapToSleep : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "StatusBarDoubleTapToSleep"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.SystemUI.doubleTapToSleep)

    private const val STATUS_BAR_VIEW_CLASS = "com.android.systemui.statusbar.phone.PhoneStatusBarView"
    private const val DOUBLE_TAP_TIMEOUT_MS = 250L
    private const val DOUBLE_TAP_SLOP_PX = 100f

    private class TapState(
        var lastDownTime: Long = 0L,
        var lastDownX: Float = 0f,
        var lastDownY: Float = 0f,
    )

    private val stateLock = Any()
    private val tapStates = WeakHashMap<View, TapState>()

    @Volatile
    private var goToSleepMethod: Method? = null

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.SystemUI.doubleTapToSleep]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.SystemUI.doubleTapToSleep]) return
        val dispatchMethod = HookHelpers.method(
            ctx.classLoader,
            STATUS_BAR_VIEW_CLASS,
            "dispatchTouchEvent",
            MotionEvent::class.java,
        ) ?: run {
            HookLog.w(id, "target_method_miss target=$STATUS_BAR_VIEW_CLASS#dispatchTouchEvent")
            return
        }

        // Register before hook so EffectScope LIFO unhooks first, then clears tap state.
        ctx.onDispose {
            synchronized(stateLock) {
                tapStates.clear()
            }
        }

        ctx.hook(dispatchMethod).intercept { chain ->
            val view = chain.thisObject as? View
            val event = chain.args.firstOrNull() as? MotionEvent
            if (view != null && event != null && event.actionMasked == MotionEvent.ACTION_DOWN && event.pointerCount == 1) {
                val now = SystemClock.uptimeMillis()
                val x = event.x
                val y = event.y
                val triggered = synchronized(stateLock) {
                    val state = tapStates.getOrPut(view) { TapState() }
                    val isDoubleTap = state.lastDownTime > 0L &&
                        now - state.lastDownTime < DOUBLE_TAP_TIMEOUT_MS &&
                        abs(x - state.lastDownX) < DOUBLE_TAP_SLOP_PX &&
                        abs(y - state.lastDownY) < DOUBLE_TAP_SLOP_PX
                    if (isDoubleTap) {
                        // Reset so a triple tap does not trigger sleep twice.
                        state.lastDownTime = 0L
                        true
                    } else {
                        state.lastDownTime = now
                        state.lastDownX = x
                        state.lastDownY = y
                        false
                    }
                }
                if (triggered) {
                    goToSleep(view)
                }
            }
            chain.proceed()
        }
    }

    private fun goToSleep(view: View) {
        runCatching {
            val pm = view.context.getSystemService(Context.POWER_SERVICE)
                ?: error("PowerManager unavailable")
            val method = goToSleepMethod ?: pm.javaClass
                .getMethod("goToSleep", java.lang.Long.TYPE)
                .also { goToSleepMethod = it }
            method.invoke(pm, SystemClock.uptimeMillis())
        }.onFailure {
            HookLog.w(id, "go_to_sleep_failed", it)
        }
    }
}
