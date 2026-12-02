package u9521.mioBox.hook.components.systemui

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.View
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

/** Hot-reloadable hiding of mobile data activity indicators in Android 16 status bar pipeline. */
object HideMobileDataIndicator : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "HideMobileDataIndicator"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.SystemUI.hideMobileDataIndicator)

    private const val MODERN_MOBILE_VIEW =
        "com.android.systemui.statusbar.pipeline.mobile.ui.view.ModernStatusBarMobileView"
    private const val MOBILE_ACTIVITY_EMITTER =
        $$"com.android.systemui.statusbar.pipeline.mobile.ui.binder.MobileIconBinder$bind$1$2$1$7$1"
    private const val ICON_RESOURCE_CLASS = $$"com.android.systemui.common.shared.model.Icon$Resource"
    private const val CONTINUATION_CLASS = "kotlin.coroutines.Continuation"
    private val INDICATOR_ID_NAMES = arrayOf("data_inout", "inout_container")

    private val mainHandler = Handler(Looper.getMainLooper())
    private val generation = AtomicInteger(0)
    private val intendedVisibilities = WeakHashMap<View, Int>()

    @Volatile
    private var cachedImageField: Field? = null

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.SystemUI.hideMobileDataIndicator]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.SystemUI.hideMobileDataIndicator]) return

        val mountGen = generation.incrementAndGet()
        val cl = ctx.classLoader

        // Register cleanup before hooks so EffectScope LIFO unhooks first, then restores visibility.
        ctx.onDispose {
            val disposeGen = generation.incrementAndGet()
            postOrRunOnMain(mainHandler) {
                if (generation.get() == disposeGen) {
                    restoreAll()
                }
            }
        }

        val iconResCls = HookHelpers.clazz(cl, ICON_RESOURCE_CLASS)
        val continuationCls = HookHelpers.clazz(cl, CONTINUATION_CLASS)
        val emitMethod = if (iconResCls != null && continuationCls != null) {
            HookHelpers.method(cl, MOBILE_ACTIVITY_EMITTER, "emit", iconResCls, continuationCls)
        } else {
            null
        } ?: continuationCls?.let {
            HookHelpers.method(cl, MOBILE_ACTIVITY_EMITTER, "emit", Any::class.java, it)
        }

        if (emitMethod == null) {
            HookLog.w(id, "target_method_miss target=$MOBILE_ACTIVITY_EMITTER#emit")
        } else {
            ctx.hook(emitMethod).intercept { chain ->
                val result = chain.proceed()
                val collector = chain.thisObject
                val intendedVis = if (chain.getArg(0) != null) View.VISIBLE else View.GONE
                val imageView = collector?.let(::resolveCapturedImageView)
                if (imageView != null) {
                    postOrRunOnMain(mainHandler) {
                        if (generation.get() == mountGen) {
                            intendedVisibilities[imageView] = intendedVis
                            if (imageView.visibility != View.GONE) {
                                imageView.visibility = View.GONE
                            }
                        }
                    }
                }
                result
            }
        }

        postOrRunOnMain(mainHandler) {
            if (generation.get() == mountGen) {
                applyExisting(cl, ctx.packageName)
            }
        }
    }

    private fun resolveCapturedImageView(collector: Any): ImageView? {
        cachedImageField?.let { f ->
            if (f.declaringClass.isInstance(collector)) {
                return runCatching { f.get(collector) as? ImageView }.getOrNull()
            }
        }
        val field = collector.javaClass.declaredFields.firstOrNull {
            ImageView::class.java.isAssignableFrom(it.type)
        } ?: return null
        field.isAccessible = true
        cachedImageField = field
        return runCatching { field.get(collector) as? ImageView }.getOrNull()
    }

    @SuppressLint("DiscouragedApi")
    private fun applyExisting(cl: ClassLoader, packageName: String) {
        scanWindowRoots(id, cl, setOf(MODERN_MOBILE_VIEW)) { _, view ->
            val res = view.context.resources
            for (idName in INDICATOR_ID_NAMES) {
                val idRes = res.getIdentifier(idName, "id", packageName)
                if (idRes == 0) continue
                view.findViewById<View>(idRes)?.let { indicator ->
                    if (!intendedVisibilities.containsKey(indicator)) {
                        intendedVisibilities[indicator] = indicator.visibility
                    }
                    if (indicator.visibility != View.GONE) {
                        indicator.visibility = View.GONE
                    }
                }
            }
            view.requestLayout()
            view.invalidate()
        }
    }

    private fun restoreAll() {
        val snapshot = intendedVisibilities.entries.mapNotNull { (v, vis) -> v?.let { it to vis } }
        intendedVisibilities.clear()
        for ((indicator, origVis) in snapshot) {
            runCatching {
                indicator.visibility = origVis
                indicator.requestLayout()
                indicator.invalidate()
            }.onFailure { HookLog.w(id, "restore_indicator_failed", it) }
        }
    }
}
