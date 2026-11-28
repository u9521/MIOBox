package u9521.mioBox.hook.components.systemui

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.res.Resources
import android.graphics.drawable.Icon
import android.util.TypedValue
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

/** Forces AOSP notification styling and status bar icon sizing via ZTE ClassAdaptor and MfvNotificationExtKt hooks. */
object AospNotificationStyle : FeaturePlugin<AospNotificationStyle.Config> {
    data class Config(
        val enabled: Boolean,
        val iconSizeDp: Int,
    )

    override val id: String = "AospNotificationStyle"
    override val reloadPolicy: ReloadPolicy = ReloadPolicy.RESTART_HOST

    private const val CLASS_ADAPTOR = "com.zte.base.ClassAdaptor"
    private const val MFV_NOTIF_EXT = "com.zte.feature.notification.MfvNotificationExtKt"
    private const val STATUS_BAR_ICON_VIEW = "com.android.systemui.statusbar.StatusBarIconView"
    private const val NOTIFICATION_ENTRY = "com.android.systemui.statusbar.notification.collection.NotificationEntry"
    private const val STATUS_BAR_ICON_TYPE = "com.android.internal.statusbar.StatusBarIcon\$Type"
    private const val SEQUENCE_CLASS = "kotlin.sequences.Sequence"
    private const val NOTIFICATION_UTIL = "com.zte.feature.notification.NotificationUtil"

    private val ADAPTERS = listOf(
        "com.zte.adapt.mifavor.notification.NotificationHeaderViewWrapperAdapt",
        "com.zte.adapt.mifavor.notification.NotificationIconContainerAdapt",
        "com.zte.adapt.mifavor.notification.NotificationTemplateViewWrapperAdapt",
        "com.zte.adapt.mifavor.notification.ExpandableNotificationRowAdapt",
    )

    /** Direct callers of the adapter methods; deoptimized so inlined adapter bodies cannot bypass the hook. */
    private val ADAPTER_CALLERS = listOf(
        "com.android.systemui.statusbar.phone.NotificationIconContainer",
        "com.android.systemui.statusbar.notification.row.wrapper.NotificationHeaderViewWrapper",
        "com.android.systemui.statusbar.notification.row.wrapper.NotificationTemplateViewWrapper",
        "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow",
    )

    /** Callers of MfvNotificationExtKt short static helpers; deoptimized against ART inlining. */
    private val MFV_EXT_CALLERS = listOf(
        STATUS_BAR_ICON_VIEW,
        "com.android.systemui.statusbar.notification.icon.IconManager",
        "com.android.systemui.statusbar.notification.icon.domain.interactor.NotificationIconsInteractor\$filteredNotifSet\$1",
        "com.android.systemui.statusbar.notification.icon.ui.viewbinder.StatusBarIconViewBinder\$bindIconColors\$\$inlined\$collectTracingEach\$1",
        "com.android.systemui.statusbar.notification.icon.ui.viewbinder.NotificationIconContainerViewBinder",
        "com.android.systemui.statusbar.notification.icon.ui.viewbinder.NotificationIconContainerViewBinder\$bindIcons\$3\$layoutParams\$1",
        "com.android.systemui.statusbar.notification.icon.ui.viewbinder.NotificationIconContainerViewBinder\$bindIcons\$5\$invokeSuspend\$\$inlined\$collectTracingEach\$1",
        "com.zte.adapt.mifavor.statusbar.StatusBarIconViewAdapt",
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
        Deopt.all(ctx.module, cl, *MFV_EXT_CALLERS.toTypedArray())
        Deopt.methods(
            ctx.module,
            cl,
            "com.zte.feature.dynamicisland.PermanentIslandManager",
            "resetNotificationContainerWidth",
            "updateNotificationContainerWidthFullScreen",
        )

        hookAdaptEnabled(ctx, cl)
        hookStatusBarNotificationExt(ctx, cl, config)
        hookNotificationUtil(ctx, cl)
    }

    private fun hookAdaptEnabled(ctx: FeatureContext, cl: ClassLoader) {
        val enabled = HookHelpers.method(cl, CLASS_ADAPTOR, "enabled")
        if (enabled == null) {
            HookLog.w(id, "target_method_miss target=$CLASS_ADAPTOR#enabled")
            return
        }
        val adapterClasses = ADAPTERS.mapNotNull { HookHelpers.clazz(cl, it) }.toSet()
        if (adapterClasses.isEmpty()) return

        ctx.hook(enabled).intercept { chain ->
            val target = chain.thisObject
            if (target != null && adapterClasses.contains(target.javaClass)) {
                false
            } else {
                chain.proceed()
            }
        }
    }

