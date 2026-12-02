# Agent Note: 还原 AOSP 边缘返回/返回指示器（预测返回）

Status: implemented

## Problem

RedMagicOS 11.0.8MR6（Android 16/API36）全屏手势下无预测返回 peek、无返回箭头，targetSdk>35 亦缺（真机实测）。根因：ZTE `com.zte.feature.fullscreen_gesture.FullScreenGestureFeature`（`@ProvidesFeature("FULL_SCREEN_GESTURE")`）在 `Feature` 构造时经 `Config.getBoolean("FULL_SCREEN_GESTURE")` 启用，`onSystemUiReady` 自绘左右 `GestureStub`（type=2027 overlay）并 `injectBackKeyEvent()` 注入 KEYCODE_BACK (4)，令 `EdgeBackGestureHandler#onInputEvent` 被 `EdgeBackGestureHandlerAdapt#handleMotionEvent` 短路，且 `forceNotUseEdgeBackPlugin()` 把 `mEdgeBackPlugin` 置 null。该 Feature 只接管边缘返回（及可选 floatassist hover），home/recents 由 Launcher Quickstep 负责。

## Decision

新增 [`RestoreAospGestureNavigation`](../../../../hook/src/main/java/u9521/mioBox/hook/components/systemui/RestoreAospGestureNavigation.kt)（systemui、`RESTART_HOST`、键 `Keys.SystemUI.restoreAospGestureNavigation`）：P0 hook `com.zte.base.Config#getBoolean(String)` 对 `"FULL_SCREEN_GESTURE"` 返回 false（兜底 `Feature#getMEnabled()` 仅对 FSGF 实例返回 false）；P1 `EdgeBackGestureHandlerAdapt#isHandlingGestures(boolean)` 返回入参（否则 `NavigationBarZte` 经 `VoiceGestureModule` 恒 true）；P3 兜底 `handleMotionEvent(InputEvent)`/`forceNotUseEdgeBackPlugin()` 返回 false；对 `Config/Feature/Adapt`、`EdgeBackGestureHandler` 关键方法及 `NavigationBarZte#isHandlingGestures` 做 Deopt 防内联。FSGF 不建 stub → `BackPanelController` 自然挂回，返回指示器与 AOSP 预测返回链路恢复。

数字助理不并入：既有 `gestureUseDefaultDigitalAssist` 已中和 `AssistManagerAdapt#handleStartAssist/getAssistInfoForUser`，组合即「AOSP 边缘返回 + 数字助理」。

## Alternatives considered

- 只 hook `EdgeBackGestureHandlerAdapt` 不关 `Config`：证伪。`GestureStub` 是独立可触摸 overlay，先在窗口层吃边缘触摸并注入 BACK 键，不阻止建窗 AOSP 拿不到触摸。
- 改 `ro.vendor.feature.sysui_full_screen_gesture`：`ro.*` 只读且需 vendor 层，运行时不可改，否决。
- 单点 hook `getMEnabled`：final 且高频、构造即缓存，故 `Config.getBoolean` 为主、`getMEnabled` 为兜底。
- 给目标 classloader 注入缺失 Flags 类：LSPosed 模块类对目标不可见，否决；改隔离该控制器。

## Consequences

