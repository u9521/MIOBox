package u9521.mioBox.hook.components.systemui

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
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
import java.lang.reflect.Field
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Aligns status bar fan, refresh-rate, and liquid-cooling icons by clearing ZTE margin offsets. */
object FanRefreshRateIconAlign : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "FanRefreshRateIconAlign"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.SystemUI.alignFanRefreshrateAosp)

    private data class OriginalMargins(
        val marginStart: Int,
        val topMargin: Int,
    )

    private const val FEATURE_CLASS = "com.zte.base.Feature"
    private const val FEATURE_KEY = "RED_MAGIC_FUNCTION_ICON"
    private const val FUNCTION_ICON_FEATURE = "com.zte.feature.statusbar.RedMagicFunctionIconFeature"
    private const val PHONE_STATUS_BAR_VIEW = "com.android.systemui.statusbar.phone.PhoneStatusBarView"

    private val VIEW_FIELDS = listOf("coolingFanView", "rateRefreshView", "liquidCoolingView")

    private val mainHandler = Handler(Looper.getMainLooper())
    private val generation = AtomicInteger(0)
    private val originals = WeakHashMap<View, OriginalMargins>()

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.SystemUI.alignFanRefreshrateAosp]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.SystemUI.alignFanRefreshrateAosp]) return

        val mountGen = generation.incrementAndGet()

        // Register cleanup before hooks so EffectScope LIFO unhooks first, then restores margins.
        ctx.onDispose { dispose() }

        val cl = ctx.classLoader
        val targetCls = HookHelpers.clazz(cl, FUNCTION_ICON_FEATURE)
        if (targetCls == null) {
            HookLog.w(id, "target_class_miss target=$FUNCTION_ICON_FEATURE")
            return
        }

        val initViewMethod = HookHelpers.method(
            cl,
            targetCls.name,
            "initView",
            ImageView::class.java,
            java.lang.Boolean.TYPE,
        )
        if (initViewMethod == null) {
            HookLog.w(id, "target_method_miss target=$FUNCTION_ICON_FEATURE#initView")
        } else {
            ctx.hook(initViewMethod).intercept { chain ->
                val r = chain.proceed()
                val view = chain.getArg(0) as? View
                if (view != null) {
                    runOnMain {
                        if (generation.get() == mountGen) {
                            applyTo(view)
                        }
                    }
                }
                r
            }
        }

        val sbvCls = HookHelpers.clazz(cl, PHONE_STATUS_BAR_VIEW)
        val viewFields = VIEW_FIELDS.mapNotNull { resolveViewField(targetCls, it) }
        val onInflateMethod = sbvCls?.let {
            HookHelpers.method(cl, targetCls.name, "onStatusBarInflate", it, java.lang.Boolean.TYPE)
        }
        if (onInflateMethod != null) {
            ctx.hook(onInflateMethod).intercept { chain ->
                val r = chain.proceed()
                runCatching {
                    val instance = chain.thisObject ?: return@runCatching
                    val views = viewFields.mapNotNull { it.get(instance) as? View }
                    if (views.isNotEmpty()) {
                        runOnMain {
                            if (generation.get() == mountGen) {
                                views.forEach(::applyTo)
                            }
                        }
                    }
                }.onFailure { HookLog.w(id, "apply_hook_failed target=$FUNCTION_ICON_FEATURE", it) }
                r
            }
        }

        runOnMain {
            if (generation.get() == mountGen) {
                scanExisting(cl, targetCls, viewFields)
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

    private fun scanExisting(cl: ClassLoader, targetCls: Class<*>, viewFields: List<Field>) {
        val featureCls = HookHelpers.clazz(cl, FEATURE_CLASS) ?: return
        val getMethod = runCatching { featureCls.getMethod("get", String::class.java) }
            .onFailure { HookLog.w(id, "resolve_feature_get_failed", it) }
            .getOrNull() ?: return

        runCatching {
            val instance = getMethod.invoke(null, FEATURE_KEY) ?: return
            if (!targetCls.isInstance(instance)) return
            for (field in viewFields) {
                val view = field.get(instance) as? View ?: continue
                applyTo(view)
            }
        }.onFailure {
            HookLog.w(id, "scan_existing_failed key=$FEATURE_KEY", it)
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
