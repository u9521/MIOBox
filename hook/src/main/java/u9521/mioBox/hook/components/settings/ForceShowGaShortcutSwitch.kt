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

/** com.android.settings: forces the Google Assistant shortcut switch to show. */
object ForceShowGaShortcutSwitch : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "ForceShowGaShortcutSwitch"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Settings.forceShowGaShortcutSwitch)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Settings.forceShowGaShortcutSwitch]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Settings.forceShowGaShortcutSwitch]) return
        val m = HookHelpers.method(
            ctx.classLoader,
            "com.zte.settings.utils.ZteUtilityUtils",
            "needMaskWakeupGoogleAssistant",
        )
        if (m != null) ctx.hook(m).intercept { false }
    }
}
