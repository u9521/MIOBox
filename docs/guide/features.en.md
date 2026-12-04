# Scopes & Features Reference

> [简体中文](features.md)

This page lists all features currently provided by MIOBox, grouped by Xposed scope, together with how each change takes effect. You can also toggle **Help Mode** in the top bar inside MIOBox and tap any setting to inspect its localized description, current/default values, and deobfuscation status.

> [!NOTE]
> MIOBox now supports **RedMagic OS 11 / MyOS (Android 16)** only; RedMagic OS 9 (Android 14) is no longer supported. Actual feature availability depends on your ROM version and local DexKit deobfuscation results. See the [Compatibility & Tested Devices](compatibility.en.md) table for verified builds.

## System Framework

Target package / process: `android` (`system`)

### Features

| Feature                                                  | Description                                                                                                                                                                    | Effect          |
|:---------------------------------------------------------|:-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|:----------------|
| Allow capturing secure content                           | Clears `FLAG_SECURE` capture/recording restrictions and sets `VIRTUAL_DISPLAY_FLAG_SECURE` for virtual displays created by UID < 10000 processes or `MediaProjection` sessions | Instant         |
| Long-press power key to launch default digital assistant | Launches the system default digital assistant when long-press power voice assistant is enabled in Settings                                                                     | Instant         |
| Remove installer hijack                                  | Stops forced redirects to the stock package installer when installing APKs                                                                                                     | Instant         |
| Optimize permission controller intent                    | Automatically selects the current user's permission controller in multi-user or app-clone setups, avoiding app-clone chooser popups                                            | Instant         |
| Restore native share sheet                               | Restores the standard Android share sheet (may affect dual-app sharing; not recommended for dual-app users)                                                                    | Instant         |
| Restore native app chooser                               | Restores the AOSP-style app chooser dialog (`ResolverActivity`) instead of `ResolverActivityZTE`                                                                             | Reboot required |
| Block telemetry service startup                          | Blocks `system_server` telemetry and persistent startup/binding of `com.zte.analytics`, `com.zte.device.state`, and `cn.nubia.healthy`                                         | Reboot required |

### Notification

| Feature                                                   | Description                                                                            | Effect  |
|:----------------------------------------------------------|:---------------------------------------------------------------------------------------|:--------|
| Remove display over notification                          | Suppresses "displaying over other apps" notifications for newly triggered overlays     | Instant |
| Block notification sound and vibration while screen is on | Silences notification sound/vibration while unlocked; lock screen alerts remain normal | Instant |

### Freeform

| Feature                     | Description                                                                                                                   | Effect  |
|:----------------------------|:------------------------------------------------------------------------------------------------------------------------------|:--------|
| Remove freeform restriction | Removes the app allowlist restriction for freeform windows                                                                    | Instant |
| Remove freeform count limit | Removes the 3-window limit; also enable `com.zte.recommend` in LSPosed to lift the floating minimized-icon cap for 4+ windows | Instant |

### Sound

| Feature                                                       | Description                                                                                                                               | Effect          |
|:--------------------------------------------------------------|:------------------------------------------------------------------------------------------------------------------------------------------|:----------------|
| Alarm / Media / Notification / Ring / Voice call volume steps | Customizes volume step counts per audio stream (3–50 steps; enabling media volume steps may cause slider jank or Bluetooth volume quirks) | Reboot required |

### Airplane Mode

| Feature                                    | Description                                                                           | Effect  |
|:-------------------------------------------|:--------------------------------------------------------------------------------------|:--------|
| Keep Bluetooth on in airplane mode         | Keeps Bluetooth active when toggling airplane mode even without active media playback | Instant |
| Keep Wi-Fi and hotspot on in airplane mode | Keeps WLAN and personal hotspot enabled when toggling airplane mode                   | Instant |

### WLAN Service

