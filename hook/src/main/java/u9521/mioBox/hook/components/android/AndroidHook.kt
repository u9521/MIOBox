package u9521.mioBox.hook.components.android

import u9521.mioBox.hook.base.AppHook
import u9521.mioBox.hook.kernel.FeaturePlugin

/** android / system_server hooks. */
object AndroidHook : AppHook {
    override val packages: List<String> = listOf("android")

    override val plugins: List<FeaturePlugin<*>> = listOf(
        KeepBluetoothInAirplaneMode,
        BlockNotificationSoundScreenOn,
        BlockTelemetryService,
        PowerLongPressWakeup,
        RemoveAlertWindowNotification,
        RemoveInstallerHijack,
        OptimizePermissionControllerIntent,
        RestoreNativeShareSheet,
        RestoreNativeAppChooser,
        RemoveWindowReplyAppRestriction,
        RemoveWindowReplyCountRestriction,
        EnableAospPip2Server,
        VolumeSteps,
        KeepWlanInAirplaneMode,
        WlanCountryCode,
        PinWlanStaMac,
        PinApBssid,
        DisableFlagSecure,
    )
}
