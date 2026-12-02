# Agent Note: 关闭纯黑屏熄屏指纹识别

Status: implemented

## Problem

A16（RedMagicOS 11.0.8MR6）熄屏（含 AOD）下触摸指纹区即可解锁。目标：熄屏（含 AOD）禁止指纹；亮屏锁屏、应用内/支付、双击亮屏正常。

演进：

1. 双进程方案改 system_server `isFingerprintTp`：真机（已重启、server Hook 已加载）仍「约 2 秒亮屏」——只要 HAL 维持 AuthenticationClient `State:2`，Goodix 光学指纹会自触发，约 2 秒后经 `BiometricUnlockController` 唤醒。根因是客户端/HAL 被维持，非「未重启」。
2. 单进程版用 `Display.getState()` 判 AOD：`handleFinishedGoingToSleep` 时 `mDeviceInteractive` 已 false 但 `getState()` 滞后 `STATE_ON` 误放行，`dumpsys` 仍 `State:2`。
3. 极简版仍强制 `isFingerprintDiabled`/`isFingerStateModeOffDisabled -> true`：熄屏不识别，但 **松手或约 4 秒后直接亮屏跳密码（PrimaryBouncer）**。根因：`FPUnderLcdFeature16:316` 的 `areameet_up` 分支 `(mFingerprintState==10 || isFingerStateModeOffDisabled())` 命中即派发 `mHandleBouncerRunnable`→`handleShowBouncerInUI`→`wakeUpAndShowBouncer()`（`PowerManager.wakeUp(...,"android.policy:FINGERPRINT")`+置 `mPendingShowBouncer`）；4 秒路径为客户端连败→`handleFingerprintNormalWhenScreenOff`→`wakeUpAndShowBouncer()`。两出口均汇合于 `BiometricUnlockControllerAdapt#wakeUpAndShowBouncer()`/`onAuthFailedShowBounce()`。

## Decision

SystemUI 单进程，仅勾 `com.android.systemui` 作用域、热生效。开关 `Keys.SystemUI.disableScreenOffFingerprint`。不读 display、不区分 AOD 图标。

- `KUM#shouldListenForFingerprint(boolean)`：关→放行；原值 false→false；`!isDeviceInteractive()||isDreaming()`（熄屏/AOD）→false（KUM 随即 `stopListeningForFingerprint()` 取消 AuthenticationClient）；否则 true。
- `KUM#updateFingerprintListeningState(int)`：熄屏且 `i==0` 时 arg0 改 `2`，避免 `i==0` 忽略停止，确保真正取消。
- 熄灭 Bouncer 出口：`BiometricUnlockControllerAdapt#wakeUpAndShowBouncer()`/`#onAuthFailedShowBounce(boolean)` 仅在 `enabled && isSleeping()`（`!isDeviceInteractive||isDreaming`，`PowerManager.isInteractive` 兜底）时 return； **亮屏 3/5 连败跳密码也走这两出口，亮屏必须放行**。`handleFingerprintNormalWhenScreenOff` 熄屏时 no-op。
- `updateDozing(boolean)`：`dozing==true` 时 `callFingerprintManagerSemdMessageInfo(8,0)` 干净移除（A14），跳过 A16 `msg 12` 隐形窗；`dozing==false` 放行以正常显示图标。核实：`(8,0)`→`removeAllFloatWindow` 真实移除；`(10,0)`→`setSensorViewByStatus`→`createAuthenticateSensorWindow` 反而重建，故取 `(8,0)`。
- `UdfpsController#isScreenOffUnlockEnabled()`→false。
- **删除有害 Hook**：不再强制 `isFingerprintDiabled`/`isFingerStateModeOffDisabled -> true`（后者即 `areameet_up` 拉 Bouncer 元凶）。

Deopt（防内联绕过）：KUM（`shouldListenForFingerprint`/`updateFingerprintListeningState(Public)`/`handleStartedGoingToSleep`/`handleFinishedGoingToSleep`/`handleStartedWakingUp`/`handleDreamingStateChanged`）；`FingerprintUnderLcdFeature`（`updateDozing`/`handleAodAreameetDownCmd`/混淆 `handleTap`/`handleShowBouncerInUI`）；`BiometricUnlockControllerAdapt`（`wakeUpAndShowBouncer`/`onAuthFailedShowBounce`/`handleFingerprintNormalWhenScreenOff`/`handleFingerprintNormalWhenScreenOn` + `$1#onFinishedWakingUp`）；`KeyguardIndicationControllerAdapt#handleOnFingerprintError`。

（已删除 `DisableScreenOffFingerprintServer.kt` 与其注册。）

## Alternatives considered

- 双进程+精确 Deopt：根因是客户端/HAL 仍被维持（重启并加载 server Hook 仍约 2 秒唤醒），server 只是补救，否决。
- `Display.getState()`+AOD 判定：`STATE_ON` 滞后误放行、`dumpsys` 仍 `State:2`，否决。
- 强制 `isFingerprintDiabled`/`isFingerStateModeOffDisabled -> true`：`areameet_up` 主动派 Bouncer，松手即跳密码，否决。
- 只 hook `updateDozing`：客户端仍可能启动、HAL 停 `State:2`，否决为主（保留纵深）。

## Consequences

- 熄屏（含 AOD）不触发指纹：AuthenticationClient 取消、HAL 不停 `State:2`、无约 2 秒自触发唤醒。
- 真机实测通过（2026-12-01）：熄屏下 `dumpsys fingerprint` 无活跃 `com.android.systemui` 客户端。
- 已知限制：熄屏显示（AOD）指纹解锁失效；无法在指纹区双击亮屏。
- 亮屏连败跳密码、亮屏指纹、应用内/支付指纹正常；仅 `com.android.systemui` 作用域，热生效、无需重启。
- 目标缺失时 `warn` 降级，不崩溃。