| Feature                   | Description                                                                              | Effect          |
|:--------------------------|:-----------------------------------------------------------------------------------------|:----------------|
| Custom Wi-Fi country code | Overrides the WLAN country code (2-character alphanumeric code such as `CN`, `US`, `JP`) | Toggle WLAN     |
| Pin station MAC address   | Pins the station MAC address used when joining Wi-Fi (first byte must be even)           | Reconnect WLAN  |
| Pin hotspot BSSID         | Pins the hotspot broadcast BSSID (first byte must be even)                               | Restart hotspot |

## SystemUI

Target package: `com.android.systemui`

### Clock

| Feature                 | Description                                                                                                           | Effect  |
|:------------------------|:----------------------------------------------------------------------------------------------------------------------|:--------|
| Status bar clock format | Customizes the status bar clock with Java `SimpleDateFormat` patterns (auto-boosts refresh when seconds are included) | Instant |
| Drop-down clock format  | Customizes the notification shade / QS header clock format                                                            | Instant |
| Drop-down clock size    | Independently adjusts portrait and landscape drop-down clock text sizes                                               | Instant |

### Notification

| Feature                                                       | Description                                                                          | Effect           |
|:--------------------------------------------------------------|:-------------------------------------------------------------------------------------|:-----------------|
| AOSP notification style                                       | Restores AOSP-style status bar notification icons with configurable icon size (dp)   | Restart SystemUI |
| Align fan and refresh-rate icons with AOSP notification icons | Aligns stock fan and refresh-rate indicators visually with native notification icons | Instant          |
| Force show system app icon in toast                           | Forces system app toasts to display their app icon                                   | Instant          |

### Network Speed Display

| Feature                         | Description                                                                                             | Effect  |
|:--------------------------------|:--------------------------------------------------------------------------------------------------------|:--------|
| Refresh every second            | Increases network speed polling to once per second                                                      | Instant |
| Dual row network speed          | Displays upload and download speeds on two stacked lines with configurable text size and decimal places | Instant |
| Hide `/s` in speed unit         | Omits the `/s` suffix from speed units                                                                  | Instant |
| Hide network speed at low speed | Automatically hides the indicator at or below a configurable KiB/s threshold (`-1` always shows)        | Instant |

### Status Bar Icons

| Feature                                              | Description                                                                                                         | Effect  |
|:-----------------------------------------------------|:--------------------------------------------------------------------------------------------------------------------|:--------|
| Hide WLAN data indicator                             | Hides upload/download arrows next to the Wi-Fi icon                                                                 | Instant |
| Hide mobile data indicator                           | Hides upload/download arrows next to the cellular signal icon                                                       | Instant |
| Auto-hide Bluetooth icon when no device is connected | Hides the Bluetooth icon when Bluetooth is on but idle                                                              | Instant |
| Use default font for clock, date, and battery        | Restores the default system font for status bar clock, date, battery, network speed, and QS/lockscreen carrier text | Instant |
| Double-tap status bar to sleep                       | Double-tap the status bar to lock and turn off the screen                                                           | Instant |

### Battery Icon Adjustments

| Feature                            | Description                                                          | Effect  |
|:-----------------------------------|:---------------------------------------------------------------------|:--------|
| Show battery icon                  | Controls battery icon visibility and charging indicator placement    | Instant |
| Show charging icon when plugged in | Controls whether the charging bolt is displayed while plugged in     | Instant |
| Custom charging icon color         | Sets independent charging icon colors for dark and light backgrounds | Instant |
| Hide battery (%)                   | Hides the percentage sign next to the battery level                  | Instant |

### Quick Settings Panel

