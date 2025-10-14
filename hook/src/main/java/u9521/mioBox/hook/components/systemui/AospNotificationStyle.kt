package u9521.mioBox.hook.components.systemui

import android.content.pm.ApplicationInfo
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.ReadOnlySignal
import u9521.mioBox.hook.kernel.ReloadPolicy

/** Forces AOSP notification styling and icon size via ZTE ClassAdaptor hooks; requires SystemUI restart due to icon caching. */
object AospNotificationStyle : FeaturePlugin<AospNotificationStyle.Config> {
    data class Config(
        val enabled: Boolean,
        val iconSizeDp: Int,
    )

    override val id: String = "AospNotificationStyle"
    override val reloadPolicy: ReloadPolicy = ReloadPolicy.RESTART_HOST
    private val ADAPTERS = listOf(
        "com.zte.adapt.mifavor.notification.NotificationHeaderViewWrapperAdapt",
        "com.zte.adapt.mifavor.notification.NotificationIconContainerAdapt",
        "com.zte.adapt.mifavor.notification.NotificationTemplateViewWrapperAdapt",
        "com.zte.adapt.mifavor.notification.ExpandableNotificationRowAdapt",
        "com.zte.adapt.mifavor.notification.NotificationIconAreaControllerAdapt",
    )

    /** Direct callers of the adapter methods; deoptimized so inlined adapter bodies cannot bypass the hook. */
    private val ADAPTER_CALLERS = listOf(
        "com.android.systemui.statusbar.phone.NotificationIconAreaController",
        "com.android.systemui.statusbar.phone.NotificationIconContainer",
        "com.android.systemui.statusbar.notification.row.wrapper.NotificationHeaderViewWrapper",
        "com.android.systemui.statusbar.notification.row.wrapper.NotificationTemplateViewWrapper",
        "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow",
    )

    override val configSpec: ConfigSpec<Config> = object : ConfigSpec<Config> {
        override fun project(snapshot: ConfigSnapshot): Config = Config(
            enabled = snapshot[Keys.SystemUI.useAospNotify],
            iconSizeDp = snapshot[Keys.SystemUI.aospIconSizeDp],
        )
    }

    override fun isEnabled(config: Config): Boolean = config.enabled

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<Config>) {
        if (!config.value.enabled) return
        val cl = ctx.classLoader

        // enabled() is short and often inlined into adapter methods. Deoptimizing the callers
        // (the adapter methods), not enabled() itself, is what makes the hook observable.
        Deopt.all(ctx.module, cl, *ADAPTERS.toTypedArray())
        Deopt.all(ctx.module, cl, *ADAPTER_CALLERS.toTypedArray())

        hookAdaptEnabled(ctx, cl)
        hookNotificationIconSize(ctx, cl, config)
        hookNotificationUtil(ctx, cl)
    }

    private fun hookAdaptEnabled(ctx: FeatureContext, cl: ClassLoader) {
        val enabled = HookHelpers.method(cl, "com.zte.base.ClassAdaptor", "enabled") ?: return
        val adapterClasses = ADAPTERS.mapNotNull { HookHelpers.clazz(cl, it) }.toSet()
        if (adapterClasses.isEmpty()) return

        // Only used to let NotificationIconAreaControllerAdapt.adjustNotificationIcon run its
        // ZTE icon-size feature; every other method on the same instance stays AOSP.
        val forcedAdapter = ThreadLocal<Any?>()

        ctx.hook(enabled).intercept { chain ->
            val target = chain.thisObject
            when {
                target != null && forcedAdapter.get() === target -> true
                target != null && adapterClasses.contains(target.javaClass) -> false
                else -> chain.proceed()
            }
        }

        HookHelpers.method(
            cl,
            "com.zte.adapt.mifavor.notification.NotificationIconAreaControllerAdapt",
            "adjustNotificationIcon",
            View::class.java,
        )?.let { method ->
            ctx.hook(method).intercept { chain ->
                forcedAdapter.set(chain.thisObject)
                try {
                    chain.proceed()
                } finally {
                    forcedAdapter.remove()
                }
            }
        }
    }

    private fun hookNotificationIconSize(ctx: FeatureContext, cl: ClassLoader, config: ReadOnlySignal<Config>) {
        HookHelpers.method(
            cl,
            "com.zte.feature.notification.module.NotificationBackground",
            "adjustNotificationIcon",
            View::class.java,
        )?.let { method ->
            ctx.hook(method).intercept { chain ->
                runCatching {
                    val iconSizeDp = config.value.iconSizeDp
                    val view = chain.getArg(0) as View
                    val dm = view.context.resources.displayMetrics
                    val px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, iconSizeDp.toFloat(), dm).toInt()
                    val lp = FrameLayout.LayoutParams(px, px)
                    lp.gravity = Gravity.CENTER_HORIZONTAL
                    view.layoutParams = lp
                }.onFailure { HookLog.w("AospNotificationStyle", "adjust_icon_size_failed", it) }
                null
            }
        }
    }

    private fun hookNotificationUtil(ctx: FeatureContext, cl: ClassLoader) {
        // These are short utility methods too; deoptimize their callers so the hooks are not
        // bypassed by inlining.
        Deopt.all(
            ctx.module,
            cl,
            "com.zte.feature.notification.NotificationUtil",
            "com.zte.feature.notification.module.NotificationBackground",
        )
        Deopt.method(
            ctx.module,
            cl,
            "com.zte.feature.notification.NotificationFeature",
            "updateNotificationIconBackground",
        )
        Deopt.method(ctx.module, cl, "com.zte.feature.notification.NotificationFeature", "adjustNotificationIcon")
        Deopt.method(
            ctx.module,
            cl,
            "com.zte.feature.notification.module.NotificationViewWrapperModule",
            "processAppIcon",
        )

        HookHelpers.method(
            cl, "com.zte.feature.notification.NotificationUtil", "shouldShowAppIcon", ApplicationInfo::class.java,
        )?.let { method -> ctx.hook(method).intercept { false } }
        HookHelpers.method(
            cl, "com.zte.feature.notification.NotificationUtil", "getAppIconBackgroundDrawable",
            String::class.java, java.lang.Boolean.TYPE,
        )?.let { method -> ctx.hook(method).intercept { null } }
    }
}
