package u9521.mioBox.hook.components.systemui

import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** Disables vibration when long-pressing volume keys. */
object NoVibrateOnVolumeKeyLongPress : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "NoVibrateOnVolumeKeyLongPress"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.SystemUI.noVibrateVolKeyLongPress)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.SystemUI.noVibrateVolKeyLongPress]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        noVibrateVolKeyLongPress(ctx, config)
    }

    private fun noVibrateVolKeyLongPress(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.SystemUI.noVibrateVolKeyLongPress]) return
        val m = HookHelpers.method(
            ctx.classLoader, "com.zte.adapt.mifavor.volume.VolumeDialogImplAdapt",
            "richTapVibrateForVolumeKeyLongPress",
        ) ?: return
        ctx.hook(m).intercept { null }
    }
}
