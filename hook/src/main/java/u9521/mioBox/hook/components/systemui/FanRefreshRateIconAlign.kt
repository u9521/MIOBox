package u9521.mioBox.hook.components.systemui

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.ReadOnlySignal
import java.lang.reflect.Field
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Hot-reloadable alignment resetting start/top margins on status bar cooling-fan and refresh-rate views. */
object FanRefreshRateIconAlign : FeaturePlugin<FanRefreshRateIconAlign.Config> {
    data class Config(val enabled: Boolean)

    private data class OriginalMargins(
        val marginStart: Int,
        val topMargin: Int,
    )

    private data class FeatureTarget(
        val featureKey: String,
        val className: String,
        val viewFieldName: String,
    )

    private const val FEATURE_CLASS = "com.zte.base.Feature"
    private const val PHONE_STATUS_BAR_VIEW = "com.android.systemui.statusbar.phone.PhoneStatusBarView"
    private val TARGETS = listOf(
        FeatureTarget("COOLING_FANS", "com.zte.feature.statusbar.CoolingFansFeature", "coolingFansView"),
        FeatureTarget("REFRESH_RATE", "com.zte.feature.statusbar.RefreshRateFeature", "rateRefreshView"),
    )

    override val id: String = "FanRefreshRateIconAlign"
    override val configSpec: ConfigSpec<Config> = object : ConfigSpec<Config> {
        override fun project(snapshot: ConfigSnapshot): Config = Config(
            enabled = snapshot[Keys.SystemUI.useAospNotify] &&
                snapshot[Keys.SystemUI.alignFanRefreshrateAosp],
        )
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val generation = AtomicInteger(0)
    private val originals = WeakHashMap<View, OriginalMargins>()

    override fun isEnabled(config: Config): Boolean = config.enabled

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<Config>) {
        if (!config.value.enabled) return

        val mountGen = generation.incrementAndGet()
        // Register cleanup before hooks so EffectScope LIFO unhooks first, then restores margins.
        ctx.onDispose { dispose() }

        val cl = ctx.classLoader
        val sbvCls = HookHelpers.clazz(cl, PHONE_STATUS_BAR_VIEW)
        if (sbvCls != null) {
            for (target in TARGETS) {
                val targetCls = HookHelpers.clazz(cl, target.className) ?: continue
                val viewField = resolveViewField(targetCls, target.viewFieldName) ?: continue
                HookHelpers.method(cl, targetCls.name, "onStatusBarInflate", sbvCls)?.let { m ->
                    ctx.hook(m).intercept { chain ->
                        val r = chain.proceed()
                        runCatching {
                            val view = viewField.get(chain.thisObject) as? View
                            if (view != null) {
                                runOnMain {
                                    if (generation.get() == mountGen) {
                                        applyTo(view)
                                    }
                                }
                            }
                        }.onFailure { HookLog.w(id, "apply_hook_failed target=${target.className}", it) }
                        r
                    }
                }
            }
        }

        runOnMain {
            if (generation.get() == mountGen) {
                scanExisting(cl)
            }
        }
    }

    private fun dispose() {
        val disposeGen = generation.incrementAndGet()
        runOnMain {
            if (generation.get() == disposeGen) {
                restoreAll()
            }
        }
    }

    private fun scanExisting(cl: ClassLoader) {
        val featureCls = HookHelpers.clazz(cl, FEATURE_CLASS) ?: return
        val getMethod = runCatching { featureCls.getMethod("get", String::class.java) }
            .onFailure { HookLog.w(id, "resolve_feature_get_failed", it) }
            .getOrNull() ?: return

        for (target in TARGETS) {
            runCatching {
                val instance = getMethod.invoke(null, target.featureKey) ?: return@runCatching
                val targetCls = HookHelpers.clazz(cl, target.className) ?: return@runCatching
                val viewField = resolveViewField(targetCls, target.viewFieldName) ?: return@runCatching
                val view = viewField.get(instance) as? View ?: return@runCatching
                applyTo(view)
            }.onFailure {
                HookLog.w(id, "scan_existing_failed key=${target.featureKey}", it)
            }
        }
    }

    private fun resolveViewField(cls: Class<*>, fieldName: String): Field? =
        runCatching { cls.getDeclaredField(fieldName).apply { isAccessible = true } }
            .onFailure { HookLog.w(id, "resolve_field_failed class=${cls.name} field=$fieldName", it) }
            .getOrNull()

    private fun applyTo(view: View) {
        checkMainThread()
        val lp = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        if (!originals.containsKey(view)) {
            originals[view] = OriginalMargins(
                marginStart = lp.marginStart,
                topMargin = lp.topMargin,
            )
        }
        lp.marginStart = 0
        lp.topMargin = 0
        view.layoutParams = lp
        view.requestLayout()
        view.invalidate()
    }

    private fun restoreAll() {
        checkMainThread()
        if (originals.isEmpty()) return
        val snapshot = originals.entries.mapNotNull { (k, v) -> k?.let { it to v } }
        originals.clear()
        for ((view, orig) in snapshot) {
            runCatching {
                val lp = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return@runCatching
                lp.marginStart = orig.marginStart
                lp.topMargin = orig.topMargin
                view.layoutParams = lp
                view.requestLayout()
                view.invalidate()
            }.onFailure { HookLog.w(id, "restore_view_failed view=${view.javaClass.name}", it) }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun checkMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "FanRefreshRateIconAlign must be accessed on the main thread"
        }
    }
}