| Feature                               | Description                                                                              | Effect  |
|:--------------------------------------|:-----------------------------------------------------------------------------------------|:--------|
| Custom rows and columns               | Customizes portrait, landscape, and edit-mode QS tile grid dimensions                    | Instant |
| Show carrier in Quick Settings        | Toggles carrier label visibility in the QS header                                        | Instant |
| Show search button in Quick Settings  | Forces the QS header search button shown or hidden regardless of search app installation | Instant |
| Tap date to open third-party calendar | Redirects QS header date taps to a third-party calendar app                              | Instant |
| Tap search to open browser            | Redirects QS search button taps to the default browser                                   | Instant |
| Restore 5G QS tile                    | Restores the hidden 5G quick settings tile                                               | Instant |

### Lock Screen

| Feature                                 | Description                                                                                                                                                  | Effect  |
|:----------------------------------------|:-------------------------------------------------------------------------------------------------------------------------------------------------------------|:--------|
| Allow volume adjustment on lock screen  | Allows hardware volume keys to adjust volume on the lock screen                                                                                              | Instant |
| Disable fingerprint while screen is off | Stops fingerprint listening while the screen is off (including AOD); AOD screen-off fingerprint and double-tap-to-wake in the fingerprint area will not work | Instant |

### Features

| Feature                                          | Description                                                                                                                               | Effect           |
|:-------------------------------------------------|:------------------------------------------------------------------------------------------------------------------------------------------|:-----------------|
| Use default digital assistant for gesture        | Redirects the assistant gesture to the system default digital assistant                                                                   | Instant          |
| Disable vibration when long-pressing volume keys | Suppresses haptic feedback during volume key long-press                                                                                   | Instant          |
| Restore Android native clipboard overlay         | Restores the AOSP bottom-left clipboard preview overlay                                                                                   | Instant          |
| Single-hand mode offset adjustment               | Customizes the vertical shift ratio in AOSP one-handed mode                                                                               | Instant          |
| AOSP wired charging ripple                       | Restores the AOSP wired charging ripple animation (with optional stock lockscreen animation hiding)                                       | Instant          |
| Restore AOSP gesture navigation                  | Disables the OEM full-screen gesture so AOSP owns edge-back/predictive back and restores the four-colour assistant progress animation     | Restart SystemUI |
| Force AOSP PiP2 implementation                   | Enables AOSP PiP2 in both processes and restores native picture-in-picture style and behavior (including menu sizing and drag-to-dismiss) | Reboot required  |

## Package Installer

Target package: `com.android.packageinstaller`

| Feature                       | Description                                   | Effect  |
|:------------------------------|:----------------------------------------------|:--------|
| Hide "Pure Install" component | Hides the Pure Install toggle and risk prompt | Instant |
| Skip security scan            | Bypasses pre-install APK security scanning    | Instant |
| Spoof CTS mode                | Uses the native CTS package installation UI   | Instant |

## Launcher

Target package: `com.zte.mifavor.launcher`

| Feature                                                  | Description                                                                                                                                                                         | Effect           |
|:---------------------------------------------------------|:------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|:-----------------|
| Spoof all activities as resizable                        | Makes the launcher treat all activities as freeform-capable (subject to framework limits)                                                                                           | Instant          |
| Show blacklisted apps                                    | Shows apps hidden by the launcher's built-in blacklist (e.g., Files, DTS Sound, depending on ROM version)                                                                           | Instant          |
| Allow removing the "Minor Mode" icon                     | Removes the launcher protection on the Minor Mode (`com.zte.usebalance`) icon so you can long-press or drag to remove it from the home screen (app stays installed)               | Instant          |
| Restore bottom-corner assistant gesture                  | Re-enables the AOSP bottom-corner swipe to invoke the default assistant (Android 16 only)                                                                                           | Instant          |
| Fix launcher layout staying shrunk after predictive back | Smoothly restores launcher layout scale and background depth after committing predictive back to Home (Android 16 only)                                                             | Instant          |
| Add AOSP-style app drawer scrim                          | Adds an AOSP-style frosted/semi-transparent rounded app drawer scrim, 34dp blur radius, contrasting foreground/status bar colors, and full-header drag-to-dismiss (Android 16 only) | Restart Launcher |
| Fix Recents wallpaper black screen                       | Fixes the black wallpaper on the Recents screen when a third-party launcher is the default, restoring the system semi-transparent scrim and background blur (Android 16 only)      | Instant          |
| Hide default launcher in Recents                       | When a third-party launcher is the default, hides the leftover default launcher card from Recents after swiping up from the home screen (Android 16 only)                        | Instant          |

