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

object RemoveWindowReplyAppRestriction : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "RemoveWindowReplyAppRestriction"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Android.removeWindowReplyAppRestriction)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Android.removeWindowReplyAppRestriction]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val cl = ctx.classLoader
        val method = HookHelpers.method(
            cl,
            "android.app.WindowReplyUtils",
            "isForceSupportWhiteListForWR",
            String::class.java,
        ) ?: return
        ctx.hook(method).intercept { true }
        Deopt.methods(
            ctx.module,
            cl,
            "com.android.server.wm.TaskDisplayAreaMifavor",
            "isSupportWindowReplyStateForTask",
            "isSupportWindowReplyState",
            "checkTaskSupportForCompWr",
        )
        Deopt.method(ctx.module, cl, "com.android.server.wm.Task", "isResizeable")
        Deopt.method(ctx.module, cl, "com.android.server.wm.ActivityRecord", "isResizeable")
    }
}
