package u9521.mioBox.config.model

object ChargeIndicatorPosition {
    const val DEFAULT = "default"
    const val INSIDE = "inside"
    const val OUTSIDE = "outside"
    const val HIDDEN = "hidden"
}

/**
 * Global SharedPreferences key definitions.
 *
 * Uses [boolKey], [intKey], and sibling delegates inside a [PrefKeyGroup]; property names
 * convert to snake_case and are prefixed with the group's declared prefix.
 *
 * Example: `Keys.SystemUI.dualRowNetworkSpeed` -> "systemui_dual_row_network_speed"
 */
object Keys {

    // ==========================================
    // Android / System Framework -> Prefix: "android_"
    // ==========================================
    object Android : PrefKeyGroup("android") {
        // Features
        val disableFlagSecure by boolKey()
        val longPowerKeyWakeupAssist by boolKey()
        val removeInstallerHijack by boolKey()
        val optimizePermissionControllerIntent by boolKey()
        val restoreNativeShareSheet by boolKey()
        val restoreNativeAppChooser by boolKey()
        val blockTelemetryService by boolKey()

        // Notification (system_server side)
        val removeAlertWindowNotify by boolKey()
        val blockNotifySoundScreenOn by boolKey()

        // Small Window
        val removeWindowReplyAppRestriction by boolKey()
        val removeWindowReplyCountRestriction by boolKey()

        // Sound
        val mediaVolumeStepsSwitch by boolKey()
        val alarmVolumeStepsSwitch by boolKey()
        val notifyVolumeStepsSwitch by boolKey()
        val ringVolumeStepsSwitch by boolKey()
        val vcCallVolumeStepsSwitch by boolKey()
        val alarmVolumeSteps by intKey(15)
        val mediaVolumeSteps by intKey(15)
        val notifyVolumeSteps by intKey(15)
        val ringVolumeSteps by intKey(15)
        val vcCallVolumeSteps by intKey(10)

        // Airplane Mode
        val airplaneModeKeepBt by boolKey()
        val airplaneModeKeepWlan by boolKey()

        // WLAN
        val telecomWlanCc by boolKey()
        val telecomWlanCcSet by stringKey("us")
        val pinStaMac by boolKey()
        val pinStaMacSet by stringKey("66:31:32:35:39:75")
        val pinApBssid by boolKey()
        val pinApBssidSet by stringKey("66:31:32:35:39:75")

        // Debug
        val debugLog by boolKey()
    }

    // ==========================================
    // SystemUI (Status bar, Notifications, Lock screen) -> Prefix: "systemui_"
    // ==========================================
    object SystemUI : PrefKeyGroup("systemui") {
        // Status bar network speed
        val networkSpeedRefreshSpeed by boolKey()
        val dualRowNetworkSpeed by boolKey()
        val dualRowSize by intKey(6)
        val dualRowDigitLen by intKey(3)
        val speedUnitHidePerSecond by boolKey()
        val lowSpeedHideKiloBytes by intKey(-1)

        // Clock
        val statusBarClockFormatSw by boolKey()
        val statusBarClockFormat by stringKey("HH:mm")
        val dropdownClockFormatSw by boolKey()
        val dropdownClockFormat by stringKey("HH:mm")
        val dropdownClockSizeSw by boolKey()
        val dropdownClockSizePortrait by intKey(48)
        val dropdownClockSizeLandscape by intKey(28)
        val statusbarFontRestore by boolKey()

        // Status bar icons (legacy keys)
        val hideWifiDataIndicator by boolKey()
        val hideMobileDataIndicator by boolKey()
        val hideBatteryPercent by boolKey()
        val autoHideBluetoothIcon by boolKey()
        val alignFanRefreshrateAosp by boolKey()

        // Quick Settings
        val qsCustomSwitch by boolKey()
        val qsCustomColumns by intKey(5)
        val qsCustomRows by intKey(3)
        val qsCustomColumnsLandscape by intKey(7)
        val qsCustomRowsLandscape by intKey(1)
        val qsCustomColumnsEditor by intKey(4)
        val qsCustomColumnsLandscapeOriginal by intKey(6)
        val qsShowCarrier by boolKey()
        val qsShowSearch by boolKey()
        val qsShortcutRedirCalendar by boolKey()
        val qsShortcutRedirSearch by boolKey()
        val qsFiveGTile by boolKey()

        // Battery
        val showBatteryMeter by boolKey(true)
        val chargeIndicatorPosition by stringKey(default = ChargeIndicatorPosition.DEFAULT)
        val showChargeIndicatorOnPower by boolKey()
        val customChargeIndicatorColor by boolKey()
        val chargeIndicatorLightColor by intKey(default = 0xFFFFD90E.toInt())
        val chargeIndicatorDarkColor by intKey(default = 0xFFC7A904.toInt())

