package u9521.mioBox.hook.components.settings

import u9521.mioBox.hook.base.AppHook
import u9521.mioBox.hook.kernel.FeaturePlugin

/** com.android.settings hooks. */
object SettingsHook : AppHook {
    override val packages: List<String> = listOf("com.android.settings")

    override val plugins: List<FeaturePlugin<*>> = listOf(
        UsbInstallSkipVerify,
        ForceShowGaShortcutSwitch,
        FunOverrideMaxYear,
        ForceShowSwipeToAssistant,
        WifiShareShowPassword,
    )
}
