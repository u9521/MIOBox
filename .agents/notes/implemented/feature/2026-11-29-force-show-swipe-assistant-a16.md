# Agent Note: 强制显示 OEM「滑动即可调用助理」开关（A16）

Status: implemented

## Problem

`ro.vendor.feature.zte_feature_aiassistant_replace_halo=true`（本机 props.txt:1789）使 `com.zte.settings.utility.navigation.NewNavigationGestureSettings#updatePreferenceState` 走 HALO 替换分支：隐藏 `mGestureVoiceAssistantSwitch`（`key_gesture_trigger_voice_assistant`，标题「滑动即可调用助理」），改显示「长按底部导览条唤醒语音助理」。该开关经 `ZteUtilityUtils.setTriggerVoiceAssistant` 写 `Settings.Secure.assist_touch_gesture_enabled`；Launcher `RecentsAnimationDeviceState` 以该值判断是否启用 `AssistantInputConsumer`（底部角落上滑 → `SystemUiProxy.startAssistant`）。开关被隐藏后，无法从设置开启 AOSP 助理手势。

## Decision

新增 [`ForceShowSwipeToAssistant`](../../../../hook/src/main/java/u9521/mioBox/hook/components/settings/ForceShowSwipeToAssistant.kt)（com.android.settings、热重载、键 `Keys.Settings.forceShowSwipeToAssistantSwitch`）：hook `NewNavigationGestureSettings#updatePreferenceState`（及 `ZteGestureNavigationSettings` 兜底），在 OEM 可见性处理后把 `mGestureVoiceAssistantSwitch` 重新 `setVisible(true)`，并按 `Settings.System.gesture_trigger_voice_assistant` 回填勾选态。开关自身点击逻辑沿用 OEM，写入 `assist_touch_gesture_enabled`。MIOBox 提供总开关控制是否强制显示。

## Alternatives considered

- 直接恢复 AOSP「手势/系统导航」设置页：本 ROM framework 缺 `android.service.quickaccesswallet.Flags`，`DoubleTapPowerPreferenceController` 触发 `NoClassDefFoundError` 闪退，否决。
- 改 `ro.vendor.feature.zte_feature_aiassistant_replace_halo`：`ro.*` 只读且需 vendor 层，运行时不可改，否决。
- 在 MIOBox 内直接写 `assist_touch_gesture_enabled` 而不显示 OEM 开关：可用但不符合「在实用辅助页面提供选项」的目标，故采用强制显示。

## Consequences

- 与「还原 AOSP 手势导航」（predictive back，需重启 SystemUI）、「手势打开默认数字助理」组合 = AOSP 返回指示器 + 数字助理。
- 强制显示后该页会同时出现「滑动即可调用助理」与 OEM 原「长按底部导览条唤醒语音助理」两行，互不冲突（写不同设置键）。
- 2026-11-29 真机未复测（设备断开），待重连验证：开启 MIOBox 该开关 → 系统设置 实用辅助 → 导航方式 → 手势导航出现并可切换「滑动即可调用助理」→ 桌面底部角落上滑调用数字助理。
