package u9521.mioBox.hook.components.systemui

import u9521.mioBox.hook.base.AppHook
import u9521.mioBox.hook.components.systemui.color.SystemUIColorPlugin
import u9521.mioBox.hook.kernel.FeaturePlugin

/** com.android.systemui hooks. */
object SystemUIHook : AppHook {
    override val packages: List<String> = listOf("com.android.systemui")

    override val plugins: List<FeaturePlugin<*>> = listOf(
        SingleHandModeOffset,
        SystemUIColorPlugin,
        AospChargingRipple,
        GestureDefaultDigitalAssist,
        RestoreAospGestureNavigation,
        EnableAospPip2Shell,
        DisableScreenOffFingerprintShell,
        NoVibrateOnVolumeKeyLongPress,
        ToastSystemAppIcon,
        UnhideClipboardOverlay,
        LockscreenVolumeKeys,
        KeyguardStatusBarFontRestore,
        QsCustomLayout,
        QsFiveGTile,
        QsHeaderFontRestore,
        QsHeaderShortcut,
        QsHeaderShowControl,
        AospNotificationStyle,
        AutoHideBluetoothIcon,
        BatteryIconAdjust,
        FanRefreshRateIconAlign,
        HideMobileDataIndicator,
        HideWifiDataIndicator,
        StatusBarFontRestore,
        StatusBarDoubleTapToSleep,
        NetworkSpeed,
        CustomClock,
    )
}
