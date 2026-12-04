# MIOBox

> [简体中文](README.md)

An open-source LSPosed module for **RedMagic OS** and **MyOS**, built on libxposed API 102 and Jetpack Compose. It provides system enhancements across System Framework, SystemUI, Launcher, Package Installer, Settings, and System Update, along with offline DexKit deobfuscation and device diagnostics.

## Compatibility & Notice

- **Target OS**: RedMagic OS 11 / MyOS (**Android 16**) only. **RedMagic OS 9 (Android 14) is no longer supported.** See [Compatibility & Tested Devices](docs/guide/compatibility.en.md) for verified devices, archived reports, and per-feature test reports.
- **Minimum Requirements**: **Android 16** for hook features (the APK can be installed on Android 12L+ / `minSdk = 32` for UI preview only), and a libxposed API 101+ / 102 framework (such as LSPosed).
- **Root Access (Optional)**: Only required for in-app one-tap scope restarts. Configuration editing works without Root by restarting host processes manually.

Before you start:

1. Modifying system frameworks and system apps carries compatibility risks. Review in-app notes and back up important data before enabling unfamiliar options.
2. Feature availability on untested ROM builds depends on local DexKit deobfuscation results. After a system update, check the deobfuscation status on MIOBox Home and force-rebuild in Settings if needed.
3. This project is intended for learning and personal customization only.

## Scopes & Features

The table below summarizes the default scopes declared by MIOBox. Follow the detail links for the full list of options and how each takes effect:

| Scope                   | Package / Process                           | Summary                                                                                                                                                  | Details                                                           |
|:------------------------|:--------------------------------------------|:---------------------------------------------------------------------------------------------------------------------------------------------------------|:------------------------------------------------------------------|
| System Framework        | `android` (`system`)                        | Secure capture, power-key assistant, installer/permission/share/chooser restore, telemetry blocking, notifications, freeform, volume steps, airplane mode, and WLAN | [View details](docs/guide/features.en.md#system-framework)        |
| SystemUI                | `com.android.systemui`                      | Custom clocks, AOSP notifications/gesture nav/PiP2, dual-row network speed, status bar & battery icons, QS layout, lock screen fingerprint & charging ripple        | [View details](docs/guide/features.en.md#systemui)                |
| Package Installer       | `com.android.packageinstaller`              | Hide Pure Install, skip security scan, native CTS installer UI                                                                                                      | [View details](docs/guide/features.en.md#package-installer)       |
| Launcher                | `com.zte.mifavor.launcher`                  | Resizable activity spoof, blacklisted apps, remove Minor Mode icon, bottom-corner assistant, predictive back scale fix, AOSP drawer scrim, Recents wallpaper black screen fix, and hiding default launcher in Recents | [View details](docs/guide/features.en.md#launcher)                |
| Settings                | `com.android.settings`                      | Skip USB install verification, expose voice assistant & swipe-to-assistant switches, WLAN share password, lift max year cap                                         | [View details](docs/guide/features.en.md#settings)                |
| System Update           | `com.zte.zdm`                               | Block updates, log update XML, spoof reported device & MO fields                                                                                         | [View details](docs/guide/features.en.md#system-update)           |
| Smart Recommendations   | `com.zte.recommend`                         | Works with System Framework to lift the 4+ minimized freeform floating icon cap                                                                          | [View details](docs/guide/features.en.md#smart-recommendations)   |
| Other System Components | `com.android.permissioncontroller` & 3 more | Third-party default launcher, mute NFC sound, dual-app limits, MTP browsing & root name                                                                  | [View details](docs/guide/features.en.md#other-system-components) |

## Download & Installation

- **Stable Releases**: Download the `arm64-v8a` APK from [GitHub Releases](https://github.com/u9521/MIOBox/releases) (`x86_64` builds can be obtained from GitHub Actions CI artifacts).
- **CI Builds**: Development builds are available from [GitHub Actions](https://github.com/u9521/MIOBox/actions/workflows/build.yml).

Setup steps:

1. Install the MIOBox APK, enable the module in LSPosed Manager, and check the target scopes.
2. Open MIOBox to run the offline DexKit deobfuscation scan and wait until the "Deobfuscation tables" card on Home reports ready.
3. Configure features per scope. Most options hot-reload immediately; options requiring a scope restart or device reboot are clearly marked (toggle **Help Mode** in the top bar and tap any setting for details and deobfuscation dependencies).
4. Use **Settings** to back up or restore all preferences as JSON, or tap the status and SU permission cards on Home to inspect framework and root diagnostics.

## Troubleshooting & Feedback

Before opening an issue:

1. Verify that the relevant scope is enabled in LSPosed and that you restarted the host process or device when required.
2. For broken hooks or new ROM adaptation, check "Deobfuscation tables" on MIOBox Home— **long-press "Deobfuscation tables"** to copy the full JSON dump, and **long-press "Module Version"** to copy the version string.
3. Follow the [Log Capture Guide](docs/guide/logging.en.md) to enable `logcat` and module debug logging, reproduce the issue, export logs from LSPosed Manager, and submit a report via [GitHub Issues](https://github.com/u9521/MIOBox/issues).

## Development & Build

See the [Development & Build Guide](docs/dev/README.md) (Chinese) for full documentation.

## Acknowledgements

- [WooBoxForRedmagicOS](https://github.com/u9521/WooBoxForRedmagicOS)
- [DisableFlagSecure](https://github.com/LSPosed/DisableFlagSecure)
- [DexKit](https://github.com/LuckyPray/DexKit)

## License

Licensed under [GPL-3.0-or-later](LICENSE).
