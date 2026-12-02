package u9521.mioBox.config.scopes

import u9521.mioBox.R
import u9521.mioBox.config.dsl.buildConfig
import u9521.mioBox.config.dsl.colorPicker
import u9521.mioBox.config.dsl.intSlider
import u9521.mioBox.config.dsl.singleChoice
import u9521.mioBox.config.dsl.stringInput
import u9521.mioBox.config.dsl.switch
import u9521.mioBox.config.model.ApplyEffect
import u9521.mioBox.config.model.ChargeIndicatorPosition
import u9521.mioBox.config.model.ChoiceOption
import u9521.mioBox.config.model.DisplayConditions
import u9521.mioBox.config.model.Keys
import u9521.mioBox.config.model.NodeMeta
import u9521.mioBox.config.model.t

/**
 * SystemUI scope configuration.
 * Scope ID: "systemui"
 *
 * Categories: Clock, Notification, Network Speed, Status Bar Icons, Battery, Quick Settings, Lock Screen, Features
 */
val scopeSystemUIConfig = buildConfig {

    // ─── Clock ───────────────────────────────────────────────────
    category(
        key = "cat_systemui_clock",
        name = R.string.clock.t,
    ) {
        switch(
            key = Keys.SystemUI.statusBarClockFormatSw,
            name = R.string.status_bar_clock_format.t,
        )
        val clockFormatMeta = NodeMeta(helpNote = R.string.help_note_clock_format.t)
        stringInput(
            key = Keys.SystemUI.statusBarClockFormat,
            name = R.string.clock_format_pattern.t,
            summary = R.string.status_bar_clock_format_tips.t,
            meta = clockFormatMeta,
            displayWhen = DisplayConditions.disabledUnless(Keys.SystemUI.statusBarClockFormatSw),
        )
        switch(
            key = Keys.SystemUI.dropdownClockFormatSw,
            name = R.string.dropdown_clock_format.t,
        )
        stringInput(
            key = Keys.SystemUI.dropdownClockFormat,
            name = R.string.clock_format_pattern.t,
            summary = R.string.dropdown_clock_format_tips.t,
            meta = clockFormatMeta,
            displayWhen = DisplayConditions.disabledUnless(Keys.SystemUI.dropdownClockFormatSw),
        )
        switch(
            key = Keys.SystemUI.dropdownClockSizeSw,
            name = R.string.dropdown_clock_size.t,
        )
        intSlider(
            key = Keys.SystemUI.dropdownClockSizePortrait,
            name = R.string.dropdown_clock_size_portrait.t,
            summary = R.string.dropdown_clock_size_portrait_tips.t,
            range = 16..56,
            step = 1,
            unit = R.string.unit_dp.t,
            displayWhen = DisplayConditions.disabledUnless(Keys.SystemUI.dropdownClockSizeSw),
        )
        intSlider(
            key = Keys.SystemUI.dropdownClockSizeLandscape,
            name = R.string.dropdown_clock_size_landscape.t,
            summary = R.string.dropdown_clock_size_landscape_tips.t,
            range = 16..34,
            step = 1,
            unit = R.string.unit_dp.t,
            displayWhen = DisplayConditions.disabledUnless(Keys.SystemUI.dropdownClockSizeSw),
        )
    }

    // ─── Notification ────────────────────────────────────────────
    category(
        key = "cat_systemui_notification",
        name = R.string.notification.t,
    ) {
        val restartSystemUi = NodeMeta(applyEffect = ApplyEffect.RestartScope)
        switch(
            key = Keys.SystemUI.useAospNotify,
            name = R.string.use_aosp_notify.t,
            summary = R.string.use_aosp_notify_summary.t,
            meta = NodeMeta(
                applyEffect = ApplyEffect.RestartScope,
                helpNote = R.string.help_note_aosp_notify.t,
            ),
        )
        intSlider(
            key = Keys.SystemUI.aospIconSizeDp,
            name = R.string.aosp_icon_size_dp.t,
            range = 0..64,
            unit = R.string.unit_dp.t,
            meta = restartSystemUi,
            displayWhen = DisplayConditions.disabledUnless(Keys.SystemUI.useAospNotify),
        )
        switch(
            key = Keys.SystemUI.alignFanRefreshrateAosp,
            name = R.string.align_fan_refreshrate_aosp.t,
            summary = R.string.align_fan_refreshrate_aosp_tip.t,
            displayWhen = DisplayConditions.disabledUnless(Keys.SystemUI.useAospNotify),
        )
        switch(
            key = Keys.SystemUI.toastForceShowSystemAppIcon,
            name = R.string.toast_force_show_system_app_icon.t,
            summary = R.string.toast_force_show_system_app_icon_summary.t,
        )
    }

    // ─── Status Bar Network Speed ────────────────────────────────
    category(
        key = "cat_systemui_statusbar",
        name = R.string.status_bar_network_speed.t,
    ) {
        switch(
            key = Keys.SystemUI.networkSpeedRefreshSpeed,
            name = R.string.status_bar_network_speed_refresh_speed.t,
            summary = R.string.status_bar_network_speed_refresh_speed_summary.t,
        )
        switch(
            key = Keys.SystemUI.dualRowNetworkSpeed,
            name = R.string.status_bar_dual_row_network_speed.t,
            summary = R.string.status_bar_dual_row_network_speed_summary.t,
        )
        intSlider(
            key = Keys.SystemUI.dualRowSize,
            name = R.string.status_bar_network_speed_dual_row_size.t,
            range = 6..8,
            unit = R.string.unit_sp.t,
            displayWhen = DisplayConditions.disabledUnless(Keys.SystemUI.dualRowNetworkSpeed),
        )
        intSlider(
            key = Keys.SystemUI.dualRowDigitLen,
            name = R.string.status_bar_network_speed_dual_row_digit_len.t,
            range = 0..3,
            unit = R.string.unit_digits.t,
            displayWhen = DisplayConditions.disabledUnless(Keys.SystemUI.dualRowNetworkSpeed),
        )
        switch(
            key = Keys.SystemUI.speedUnitHidePerSecond,
            name = R.string.speed_unit_hide_per_second.t,
        )
        intSlider(
            key = Keys.SystemUI.lowSpeedHideKiloBytes,
            name = R.string.low_speed_hide_kilo_bytes.t,
            summary = R.string.low_speed_hide_kilo_bytes_summary.t,
            range = -1..10,
            unit = R.string.unit_kib_s.t,
        )
    }

    // ─── Status Bar Icons ────────────────────────────────────────
    category(
        key = "cat_systemui_icons",
        name = R.string.status_bar_icon.t,
    ) {
        switch(
            key = Keys.SystemUI.hideWifiDataIndicator,
            name = R.string.hide_wifi_data_indicator.t,
        )
        switch(
            key = Keys.SystemUI.hideMobileDataIndicator,
            name = R.string.hide_mobile_data_indicator.t,
        )
        switch(
            key = Keys.SystemUI.autoHideBluetoothIcon,
            name = R.string.auto_hide_bluetooth_icon.t,
        )
        switch(
            key = Keys.SystemUI.statusbarFontRestore,
            name = R.string.statusbar_font_restore.t,
            summary = R.string.statusbar_font_restore_summary.t,
        )
        switch(
            key = Keys.SystemUI.doubleTapToSleep,
            name = R.string.double_tap_to_sleep.t,
        )
    }

    // ─── Battery ─────────────────────────────────────────────────
    category(
        key = "cat_systemui_battery",
        name = R.string.battery_icon_fine_tune.t,
    ) {
        switch(
            key = Keys.SystemUI.showBatteryMeter,
            name = R.string.show_battery_meter.t,
            summary = R.string.show_battery_meter_tips.t,
        )
        singleChoice(
            key = Keys.SystemUI.chargeIndicatorPosition,
            name = R.string.charge_indicator_position.t,
            summary = R.string.charge_indicator_position_tips.t,
            options = listOf(
                ChoiceOption(ChargeIndicatorPosition.DEFAULT, R.string.charge_indicator_position_default.t),
                ChoiceOption(ChargeIndicatorPosition.INSIDE, R.string.charge_indicator_position_inside.t),
                ChoiceOption(ChargeIndicatorPosition.OUTSIDE, R.string.charge_indicator_position_outside.t),
                ChoiceOption(ChargeIndicatorPosition.HIDDEN, R.string.charge_indicator_position_hidden.t),
            ),
        )
        switch(
            key = Keys.SystemUI.showChargeIndicatorOnPower,
            name = R.string.show_charge_indicator_on_power_plugin.t,
            summary = R.string.show_charge_indicator_on_power_plugin_tips.t,
            displayWhen = DisplayConditions.disabledWhen(
                Keys.SystemUI.chargeIndicatorPosition,
                ChargeIndicatorPosition.HIDDEN,
            ),
        )
        switch(
            key = Keys.SystemUI.customChargeIndicatorColor,
            name = R.string.custom_charge_indicator_color.t,
            summary = R.string.custom_charge_indicator_color_summary.t,
            displayWhen = DisplayConditions.disabledWhen(
                Keys.SystemUI.chargeIndicatorPosition,
                ChargeIndicatorPosition.HIDDEN,
            ),
        )
        val chargeColorDisplayWhen = DisplayConditions.allOf(
            DisplayConditions.disabledWhen(
                Keys.SystemUI.chargeIndicatorPosition,
                ChargeIndicatorPosition.HIDDEN,
            ),
            DisplayConditions.disabledUnless(Keys.SystemUI.customChargeIndicatorColor),
        )
        colorPicker(
            key = Keys.SystemUI.chargeIndicatorLightColor,
            name = R.string.charge_indicator_light_color.t,
            summary = R.string.charge_indicator_light_color_summary.t,
            allowAlpha = true,
            displayWhen = chargeColorDisplayWhen,
        )
        colorPicker(
            key = Keys.SystemUI.chargeIndicatorDarkColor,
            name = R.string.charge_indicator_dark_color.t,
            summary = R.string.charge_indicator_dark_color_summary.t,
            allowAlpha = true,
            displayWhen = chargeColorDisplayWhen,
        )
        switch(
            key = Keys.SystemUI.hideBatteryPercent,
            name = R.string.hide_battery_percentage_icon.t,
            summary = R.string.hide_battery_percentage_icon_summary.t,
        )
    }

    // ─── Quick Settings ──────────────────────────────────────────
    category(
        key = "cat_systemui_qs",
        name = R.string.quick_settings_panel.t,
    ) {
        switch(
            key = Keys.SystemUI.qsCustomSwitch,
            name = R.string.qs_custom_switch.t,
            summary = R.string.qs_custom_switch_summary.t,
        )
        intSlider(
            key = Keys.SystemUI.qsCustomColumns,
            name = R.string.qs_custom_columns.t,
            range = 1..9,
            unit = R.string.unit_columns.t,
            displayWhen = DisplayConditions.disabledUnless(Keys.SystemUI.qsCustomSwitch),
        )
        intSlider(
            key = Keys.SystemUI.qsCustomRows,
            name = R.string.qs_custom_rows.t,
            range = 1..9,
            unit = R.string.unit_rows.t,
            displayWhen = DisplayConditions.disabledUnless(Keys.SystemUI.qsCustomSwitch),
        )
        intSlider(
            key = Keys.SystemUI.qsCustomColumnsLandscape,
            name = R.string.qs_custom_columns_landscape.t,
            range = 1..10,
            unit = R.string.unit_columns.t,
            displayWhen = DisplayConditions.disabledUnless(Keys.SystemUI.qsCustomSwitch),
        )
        intSlider(
            key = Keys.SystemUI.qsCustomRowsLandscape,
            name = R.string.qs_custom_rows_landscape.t,
            range = 1..4,
            unit = R.string.unit_rows.t,
            displayWhen = DisplayConditions.disabledUnless(Keys.SystemUI.qsCustomSwitch),
        )
        intSlider(
            key = Keys.SystemUI.qsCustomColumnsEditor,
            name = R.string.qs_custom_columns_editor.t,
            summary = R.string.qs_custom_columns_original_tips.t,
            range = 1..9,
            unit = R.string.unit_columns.t,
            displayWhen = DisplayConditions.disabledUnless(Keys.SystemUI.qsCustomSwitch),
        )
        intSlider(
            key = Keys.SystemUI.qsCustomColumnsLandscapeOriginal,
            name = R.string.qs_custom_columns_landscape_original.t,
            summary = R.string.qs_custom_columns_landscape_original_tips.t,
            range = 1..10,
            unit = R.string.unit_columns.t,
            displayWhen = DisplayConditions.disabledUnless(Keys.SystemUI.qsCustomSwitch),
        )
        switch(
            key = Keys.SystemUI.qsShowCarrier,
            name = R.string.qs_show_carrier.t,
        )
        switch(
            key = Keys.SystemUI.qsShowSearch,
            name = R.string.qs_show_search.t,
        )
        switch(
            key = Keys.SystemUI.qsShortcutRedirCalendar,
            name = R.string.qs_shortcut_redir_calendar.t,
        )
        switch(
            key = Keys.SystemUI.qsShortcutRedirSearch,
            name = R.string.qs_shortcut_redir_search.t,
            summary = R.string.qs_shortcut_redir_search_summary.t,
        )
        switch(
            key = Keys.SystemUI.qsFiveGTile,
            name = R.string.qs_five_g_tile.t,
            summary = R.string.qs_five_g_tile_summary.t,
        )
    }

    // ─── Lock Screen ─────────────────────────────────────────────
    category(
        key = "cat_systemui_lockscreen",
        name = R.string.lockscreen.t,
    ) {
        switch(
            key = Keys.SystemUI.lockscreenAllowAdjustVolume,
            name = R.string.lockscreen_allow_adjust_volume.t,
            summary = R.string.lockscreen_allow_adjust_volume_tips.t,
        )
        switch(
            key = Keys.SystemUI.disableScreenOffFingerprint,
            name = R.string.disable_screen_off_fingerprint.t,
            summary = R.string.disable_screen_off_fingerprint_summary.t,
        )
    }

    // ─── Features ────────────────────────────────────────────────
    category(
        key = "cat_systemui_features",
        name = R.string.features.t,
    ) {
        switch(
            key = Keys.SystemUI.gestureUseDefaultDigitalAssist,
            name = R.string.gesture_use_default_digital_assist.t,
            summary = R.string.gesture_use_default_digital_assist_tips.t,
        )
        switch(
            key = Keys.SystemUI.restoreAospGestureNavigation,
            name = R.string.restore_aosp_gesture_navigation.t,
            summary = R.string.restore_aosp_gesture_navigation_tips.t,
            meta = NodeMeta(applyEffect = ApplyEffect.RestartScope),
        )
        switch(
            key = Keys.SystemUI.enableAospPip2,
            name = R.string.enable_aosp_pip2.t,
            summary = R.string.enable_aosp_pip2_summary.t,
            meta = NodeMeta(
                applyEffect = ApplyEffect.RestartDevice,
                helpNote = R.string.help_note_enable_aosp_pip2.t,
            ),
        )
        switch(
            key = Keys.SystemUI.noVibrateVolKeyLongPress,
            name = R.string.no_vibrate_vol_key_long_press.t,
            summary = R.string.no_vibrate_vol_key_long_press_tips.t,
        )
        switch(
            key = Keys.SystemUI.unhideClipboardOverlay,
            name = R.string.unhide_clipboard_overlay.t,
        )
        switch(
            key = Keys.SystemUI.aospSinglehandmodeAdjust,
            name = R.string.aosp_singlehandmode_adjust.t,
        )
        intSlider(
            key = Keys.SystemUI.aospSinglehandmodeOffsetPercent,
            name = R.string.aosp_singlehandmode_offset_percent.t,
            summary = R.string.aosp_singlehandmode_offset_percent_summary.t,
            range = 10..80,
            unit = R.string.unit_percent.t,
            displayWhen = DisplayConditions.disabledUnless(Keys.SystemUI.aospSinglehandmodeAdjust),
        )
        switch(
            key = Keys.SystemUI.aospChargingRipple,
            name = R.string.aosp_charging_ripple.t,
            summary = R.string.aosp_charging_ripple_summary.t,
        )
        switch(
            key = Keys.SystemUI.aospChargingRippleHideNative,
            name = R.string.aosp_charging_ripple_hide_native.t,
            summary = R.string.aosp_charging_ripple_hide_native_summary.t,
            displayWhen = DisplayConditions.disabledUnless(Keys.SystemUI.aospChargingRipple),
        )
    }
}
