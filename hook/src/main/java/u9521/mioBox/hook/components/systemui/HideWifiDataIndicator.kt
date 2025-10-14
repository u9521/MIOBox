package u9521.mioBox.hook.components.systemui

import android.os.Handler
import android.os.Looper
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
import java.util.concurrent.atomic.AtomicInteger

/** Hot-reloadable hiding of Wi-Fi up/down data activity indicators in status bar. */
object HideWifiDataIndicator : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "HideWifiDataIndicator"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.SystemUI.hideWifiDataIndicator)

    private const val WIFI_VIEW_CLASS = "com.android.systemui.statusbar.StatusBarWifiView"
    private const val WIFI_STATE_CLASS = "com.android.systemui.statusbar.phone.StatusBarSignalPolicy\$WifiIconState"
    private val INDICATOR_FIELDS = arrayOf("mIn", "mOut", "mInoutContainer")

    private val mainHandler = Handler(Looper.getMainLooper())
    private val generation = AtomicInteger(0)

    // MFV initViewState only swaps drawables on mIn without resetting visibility, so cache originals.
    private val originalVisibilities = WeakHashMap<View, Int>()

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.SystemUI.hideWifiDataIndicator]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.SystemUI.hideWifiDataIndicator]) return

        val mountGen = generation.incrementAndGet()
        val cl = ctx.classLoader
        val refreshMethod = HookHelpers.method(cl, WIFI_VIEW_CLASS, "refreshWifiView")

        // Register cleanup before hooks so EffectScope LIFO unhooks first, then restores visibility.
        ctx.onDispose {
            val disposeGen = generation.incrementAndGet()
            postOrRunOnMain(mainHandler) {
                if (generation.get() == disposeGen) {
                    restoreAll(cl, refreshMethod)
                }
            }
        }

        val initMethod = HookHelpers.method(cl, WIFI_VIEW_CLASS, "initViewState")
        if (initMethod == null) {
            HookLog.w(id, "target_method_miss target=$WIFI_VIEW_CLASS#initViewState")
        } else {
            ctx.hook(initMethod).intercept { chain ->
                val r = chain.proceed()
                (chain.thisObject as? View)?.let { view ->
                    postOrRunOnMain(mainHandler) {
                        if (generation.get() == mountGen) {
                            hideIndicators(view)
                        }
                    }
                }
                r
            }
        }

        val wifiStateCls = HookHelpers.clazz(cl, WIFI_STATE_CLASS)
        val updateMethod = wifiStateCls?.let {
            HookHelpers.method(cl, WIFI_VIEW_CLASS, "updateState", it)
        }
        if (updateMethod == null) {
            HookLog.w(id, "target_method_miss target=$WIFI_VIEW_CLASS#updateState")
        } else {
            ctx.hook(updateMethod).intercept { chain ->
                val r = chain.proceed()
                (chain.thisObject as? View)?.let { view ->
                    postOrRunOnMain(mainHandler) {
                        if (generation.get() == mountGen) {
                            hideIndicators(view)
                        }
                    }
                }
                r
            }
        }

        postOrRunOnMain(mainHandler) {
            if (generation.get() == mountGen) {
                applyExisting(cl, refreshMethod)
            }
        }
    }

    private fun hideIndicators(view: View) {
        runCatching {
            for (fieldName in INDICATOR_FIELDS) {
                val indicator = HookHelpers.getField(view, fieldName) as? View ?: continue
                if (!originalVisibilities.containsKey(indicator)) {
                    originalVisibilities[indicator] = indicator.visibility
                }
                if (indicator.visibility != View.GONE) {
                    indicator.visibility = View.GONE
                }
            }
        }.onFailure { HookLog.w(id, "hide_indicators_failed", it) }
    }

    private fun applyExisting(cl: ClassLoader, refreshMethod: Method?) {
        scanWindowRoots(id, cl, setOf(WIFI_VIEW_CLASS)) { _, view ->
            hideIndicators(view)
            if (HookHelpers.getField(view, "mState") != null) {
                runCatching { refreshMethod?.invoke(view) }
                    .onFailure { HookLog.w(id, "refresh_wifi_view_failed", it) }
            }
            view.requestLayout()
            view.invalidate()
        }
    }

    private fun restoreAll(cl: ClassLoader, refreshMethod: Method?) {
        val snapshot = originalVisibilities.entries.mapNotNull { (v, vis) -> v?.let { it to vis } }
        originalVisibilities.clear()
        for ((indicator, origVis) in snapshot) {
            runCatching {
                indicator.visibility = origVis
                indicator.requestLayout()
                indicator.invalidate()
            }.onFailure { HookLog.w(id, "restore_indicator_failed", it) }
        }
        scanWindowRoots(id, cl, setOf(WIFI_VIEW_CLASS)) { _, view ->
            if (HookHelpers.getField(view, "mState") != null) {
                runCatching { refreshMethod?.invoke(view) }
                    .onFailure { HookLog.w(id, "restore_refresh_failed", it) }
            }
            view.requestLayout()
            view.invalidate()
        }
    }
}
