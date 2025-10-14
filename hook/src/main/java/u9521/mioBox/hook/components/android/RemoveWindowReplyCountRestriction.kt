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

object RemoveWindowReplyCountRestriction : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "RemoveWindowReplyCountRestriction"
    override val configSpec: ConfigSpec<ConfigSnapshot> =
        KeyedConfigSpec(Keys.Android.removeWindowReplyCountRestriction)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Android.removeWindowReplyCountRestriction]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val cl = ctx.classLoader
        val method = HookHelpers.method(
            cl,
            "com.android.server.wm.ActivityTaskManagerService",
            "isReachWrMaxSizeForMulti",
        ) ?: return
        ctx.hook(method).intercept { false }
        Deopt.method(ctx.module, cl, "com.android.server.wm.ActivityStarter", "startActivityInner")
        Deopt.method(ctx.module, cl, "com.android.server.wm.ActivityTaskSupervisor", "startActivityFromRecentsForWR")
        Deopt.method(
            ctx.module,
            cl,
            "com.android.server.wm.ActivityClientController",
            "toggleSwitchFromFullScreenToFreeformWrDelay",
        )
    }
}
