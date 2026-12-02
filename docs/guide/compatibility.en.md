# Compatibility & Tested Devices

> [简体中文](compatibility.md)

MIOBox now supports **RedMagic OS 11 / MyOS (Android 16)** only with a libxposed API 101+ / 102 framework (such as LSPosed); **RedMagic OS 9 / Android 14 is no longer supported**. The APK can be installed on Android 12L+ (`minSdk = 32`) for UI preview only, while hook features target and are maintained exclusively for Android 16; availability on other builds depends on local DexKit deobfuscation results and real-device testing.

This page lists recorded devices and OS builds only. Open an individual report for detailed per-feature test results.

## Tested Devices

| Device (Model)            | OS          | OS Version            | Internal Version            | Android             | Summary Status                           | Detailed Report                                                                           |
|:--------------------------|:------------|:----------------------|:----------------------------|:--------------------|:-----------------------------------------|:------------------------------------------------------------------------------------------|
| RedMagic 9 Pro (`NX769J`) | RedMagic OS | `RedMagicOS11.0.8MR6` | `GEN_CN_NX769SV3.0.0B08MR6` | Android 16 (API 36) | 78/79 verified working (1 partial issue) | [NX769J_RedMagicOS11.0.8MR6.md](../compatibility/NX769J_RedMagicOS11.0.8MR6.md) (Chinese) |

## Archived Devices (Unsupported)

> Support for the following builds has been discontinued. Reports are kept for archival reference only and compatibility is no longer maintained.

| Device (Model)            | OS          | OS Version                   | Internal Version         | Android             | Status                                            | Detailed Report                                                                     |
|:--------------------------|:------------|:-----------------------------|:-------------------------|:--------------------|:--------------------------------------------------|:------------------------------------------------------------------------------------|
| RedMagic 9 Pro (`NX769J`) | RedMagic OS | `RedMagicOS9.5.25_NX769J_NY` | `GEN_CN_NX769SV1.5.0B25` | Android 14 (API 34) | End of support (historical: 73/73 items verified) | [NX769J_RedMagicOS9.5.25.md](../compatibility/NX769J_RedMagicOS9.5.25.md) (Chinese) |
