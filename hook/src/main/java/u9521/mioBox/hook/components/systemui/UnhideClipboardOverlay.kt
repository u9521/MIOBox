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

/** Prevents SystemUI from suppressing the clipboard overlay. */
object UnhideClipboardOverlay : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "UnhideClipboardOverlay"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.SystemUI.unhideClipboardOverlay)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.SystemUI.unhideClipboardOverlay]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        unHideClipBoardOverlay(ctx, config)
    }

    private fun unHideClipBoardOverlay(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.SystemUI.unhideClipboardOverlay]) return
        val m = HookHelpers.method(
            ctx.classLoader, "com.android.systemui.clipboardoverlay.ClipboardListener",
            "forceSuppressOverlay",
        ) ?: return
        ctx.hook(m).intercept { false }
    }
}