    private fun hookStatusBarNotificationExt(ctx: FeatureContext, cl: ClassLoader, config: ReadOnlySignal<Config>) {
        val sbivCls = HookHelpers.clazz(cl, STATUS_BAR_ICON_VIEW)
        val notifEntryCls = HookHelpers.clazz(cl, NOTIFICATION_ENTRY)
        val iconTypeCls = HookHelpers.clazz(cl, STATUS_BAR_ICON_TYPE)
        val seqCls = HookHelpers.clazz(cl, SEQUENCE_CLASS)

        if (HookHelpers.clazz(cl, MFV_NOTIF_EXT) == null) {
            HookLog.w(id, "target_class_miss target=$MFV_NOTIF_EXT")
            return
        }

        if (notifEntryCls != null) {
            HookHelpers.method(cl, MFV_NOTIF_EXT, "mfvDecideSmallIcon", Icon::class.java, notifEntryCls)?.let { m ->
                ctx.hook(m).intercept { chain -> chain.getArg(0) }
            }
            if (iconTypeCls != null) {
                HookHelpers.method(
                    cl,
                    MFV_NOTIF_EXT,
                    "forceSetPushNotifyIconType",
                    Icon::class.java,
                    notifEntryCls,
                    iconTypeCls,
                )?.let { m ->
                    ctx.hook(m).intercept { chain -> chain.getArg(2) }
                }
            }
        }

        seqCls?.let {
            HookHelpers.method(cl, MFV_NOTIF_EXT, "mfvDistinctNotificationIcon", it)?.let { m ->
                ctx.hook(m).intercept { chain -> chain.getArg(0) }
            }
        }

        HookHelpers.method(cl, MFV_NOTIF_EXT, "mfvDecideStatusBarNotifIconColor", Integer.TYPE)?.let { m ->
            ctx.hook(m).intercept { chain -> chain.getArg(0) }
        }

        if (sbivCls != null) {
            HookHelpers.method(
                cl,
                MFV_NOTIF_EXT,
                "mfvDecideStatusBarNotifIconBeColorized",
                java.lang.Boolean.TYPE,
                sbivCls,
            )?.let { m ->
                ctx.hook(m).intercept { chain -> chain.getArg(0) }
            }

            HookHelpers.method(cl, MFV_NOTIF_EXT, "mfvShouldHaveBackground", sbivCls)?.let { m ->
                ctx.hook(m).intercept { false }
            }

            val setUseAppIcon = HookHelpers.method(cl, STATUS_BAR_ICON_VIEW, "setUseAppIcon", java.lang.Boolean.TYPE)
            val updateDrawable = HookHelpers.method(cl, STATUS_BAR_ICON_VIEW, "updateDrawable")
            HookHelpers.method(cl, MFV_NOTIF_EXT, "mfvUpdateBackground", sbivCls)?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val sbiv = chain.getArg(0) as? View ?: return@intercept chain.proceed()
                    runCatching {
                        sbiv.background = null
                        setUseAppIcon?.invoke(sbiv, false)
                        updateDrawable?.invoke(sbiv)
                    }.onFailure { HookLog.w(id, "clear_notif_icon_bg_failed", it) }
                    sbiv
                }
            }

            HookHelpers.method(
                cl,
                MFV_NOTIF_EXT,
                "mfvChangeStatusBarNotificationIconSize",
                FrameLayout.LayoutParams::class.java,
                sbivCls,
            )?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val lp = chain.getArg(0) as? FrameLayout.LayoutParams ?: return@intercept chain.proceed()
                    val iconView = chain.getArg(1) as? View
                    runCatching {
                        val iconSizeDp = config.value.iconSizeDp
                        val dm = iconView?.context?.resources?.displayMetrics
                            ?: currentApplicationContext()?.resources?.displayMetrics
                            ?: Resources.getSystem().displayMetrics
                        val px = TypedValue.applyDimension(
                            TypedValue.COMPLEX_UNIT_DIP,
                            iconSizeDp.toFloat(),
                            dm,
                        ).toInt()
                        lp.width = px
                        lp.height = px
                    }.onFailure { HookLog.w(id, "adjust_icon_size_failed", it) }
                    lp
                }
            }
        }
    }

    private fun hookNotificationUtil(ctx: FeatureContext, cl: ClassLoader) {
        Deopt.all(
            ctx.module,
            cl,
            NOTIFICATION_UTIL,
            "com.zte.feature.notification.module.NotificationBackground",
        )
        Deopt.method(
            ctx.module,
            cl,
            "com.zte.feature.notification.module.NotificationViewWrapperModule",
            "processAppIcon",
        )

        HookHelpers.method(
            cl,
            NOTIFICATION_UTIL,
            "shouldShowAppIcon",
            ApplicationInfo::class.java,
        )?.let { method -> ctx.hook(method).intercept { false } }
        HookHelpers.method(
            cl,
            NOTIFICATION_UTIL,
            "getAppIconBackgroundDrawable",
            String::class.java,
            java.lang.Boolean.TYPE,
        )?.let { method -> ctx.hook(method).intercept { null } }
    }

    @SuppressLint("PrivateApi")
    private fun currentApplicationContext(): Context? =
        runCatching {
            Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication")
                .invoke(null) as? Context
        }.getOrNull()
}
