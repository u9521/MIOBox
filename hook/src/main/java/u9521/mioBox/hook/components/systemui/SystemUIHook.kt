package u9521.mioBox.hook.components.systemui

import u9521.mioBox.hook.base.AppHook
import u9521.mioBox.hook.components.systemui.color.SystemUIColorPlugin
import u9521.mioBox.hook.dex.DexQuery
import u9521.mioBox.hook.dex.ScopeDexQuerySet
import u9521.mioBox.hook.kernel.FeaturePlugin

private const val PKG_SYSTEMUI = "com.android.systemui"

/** com.android.systemui hooks. */
object SystemUIHook : AppHook {
    override val packages: List<String> = listOf(PKG_SYSTEMUI)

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

/** Deobfuscation contract for `com.android.systemui`. */
object SystemUIDexQueries : ScopeDexQuerySet(
    packageName = PKG_SYSTEMUI,
    schemaVersion = 2,
) {
    override val queries: List<DexQuery<*>> = listOf(NetworkSpeedDexQueries.netspeedRunner)
}
