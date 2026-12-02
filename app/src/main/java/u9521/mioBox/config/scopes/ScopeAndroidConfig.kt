package u9521.mioBox.config.scopes

import u9521.mioBox.R
import u9521.mioBox.config.dsl.buildConfig
import u9521.mioBox.config.dsl.intSlider
import u9521.mioBox.config.dsl.macEditor
import u9521.mioBox.config.dsl.stringInput
import u9521.mioBox.config.dsl.switch
import u9521.mioBox.config.model.ApplyEffect
import u9521.mioBox.config.model.DisplayConditions
import u9521.mioBox.config.model.Keys
import u9521.mioBox.config.model.NodeMeta
import u9521.mioBox.config.model.t

/**
 * Android / System Framework scope configuration.
 * Scope ID: "android"
 *
 * Categories: Features, Notification, Small Window, Sound, Airplane Mode, WLAN, Debug
 */
val scopeAndroidConfig = buildConfig {

    // ─── Features ────────────────────────────────────────────────
    category(
        key = "cat_android_features",
        name = R.string.features.t,
    ) {
        switch(
            key = Keys.Android.disableFlagSecure,
            name = R.string.disable_flag_secure.t,
            summary = R.string.disable_flag_secure_summary.t,
        )
        switch(
            key = Keys.Android.longPowerKeyWakeupAssist,
            name = R.string.long_power_key_wakeup_assist.t,
            summary = R.string.long_power_key_wakeup_assist_tips.t,
        )
        switch(
            key = Keys.Android.removeInstallerHijack,
            name = R.string.remove_installer_hijack.t,
            summary = R.string.remove_installer_hijack_tips.t,
        )
        switch(
            key = Keys.Android.optimizePermissionControllerIntent,
            name = R.string.optimize_permission_controller_intent.t,
            summary = R.string.optimize_permission_controller_intent_tips.t,
        )
        switch(
            key = Keys.Android.restoreNativeShareSheet,
            name = R.string.restore_native_share_sheet.t,
            summary = R.string.restore_native_share_sheet_tips.t,
        )
        switch(
            key = Keys.Android.restoreNativeAppChooser,
            name = R.string.restore_native_app_chooser.t,
            summary = R.string.restore_native_app_chooser_tips.t,
            meta = NodeMeta(
                applyEffect = ApplyEffect.RestartDevice,
                helpNote = R.string.help_note_restore_native_app_chooser.t,
            ),
        )
        switch(
            key = Keys.Android.blockTelemetryService,
            name = R.string.block_telemetry_service.t,
            summary = R.string.block_telemetry_service_tips.t,
            meta = NodeMeta(
                applyEffect = ApplyEffect.RestartDevice,
                helpNote = R.string.help_note_block_telemetry.t,
            ),
        )
    }

    // ─── Notification ────────────────────────────────────────────
    category(
        key = "cat_android_notification",
        name = R.string.notification.t,
    ) {
        switch(
            key = Keys.Android.removeAlertWindowNotify,
            name = R.string.remove_alert_windows_notification.t,
            summary = R.string.remove_alert_windows_notification_tips.t,
        )
        switch(
            key = Keys.Android.blockNotifySoundScreenOn,
            name = R.string.block_notification_sound_screen_on.t,
            summary = R.string.block_notification_sound_screen_on_tips.t,
        )
    }

    // ─── Small Window ────────────────────────────────────────────
    category(
        key = "cat_android_windowreply",
        name = R.string.windowreply.t,
    ) {
        switch(
            key = Keys.Android.removeWindowReplyAppRestriction,
            name = R.string.remove_window_reply_app_restriction.t,
        )
        switch(
            key = Keys.Android.removeWindowReplyCountRestriction,
            name = R.string.remove_window_reply_count_restriction.t,
            summary = R.string.remove_window_reply_count_restriction_tips.t,
        )
    }

    // ─── Sound ───────────────────────────────────────────────────
    category(
        key = "cat_android_sound",
        name = R.string.sound.t,
    ) {
        val restartDevice = NodeMeta(applyEffect = ApplyEffect.RestartDevice)
        switch(
            key = Keys.Android.alarmVolumeStepsSwitch,
            name = R.string.alarm_volume_steps_switch.t,
            summary = R.string.volume_steps_restart_tips.t,
            meta = restartDevice,
        )
        intSlider(
            key = Keys.Android.alarmVolumeSteps,
            name = R.string.volume_steps_slider.t,
            range = 3..50,
            unit = R.string.unit_steps.t,
            meta = restartDevice,
            displayWhen = DisplayConditions.disabledUnless(Keys.Android.alarmVolumeStepsSwitch),
        )
        switch(
            key = Keys.Android.mediaVolumeStepsSwitch,
            name = R.string.media_volume_steps_switch.t,
            summary = R.string.media_volume_steps_summary.t,
            meta = restartDevice,
        )
        intSlider(
            key = Keys.Android.mediaVolumeSteps,
            name = R.string.volume_steps_slider.t,
            range = 3..50,
            unit = R.string.unit_steps.t,
            meta = restartDevice,
            displayWhen = DisplayConditions.disabledUnless(Keys.Android.mediaVolumeStepsSwitch),
        )
        switch(
            key = Keys.Android.notifyVolumeStepsSwitch,
            name = R.string.notify_volume_steps_switch.t,
            summary = R.string.volume_steps_restart_tips.t,
            meta = restartDevice,
        )
        intSlider(
            key = Keys.Android.notifyVolumeSteps,
            name = R.string.volume_steps_slider.t,
            range = 3..50,
            unit = R.string.unit_steps.t,
            meta = restartDevice,
            displayWhen = DisplayConditions.disabledUnless(Keys.Android.notifyVolumeStepsSwitch),
        )
        switch(
            key = Keys.Android.ringVolumeStepsSwitch,
            name = R.string.ring_volume_steps_switch.t,
            summary = R.string.volume_steps_restart_tips.t,
            meta = restartDevice,
        )
        intSlider(
            key = Keys.Android.ringVolumeSteps,
            name = R.string.volume_steps_slider.t,
            range = 3..50,
            unit = R.string.unit_steps.t,
            meta = restartDevice,
            displayWhen = DisplayConditions.disabledUnless(Keys.Android.ringVolumeStepsSwitch),
        )
        switch(
            key = Keys.Android.vcCallVolumeStepsSwitch,
            name = R.string.vc_call_volume_steps_switch.t,
            summary = R.string.volume_steps_restart_tips.t,
            meta = restartDevice,
        )
        intSlider(
            key = Keys.Android.vcCallVolumeSteps,
            name = R.string.volume_steps_slider.t,
            range = 3..50,
            unit = R.string.unit_steps.t,
            meta = restartDevice,
            displayWhen = DisplayConditions.disabledUnless(Keys.Android.vcCallVolumeStepsSwitch),
        )
    }

    // ─── Airplane Mode ───────────────────────────────────────────
    category(
        key = "cat_android_airplane",
        name = R.string.airplane_mode.t,
    ) {
        switch(
            key = Keys.Android.airplaneModeKeepBt,
            name = R.string.airplane_mode_keep_bt.t,
            summary = R.string.airplane_mode_keep_bt_tips.t,
        )
        switch(
            key = Keys.Android.airplaneModeKeepWlan,
            name = R.string.airplane_mode_keep_wlan.t,
            summary = R.string.airplane_mode_keep_wlan_tips.t,
        )
    }

    // ─── WLAN ────────────────────────────────────────────────────
    category(
        key = "cat_android_wlan",
        name = R.string.wlan_server.t,
    ) {
        val restartWlan = ApplyEffect.Custom(R.string.help_effect_restart_wlan.t)
        val reconnectWlan = ApplyEffect.Custom(R.string.help_effect_reconnect_wlan.t)
        val restartHotspot = ApplyEffect.Custom(R.string.help_effect_restart_hotspot.t)
        switch(
            key = Keys.Android.telecomWlanCc,
            name = R.string.telecom_wlan_cc.t,
            summary = R.string.telecom_wlan_cc_tips.t,
            meta = NodeMeta(applyEffect = restartWlan, helpNote = R.string.help_note_wlan_cc.t),
        )
        stringInput(
            key = Keys.Android.telecomWlanCcSet,
            name = R.string.telecom_wlan_cc_set.t,
            meta = NodeMeta(applyEffect = restartWlan, helpNote = R.string.help_note_wlan_cc.t),
            displayWhen = DisplayConditions.disabledUnless(Keys.Android.telecomWlanCc),
        )
        switch(
            key = Keys.Android.pinStaMac,
            name = R.string.pin_sta_mac.t,
            summary = R.string.pin_sta_mac_tips.t,
            meta = NodeMeta(applyEffect = reconnectWlan),
        )
        macEditor(
            key = Keys.Android.pinStaMacSet,
            name = R.string.pin_sta_mac_set.t,
            meta = NodeMeta(applyEffect = reconnectWlan),
            displayWhen = DisplayConditions.disabledUnless(Keys.Android.pinStaMac),
        )
        switch(
            key = Keys.Android.pinApBssid,
            name = R.string.pin_ap_bssid.t,
            summary = R.string.pin_ap_bssid_tips.t,
            meta = NodeMeta(applyEffect = restartHotspot, helpNote = R.string.help_note_pin_ap_bssid.t),
        )
        macEditor(
            key = Keys.Android.pinApBssidSet,
            name = R.string.pin_ap_bssid_set.t,
            meta = NodeMeta(applyEffect = restartHotspot, helpNote = R.string.help_note_pin_ap_bssid.t),
            displayWhen = DisplayConditions.disabledUnless(Keys.Android.pinApBssid),
        )
    }
}