        // Lock Screen
        val doubleTapToSleep by boolKey()
        val lockscreenAllowAdjustVolume by boolKey()
        val disableScreenOffFingerprint by boolKey()

        // Extra features present in hooks
        val toastForceShowSystemAppIcon by boolKey()
        val useAospNotify by boolKey()
        val aospIconSizeDp by intKey(16)

        // Features (SystemUI process)
        val enableAospPip2 by boolKey()
        val gestureUseDefaultDigitalAssist by boolKey()
        val restoreAospGestureNavigation by boolKey()
        val noVibrateVolKeyLongPress by boolKey()
        val unhideClipboardOverlay by boolKey()
        val aospSinglehandmodeAdjust by boolKey()
        val aospSinglehandmodeOffsetPercent by intKey(40)
        val aospChargingRipple by boolKey()
        val aospChargingRippleHideNative by boolKey()
    }

    // ==========================================
    // Package Installer -> Prefix: "installer_"
    // ==========================================
    object Installer : PrefKeyGroup("installer") {
        val skipApkScan by boolKey()
        val hidePurifySwitch by boolKey()
        val ctsMode by boolKey()
    }

    // ==========================================
    // Launcher -> Prefix: "launcher_"
    // ==========================================
    object Launcher : PrefKeyGroup("launcher") {
        val forceSupportResizeActivity by boolKey()
        val forceShowBlacklistApps by boolKey()
        val allowRemoveMinorsIcon by boolKey()
        val restoreAssistantGesture by boolKey()
        val fixPredictiveBackHomeScale by boolKey()
        val addDrawerScrim by boolKey()
        val fixThirdPartyRecentsWallpaper by boolKey()
        val hideDefaultHomeInRecents by boolKey()
    }

    // ==========================================
    // System Settings -> Prefix: "settings_"
    // ==========================================
    object Settings : PrefKeyGroup("settings") {
        val usbInstallSwitchSkipVerify by boolKey()
        val forceShowGaShortcutSwitch by boolKey()
        val funOverrideMaxyearSw by boolKey()
        val funOverrideMaxyear by intKey(2099)
        val forceShowSwipeToAssistantSwitch by boolKey()
        val wifiShareShowPassword by boolKey()
    }

    // ==========================================
    // System Update -> Prefix: "systemupdate_"
    // ==========================================
    object SystemUpdate : PrefKeyGroup("systemupdate") {
        val blockUpdate by boolKey()
        val logInfo by boolKey()
        val mockModelSw by boolKey()
        val mockModel by stringKey("NX769J")
        val mockManufactureSw by boolKey()
        val mockManufacture by stringKey("ZTE")
        val mockImeiSw by boolKey()
        val mockImei by stringKey("114514191981000")
        val mockLocalSw by boolKey()
        val mockLocal by stringKey("zh_CN")
        val mockSignSw by boolKey()
        val mockSign by stringKey("a2e44d1795185b8e3281444007effb7f_UNJ.REDMAGIC.FOTA.14.0.0.2409191549")
        val mockFingerprintSw by boolKey()
        val mockFingerprint by stringKey("nubia/NX769J/NX769J:14/UKQ1.230917.001/20250310.231626:user/release-keys")
        val mockInnerVSw by boolKey()
        val mockInnerV by stringKey("RedMagicOS9.5.25_NX769J_NY_GEN_CN_NX769SV1.5.0B25")
        val mockSwvSw by boolKey()
        val mockSwv by stringKey("RedMagicOS9.5.25_NX769J_NY_GEN_CN_NX769SV1.5.0B25_GEN_NY_CN")
        val mockCorrelatorSw by boolKey()
        val mockCorrelator by stringKey("1145141919810001400.UNJ.REDMAGIC.FOTA.14.0.0.2409191549")
        val mockErrcodeSw by boolKey()
        val mockErrcode by stringKey("601")
        val mockAutoUpdateSw by boolKey()
        val mockAutoUpdate by stringKey("true")
        val mockDownloadTimeSw by boolKey()
        val mockDownloadTime by stringKey("2025-03-10 23:33")
        val mockUpdateTimeSw by boolKey()
        val mockUpdateTime by stringKey("2025-03-10 23:33")
        val mockAutoUpdateTimeSw by boolKey()
        val mockAutoUpdateTime by stringKey("[wifi_auto_period:2][auto_period:7]")
    }

    // ==========================================
    // Other (NFC, App Double, MTP, etc.)
    // ==========================================
    object Other : PrefKeyGroup("other") {
        // NFC
        val muteNfcSound by boolKey()

        // Permission Controller
        val allowThirdpartyLauncher by boolKey()

        // App Double
        val rmDoubleLowMemoryLimit by boolKey()
        val doubleAnyApp by boolKey()

        // MTP Service
        val hideMtpCategoryBrowse by boolKey()
        val renameMtpStorageRootNameSw by boolKey()
        val mtpStorageRootName by stringKey("内部存储设备")
    }
}
