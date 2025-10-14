package u9521.mioBox.hook.components.settings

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

/** com.android.settings: forces the voice assistant switch to show. */
object ForceShowVaSwitch : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "ForceShowVaSwitch"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Settings.forceShowVaSwitch)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Settings.forceShowVaSwitch]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Settings.forceShowVaSwitch]) return
        val m = HookHelpers.method(
            ctx.classLoader,
            "com.zte.settings.utils.ZteUtilityUtils",
            "needMaskVoiceAssistant",
            Context::class.java,
        )
        if (m != null) ctx.hook(m).intercept { false }
    }
}
