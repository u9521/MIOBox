package u9521.mioBox.hook.components.settings

import android.content.Context
import android.provider.Settings
import android.widget.Switch
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** Shows the quick-wake entry and mirrors its switch to all power-key settings read by `PhoneWindowManagerZteHook`. */
object ForceShowGaShortcutSwitch : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "ForceShowGaShortcutSwitch"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Settings.forceShowGaShortcutSwitch)

    private const val SETTINGS_UTILS_CLASS = "com.zte.settings.utils.ZteUtilityUtils"
    private const val WAKEUP_ACTIVITY_CLASS =
        "com.zte.settings.utility.wakeupgoogleassistant.WakeupGoogleAssistantActivity"
    private const val POWERKEY_CONTROL = "voice_assistant_powerkey_control"
    private const val POWERKEY_CONTROL_HALO = "voice_assistant_powerkey_control_halo"
    private const val POWER_BUTTON_LONG_PRESS = "power_button_long_press"
    private const val UNSET = Int.MIN_VALUE
    private const val LONG_PRESS_POWER_GLOBAL_ACTIONS = 1
    private const val LONG_PRESS_POWER_ASSISTANT = 5

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Settings.forceShowGaShortcutSwitch]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Settings.forceShowGaShortcutSwitch]) return
        val cl = ctx.classLoader

        val needMask = HookHelpers.method(cl, SETTINGS_UTILS_CLASS, "needMaskWakeupGoogleAssistant")
        if (needMask == null) {
            HookLog.w(id, "target_method_miss target=$SETTINGS_UTILS_CLASS#needMaskWakeupGoogleAssistant")
        } else {
            ctx.hook(needMask).intercept { false }
        }

        val status = HookHelpers.method(cl, WAKEUP_ACTIVITY_CLASS, "getWakeupGoogleAssistantStatus")
        if (status == null) {
            HookLog.w(id, "target_method_miss target=$WAKEUP_ACTIVITY_CLASS#getWakeupGoogleAssistantStatus")
        } else {
            ctx.hook(status).intercept { chain ->
                val context = chain.thisObject as? Context
                if (context == null) {
                    chain.proceed()
                } else {
                    val resolver = context.contentResolver
                    val halo = Settings.System.getInt(resolver, POWERKEY_CONTROL_HALO, UNSET)
                    if (halo != UNSET) {
                        halo == 1
                    } else {
                        val ordinary = Settings.System.getInt(resolver, POWERKEY_CONTROL, UNSET)
                        if (ordinary != UNSET) {
                            ordinary == 1
                        } else {
                            Settings.Global.getInt(
                                resolver,
                                POWER_BUTTON_LONG_PRESS,
                                LONG_PRESS_POWER_ASSISTANT,
                            ) == LONG_PRESS_POWER_ASSISTANT
                        }
                    }
                }
            }
        }

        val switchChanged = HookHelpers.method(
            cl,
            WAKEUP_ACTIVITY_CLASS,
            "onSwitchChanged",
            Switch::class.java,
            Boolean::class.javaPrimitiveType!!,
        )
        if (switchChanged == null) {
            HookLog.w(id, "target_method_miss target=$WAKEUP_ACTIVITY_CLASS#onSwitchChanged")
        } else {
            ctx.hook(switchChanged).intercept { chain ->
                val result = chain.proceed()
                val context = chain.thisObject as? Context
                val checked = chain.getArg(1) as? Boolean
                if (context != null && checked != null) {
                    val enabled = if (checked) 1 else 0
                    runCatching {
                        val resolver = context.contentResolver
                        Settings.System.putInt(resolver, POWERKEY_CONTROL, enabled)
                        Settings.System.putInt(resolver, POWERKEY_CONTROL_HALO, enabled)
                        Settings.Global.putInt(
                            resolver,
                            POWER_BUTTON_LONG_PRESS,
                            if (checked) LONG_PRESS_POWER_ASSISTANT else LONG_PRESS_POWER_GLOBAL_ACTIONS,
                        )
                    }.onFailure { HookLog.w(id, "powerkey_settings_write_failed", it) }
                }
                result
            }
        }
    }
}
