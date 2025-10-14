package u9521.mioBox.hook.components.systemui

import android.annotation.SuppressLint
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
import java.util.concurrent.atomic.AtomicInteger

/** Hot-reloadable hiding of mobile data activity indicators in status bar. */
object HideMobileDataIndicator : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "HideMobileDataIndicator"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.SystemUI.hideMobileDataIndicator)

    private const val MOBILE_VIEW_CLASS = "com.android.systemui.statusbar.StatusBarMobileView"
    private const val MOBILE_ADAPT_CLASS = "com.zte.adapt.mifavor.signal.StatusBarMobileViewAdapt"
    private const val CLASS_ADAPTOR_CLASS = "com.zte.base.ClassAdaptor"
    private const val MOBILE_STATE_CLASS = "com.android.systemui.statusbar.phone.StatusBarSignalPolicy\$MobileIconState"
    private val AOSP_INDICATOR_FIELDS = arrayOf("mIn", "mOut", "mInoutContainer")

    private val mainHandler = Handler(Looper.getMainLooper())
    private val generation = AtomicInteger(0)

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.SystemUI.hideMobileDataIndicator]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.SystemUI.hideMobileDataIndicator]) return

        val mountGen = generation.incrementAndGet()
        val cl = ctx.classLoader
        val refreshMethod = HookHelpers.method(cl, MOBILE_VIEW_CLASS, "refreshMobileView")

        // Register cleanup before hooks so EffectScope LIFO unhooks first, then refreshes live views.
        ctx.onDispose {
            val disposeGen = generation.incrementAndGet()
            postOrRunOnMain(mainHandler) {
                if (generation.get() == disposeGen) {
                    refreshLiveViews(cl, refreshMethod)
                }
            }
        }

        val mOwnerField = runCatching {
            HookHelpers.clazz(cl, CLASS_ADAPTOR_CLASS)
                ?.getDeclaredField("mOwner")
                ?.apply { isAccessible = true }
        }.onFailure { HookLog.w(id, "resolve_mOwner_failed", it) }.getOrNull()

        val updateActivityMethod = HookHelpers.method(cl, MOBILE_ADAPT_CLASS, "updateActivityType", Integer.TYPE)
        if (updateActivityMethod == null) {
            HookLog.w(id, "target_method_miss target=$MOBILE_ADAPT_CLASS#updateActivityType")
        } else {
            ctx.hook(updateActivityMethod).intercept { chain ->
                val r = chain.proceed()
                if (r == true) {
                    runCatching {
                        val owner = mOwnerField?.get(chain.thisObject) as? View
                        if (owner != null) {
                            postOrRunOnMain(mainHandler) {
                                if (generation.get() == mountGen) {
                                    hideMfvIndicator(owner, ctx.packageName)
                                }
                            }
                        }
                    }.onFailure { HookLog.w(id, "hide_mfv_indicator_failed", it) }
                }
                r
            }
        }

        // AOSP path sets mIn/mOut/mInoutContainer directly when !useMfvStyleSignal().
        HookHelpers.method(cl, MOBILE_VIEW_CLASS, "initViewState")?.let { m ->
            ctx.hook(m).intercept { chain ->
                val r = chain.proceed()
                (chain.thisObject as? View)?.let { view ->
                    postOrRunOnMain(mainHandler) {
                        if (generation.get() == mountGen) {
                            hideAospIndicators(view)
                        }
                    }
                }
                r
            }
        }
        HookHelpers.clazz(cl, MOBILE_STATE_CLASS)?.let { stateCls ->
            HookHelpers.method(cl, MOBILE_VIEW_CLASS, "updateState", stateCls)?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val r = chain.proceed()
                    (chain.thisObject as? View)?.let { view ->
                        postOrRunOnMain(mainHandler) {
                            if (generation.get() == mountGen) {
                                hideAospIndicators(view)
                            }
                        }
                    }
                    r
                }
            }
        }

        postOrRunOnMain(mainHandler) {
            if (generation.get() == mountGen) {
                refreshLiveViews(cl, refreshMethod)
            }
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun hideMfvIndicator(view: View, packageName: String) {
        val idRes = view.context.resources.getIdentifier("data_inout", "id", packageName)
        if (idRes == 0) return
        view.findViewById<View>(idRes)?.let { indicator ->
            if (indicator.visibility != View.GONE) {
                indicator.visibility = View.GONE
            }
        }
    }

    private fun hideAospIndicators(view: View) {
        runCatching {
            for (fieldName in AOSP_INDICATOR_FIELDS) {
                val indicator = HookHelpers.getField(view, fieldName) as? View ?: continue
                if (indicator.visibility != View.GONE) {
                    indicator.visibility = View.GONE
                }
            }
        }.onFailure { HookLog.w(id, "hide_aosp_indicators_failed", it) }
    }

    private fun refreshLiveViews(cl: ClassLoader, refreshMethod: Method?) {
        scanWindowRoots(id, cl, setOf(MOBILE_VIEW_CLASS)) { _, view ->
            if (HookHelpers.getField(view, "mState") != null) {
                runCatching { refreshMethod?.invoke(view) }
                    .onFailure { HookLog.w(id, "refresh_mobile_view_failed", it) }
            }
            view.requestLayout()
            view.invalidate()
        }
    }
}
