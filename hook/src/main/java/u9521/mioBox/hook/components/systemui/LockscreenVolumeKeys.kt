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

/** Allows volume key adjustments on the lock screen. */
object LockscreenVolumeKeys : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "LockscreenVolumeKeys"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.SystemUI.lockscreenAllowAdjustVolume)

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.SystemUI.lockscreenAllowAdjustVolume]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        allowAdjustVolume(ctx, config)
    }

    private fun allowAdjustVolume(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.SystemUI.lockscreenAllowAdjustVolume]) return
        val m = HookHelpers.method(
            ctx.classLoader, "com.zte.feature.volume.MfvVolumeDialog",
            "shouldKeyguardHandleVolumeKeys",
        ) ?: return
        ctx.hook(m).intercept { false }
    }
}
