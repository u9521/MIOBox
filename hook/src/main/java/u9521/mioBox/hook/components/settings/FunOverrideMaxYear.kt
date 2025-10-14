package u9521.mioBox.hook.components.settings

import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** com.android.settings: overrides the maximum year for manual date selection. */
object FunOverrideMaxYear : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "FunOverrideMaxYear"
    override val configSpec: ConfigSpec<ConfigSnapshot> =
        KeyedConfigSpec(Keys.Settings.funOverrideMaxyearSw, Keys.Settings.funOverrideMaxyear)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Settings.funOverrideMaxyearSw]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Settings.funOverrideMaxyearSw]) return
        val m = HookHelpers.method(
            ctx.classLoader,
            "android.app.timedetector.TimeDetectorHelper",
            "getManualDateSelectionYearMax",
        )
        if (m != null) ctx.hook(m).intercept { config.value[Keys.Settings.funOverrideMaxyear] }
    }
}
