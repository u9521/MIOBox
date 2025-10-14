# How to Capture and Upload Logs

> [简体中文](logging.md)

MIOBox's hook module emits logs through [`HookLog`](../../hook/src/main/java/u9521/mioBox/hook/base/HookLog.kt) (tag prefix `MIOBox/<scope>`), and LSPosed Manager automatically collects both module logs and system `logcat` when exporting logs. When filing a bug report, **simply reproduce the issue and export the log file from LSPosed Manager**—no separate third-party `logcat` tool is required.

## 1. Enable `logcat` Output on RedMagic OS / MyOS

RedMagic OS / MyOS sets the system property `log.tag` to `S` (silent) by default, preventing LSPosed and `adb logcat` from capturing useful logs.

> [!NOTE]
> Avoid enabling the built-in "Keep log always on" option inside the system Feedback app: it continuously writes log files to `/data/local/vendor_logs` and does not automatically clean them up after turning it off.

Choose one of the two methods below to enable `logcat`:

### Option A: Install the Log Enabler Module (Recommended, Persistent)

1. Download the latest release zip from [MagiskModule_ztephone_enable_logd Releases](https://github.com/u9521/MagiskModule_ztephone_enable_logd/releases).
2. Install it in Magisk / KernelSU / APatch and reboot your device.
3. The module restores `logd` output on boot without writing background log files to `/data/local/vendor_logs`.

### Option B: Temporary `setprop` (Until Next Reboot)

If you prefer not to install a module, clear the silent `log.tag` level temporarily via ADB or an on-device root shell (resets after reboot):

```bash
# Via ADB from a computer
adb shell 'su -c "setprop log.tag \"\""'

# Or directly in an on-device root shell (e.g. Termux)
su -c 'setprop log.tag ""'
```

On some builds, `adb shell setprop log.tag ""` may also work directly.

## 2. Enable Module Debug Log and Reproduce the Issue

1. Open MIOBox and turn on **Settings → Enable module debug log** (`debugLog` in [`Keys`](../../config/src/main/java/u9521/mioBox/config/model/Keys.kt), takes effect immediately).
2. *(Optional)* Open **LSPosed Manager → Logs** and clear old logs first to reduce noise.
3. Verify the target scope is enabled in LSPosed. If the affected feature requires a host restart, restart the target host process (or reboot) first.
4. Perform the exact actions needed to **reproduce the issue**.

## 3. Export and Upload Logs from LSPosed After Reproducing

1. **After reproducing the issue**, open **LSPosed Manager → Logs**.
2. Confirm logs are being recorded (if empty, revisit [Step 1](#1-enable-logcat-output-on-redmagic-os--myos) to verify `logcat` is enabled).
3. Tap the top-right menu and choose **Save / Export logs** to generate the log archive (usually a `.zip` or `.log` file).
4. Drag and drop the exported log file directly into the **LSPosed Logs** field of the GitHub Issue form.
5. For **DexKit deobfuscation failures**, **long-press "Deobfuscation tables"** on MIOBox Home to copy the complete `DexTable` JSON debug dump and paste it into the issue (tap to preview; you can also **long-press "Module Version"** on Home to copy the version directly).

## 4. Cleanup & Privacy Notice

- Once done, turn off **Settings → Enable module debug log** in MIOBox to avoid unnecessary log overhead during daily use.
- Exported LSPosed archives contain device metadata, package names, and system `logcat` entries. If concerned about privacy, inspect the archive before uploading and redact any sensitive personal data (accounts, phone numbers, IMEI, clipboard contents, etc.).
