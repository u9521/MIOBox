# Agent Note: 双进程硬开启 AOSP PiP2

Status: implemented

## Problem

RedMagicOS 11.0.8MR6（A16）中，SystemUI 的 `com.android.wm.shell.FeatureFlagsImpl#enablePip2()` 返回 false，且 WM Server 的 `com.android.server.wm.ActivityTaskManagerService#isPip2ExperimentEnabled()` 被编译为常量 false。只 hook SystemUI 的 `enablePip2` 会让 SystemUI 切到 PiP2、server 仍走 legacy PiP1：`RootWindowContainer.moveActivityToPinnedRootTaskInner` 置 `mWaitForEnteringPinnedMode` 并 `scheduleTimeoutAbortPipEnter`（1s），且不产生带 TaskFragmentToken 的 `PipChange`，进 PiP 约 1s 后被 `Task.abortPipEnter` 退回，无崩溃。

## Decision

新增双进程开关 `Keys.SystemUI.enableAospPip2`（默认关，`ApplyEffect.RestartDevice`）：

- `EnableAospPip2Server`（android/system_server）：反射置 `ActivityTaskManagerService.sIsPip2ExperimentEnabled=TRUE` 并 hook `isPip2ExperimentEnabled()` 返回 true；精准 Deopt `com.android.server.wm.*` 中读取该 gate 的方法（不 Deopt.all 核心类）。
- `EnableAospPip2Shell`（com.android.systemui）：hook `FeatureFlagsImpl#enablePip2`、`Flags#enablePip2`、`PipUtils#isPip2ExperimentEnabled` 返回 true 并覆盖其静态缓存，Deopt 对应调用者；把 `pip2.phone.PipMenuView` 的 24dp `pip_action_size` 按 48dp 还原（仅实例视图，不改全局资源）；并在 `pip2.phone.PipDismissTargetHandler#init()` 后强制实例字段 `mEnableDismissDragToEdge=true`，恢复 AOSP 底部拖拽销毁（ROM 将 `config_pipEnableDismissDragToEdge` 设为 false，导致磁吸靶仍在但销毁动作被 gate，出现振动后卡死）。

两插件均 `ReloadPolicy.RESTART_HOST`，需在 LSPosed 同时勾选 android 与 com.android.systemui 作用域并重启设备。

## Alternatives considered

- 只 hook SystemUI `enablePip2`：server 仍 legacy PiP1，进 PiP 即消失（`mWaitForEnteringPinnedMode` + 1s abort），否决。
- 仅还原 PiP1 菜单皮肤：稳定但不是用户想要的 PiP2，未采用。
- 直接改 `framework`/`services`：需替换系统 jar，超出模块能力。

## Consequences

- 行为与验证：PiP2 在本 ROM 属被总开关关闭的实现；2026-12-01 真机验证滑动手势/按钮/自动进入、菜单与底部拖拽销毁均正常，后续仍需关注退出与 Launcher 归位动画回归。
- 依赖双进程作用域；仅启用单侧会复现 PiP 消失。
- 已修复 PiP2 拖拽到磁吸区“振动后不跟手/不销毁”：强制 `mEnableDismissDragToEdge=true` 后恢复吸附动画、销毁圆环与松手销毁。
- 开启前须重启设备；48dp 修正仅作用于 PiP2 菜单，不影响全局。
