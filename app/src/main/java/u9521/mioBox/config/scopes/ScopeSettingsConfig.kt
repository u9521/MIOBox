package u9521.mioBox.config.scopes

import u9521.mioBox.R
import u9521.mioBox.config.dsl.buildConfig
import u9521.mioBox.config.dsl.intInput
import u9521.mioBox.config.dsl.switch
import u9521.mioBox.config.model.DisplayConditions
import u9521.mioBox.config.model.Keys
import u9521.mioBox.config.model.t

/**
 * System Settings scope configuration.
 * Scope ID: "settings"
 */
val scopeSettingsConfig = buildConfig {

    category(
        key = "cat_settings_features",
        name = R.string.features.t,
    ) {
        switch(
            key = Keys.Settings.usbInstallSwitchSkipVerify,
            name = R.string.usb_install_switch_skip_verify.t,
        )
        switch(
            key = Keys.Settings.forceShowGaShortcutSwitch,
            name = R.string.setting_force_show_ga_shortcut_switch.t,
            summary = R.string.setting_force_show_ga_shortcut_switch_tips.t,
        )
        switch(
            key = Keys.Settings.forceShowSwipeToAssistantSwitch,
            name = R.string.setting_force_show_swipe_assistant.t,
            summary = R.string.setting_force_show_swipe_assistant_tips.t,
        )
        switch(
            key = Keys.Settings.wifiShareShowPassword,
            name = R.string.setting_wifi_share_show_password.t,
            summary = R.string.setting_wifi_share_show_password_tips.t,
        )
    }

    category(
        key = "cat_settings_fun",
        name = R.string.fun_options.t,
    ) {
        switch(
            key = Keys.Settings.funOverrideMaxyearSw,
            name = R.string.setting_fun_override_maxyear_sw.t,
            summary = R.string.setting_fun_override_maxyear_tips.t,
        )
        intInput(
            key = Keys.Settings.funOverrideMaxyear,
            name = R.string.setting_fun_override_maxyear.t,
            displayWhen = DisplayConditions.disabledUnless(Keys.Settings.funOverrideMaxyearSw),
        )
    }
}