- 生效需重启 SystemUI；home/recents 属 Launcher Quickstep 不受影响（已真机回归）。
- 回归风险：floatassist 边缘 hover 丢失；ZTE 双返回反馈被 AOSP 箭头取代；peek 仍需 `mBackAnimation` 非空 + 应用 opt-in（游戏空间防误触与 GameCC 顶部避让已于 2026-12-02 补回）。
- 2026-11-29 真机复测（RedMagicOS11.0.8MR6）：hooks 生效（`mEdgeBackPlugin=BackPanelController`、普通应用边缘返回正常）。新发现并修复三处：
    - P4 崩溃：开启后 AOSP `EdgeBackGestureHandler#onInputEvent` 末尾多执行一次 `motionEvent.recycle()`，与 `InputEventReceiver#finishInputEvent` 重复回收，触发 `MotionEvent ... recycled twice!`（此处被吞成 ERROR 刷屏，单手模式下的 OneHandedTouchHandler monitor 无 try/catch 会致命）。改为重写 `onInputEvent`：仅调用 `onMotionEvent`、不再自行 recycle，交由 `finishInputEvent` 回收。
    - P5 全屏返回失效：全屏/沉浸应用内 AOSP `QuickStepContract.isBackGestureDisabled` 的 `disbld` 标志为 true，令 `mAllowGesture=false`（gesture log `alw=FALSE,backAlw=TRUE,disbld=TRUE`），而原生 ZTE 由自身 `isBackGestureDisabled(long)` 判定、忽略该标志。hook `EdgeBackGestureHandlerAdapt#isBackGestureDisabled(long,boolean)` 返回 true，放行后由 AOSP 其余护栏（backAlw/quickstep/blocking/touch region/三键导航）决定。
    - P6 指示器配色：对照 AOSP 上游 `BackPanel#updateArrowPaint`（LineageOS-21 源码同）：它用 `Utils.getColorAttrDefaultColor(context, com.android.internal.R.attr.materialColor...)` 解析主题属性——夜间 `materialColorOnSecondaryContainer`/`materialColorSecondaryContainer`，日间 `materialColorOnSecondaryFixed`/`materialColorSecondaryFixedDim`，故跟随 Material You 动态取色且随深浅色变化；OEM 版本改成读 `R.color.intl_materialColor*`（经 ZTE 主题 attr，非动态、深浅色不变）。教训：本 ROM 的 SystemUI 主题并未填充这些 framework `materialColor*` 属性，`theme.resolveAttribute` 解析为空而回退中性色——即真机上看到的「指示器变灰」。取色来源见下条定案。关键——`BackPanel#updateArrowPaint` 体量极小，ART 会把它内联进 `BackPanelController#updateConfiguration`，导致普通方法 hook 不触发、指示器一直沿用 OEM 静态 `intl_materialColor*`（真实机上表现为「颜色变灰且深浅色不变」）。故对 `BackPanel` 整类、`BackPanelController#updateConfiguration/onViewAttached`、`BackPanelController$configurationListener$1#onConfigChanged` 做 Deopt，强制解释执行使
      P6 hook 生效。
- 2026-11-29 P6 定案（引擎重算，绕开 ZTE 私有 role→tone 映射）：设备自身 `system_secondary_*` 受 ZTE 映射影响、与 AOSP 有偏差。2026-11-30 重构：常开插件 [`SystemUIColorPlugin`](../../../../hook/src/main/java/u9521/mioBox/hook/components/systemui/color/SystemUIColorPlugin.kt) apply 期读浅/深 seed 建全量 role 快照（缺 seed 抛→mount 回滚），注册 `BroadcastReceiver`（`CONFIGURATION_CHANGED`/`OVERLAY_CHANGED`）随换色/深浅刷新（失败保旧快照并记日志）；全局 [`SystemUIColor`](../../../../hook/src/main/java/u9521/mioBox/hook/components/systemui/color/SystemUIColor.kt) 以 `light`/`dark`/`auto` 暴露全部 role（读取前未初始化抛）。seed=`system_primary_light`（浅）/`system_primary_dark`（深），用 Compose-free 引擎 `com.materialkolor:material-color-utilities-android`（SPEC_2025/PHONE + Variant 映射、未知落 TonalSpot）重算；日 pill=SecondaryFixedDim/arrow=OnSecondaryFixed、夜=SecondaryContainer/OnSecondaryContainer。AOSP 模拟器逐格一致；深浅取应用 `configuration.uiMode`（非视图）。真机深色仍偏浅，根因是 `BackPanel` 受 force-dark
  重染已算好的 ARGB，置 `isForceDarkAllowed=false` 后一致。
- 2026-12-01：已通过 P7 还原四色助理进度动画（InvocationLightsViewAdapt / DefaultUiController#updateUi）；桌面触发手势见 [2026-12-01-restore-assistant-gesture-and-progress](2026-12-01-restore-assistant-gesture-and-progress.md)。
- 2026-12-02：修复游戏模式调用无守卫 FSGF 方法导致的 SystemUI 崩溃，并将 P5 改为恢复单滑防误触、新增 P8 恢复 GameCC 顶部避让（真机 NX769J 验证通过），详见 [2026-12-02-fsgf-gamemode-crash-and-anti-misop](../bug-fix/2026-12-02-fsgf-gamemode-crash-and-anti-misop.md)。