## Settings

Target package: `com.android.settings`

| Feature                                         | Description                                                                                                 | Effect  |
|:------------------------------------------------|:------------------------------------------------------------------------------------------------------------|:--------|
| Disable USB install switch account verification | Skips account verification when enabling USB installation                                                   | Instant |
| Force show Quick Wake Google Assistant entry    | Exposes the Quick Wake entry under Practical Assistance to pair with the framework power-key hook                                                             | Instant |
| Force show "Swipe to invoke assistant" option   | Re-shows the hidden "Swipe to invoke assistant" switch under Practical assistance > Navigation > Gesture navigation (pairs with bottom-corner assistant)     | Instant |
| Modify maximum year in time settings            | Lifts the year 2099 cap in date/time settings (fun option)                                                  | Instant |
| Show password on WLAN share screen              | Shows the plaintext password on the System Settings WLAN QR share page and allows long-press selection/copy | Instant |

## System Update

Target package: `com.zte.zdm`

| Feature           | Description                                                                                                                                                                                                          | Effect  |
|:------------------|:---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|:--------|
| Block updates     | Blocks OTA download progress (turn off and force-stop System Update to resume)                                                                                                                                       | Instant |
| Log update info   | Prints fetched update XML (including download URL and changelog) to Xposed logs                                                                                                                                      | Instant |
| Spoof device info | Selectively overrides reported device and MO fields (model, manufacturer, IMEI, region, signature/version, fingerprint, InnerV, SwV, correlator, error code, auto-update, timestamps), including legacy SyncML paths | Instant |

## Smart Recommendations

Target package: `com.zte.recommend`

| Feature                                   | Description                                                                                                                                                | Effect  |
|:------------------------------------------|:-----------------------------------------------------------------------------------------------------------------------------------------------------------|:--------|
| Lift floating minimized freeform icon cap | Shares the "Remove freeform count limit" switch under System Framework; enable this scope in LSPosed to allow minimizing 4+ freeform windows to side icons | Instant |

## Other System Components

Groups 4 additional system component scopes:

| Component (Package)                                        | Feature                                      | Description                                                                                                  | Effect        |
|:-----------------------------------------------------------|:---------------------------------------------|:-------------------------------------------------------------------------------------------------------------|:--------------|
| Permission Controller (`com.android.permissioncontroller`) | Allow setting a third-party default launcher | Lifts the restriction on setting a third-party default launcher (Recents wallpaper disappearing and the leftover default launcher card can be handled with the Launcher "Fix Recents wallpaper black screen" and "Hide default launcher in Recents") | Instant       |
| NFC Service (`com.android.nfc`)                            | Disable NFC sound                            | Mutes NFC tap/read sounds                                                                                    | Instant       |
| App Clone (`com.zte.cn.doubleapp`)                         | Remove low-memory dual-app limit             | Lifts the 2-app clone limit on low-memory devices                                                            | Instant       |
| App Clone (`com.zte.cn.doubleapp`)                         | Allow cloning any app                        | Removes the dual-app whitelist so any installed app shown by the Dual App settings UI can be cloned          | Instant       |
| MTP Service (`cn.nubia.filebrowser`)                       | Hide category browsing in MTP                | Hides category browsing over USB MTP and stops creating the recent-files folder                              | Reconnect MTP |
| MTP Service (`cn.nubia.filebrowser`)                       | Rename MTP storage device name               | Customizes the storage root name shown in MTP path browsing                                                  | Reconnect MTP |
