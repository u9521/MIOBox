package u9521.mioBox.hook.components.launcher

import android.content.Context
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** com.zte.mifavor.launcher: forces activities to be treated as resizable. */
object ForceSupportResizeActivity : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "ForceSupportResizeActivity"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Launcher.forceSupportResizeActivity)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Launcher.forceSupportResizeActivity]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Launcher.forceSupportResizeActivity]) return
        val cl = ctx.classLoader
        val task = HookHelpers.clazz(cl, "com.android.systemui.shared.recents.model.Task")
        val m = if (task != null) HookHelpers.method(
            cl,
            "com.android.quickstep.util.MiniWindowSplitScreenUtils",
            "checkActivitySupportResize",
            Context::class.java,
            task,
        ) else null
        if (m != null) ctx.hook(m).intercept { true }
    }
}
