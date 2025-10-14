package u9521.mioBox.hook.components.android

import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** Suppresses system alert-window notifications. */
object RemoveAlertWindowNotification : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "RemoveAlertWindowNotification"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Android.removeAlertWindowNotify)

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Android.removeAlertWindowNotify]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Android.removeAlertWindowNotify]) return
        val cl = ctx.classLoader
        val postMethod = HookHelpers.method(cl, "com.android.server.wm.AlertWindowNotification", "post") ?: return
        ctx.hook(postMethod).intercept { null }
        Deopt.methods(
            ctx.module,
            cl,
            "com.android.server.wm.Session",
            "onWindowSurfaceVisibilityChanged",
            "setShowingAlertWindowNotificationAllowed",
        )
    }
}
