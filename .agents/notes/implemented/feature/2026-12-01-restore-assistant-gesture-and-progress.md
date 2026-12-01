# Agent Note: 还原底角助理手势与四色进度动画

Status: implemented

## Problem

RedMagicOS 11（A16/API36）手势导航下，屏幕底角斜上划无任何反应。桌面 `com.android.quickstep.RecentsAnimationDeviceState#canTriggerAssistantAction` 末项 `&& FeatureFlagsInternalAbroad.a()`（真实类 `f1.b` 的 static `a()`）恒为 `false`，`AssistantInputConsumer` 永不创建。真机确认强制该 flag 为 true 后助理可呼出，但 AOSP 四色线条进度动画缺失：ZTE `InvocationLightsViewAdapt#handleOnDraw` 把绘制转交 `NavigationBarZte#handleDrawWave`（ZTE 波浪）并返回 true，短路 `InvocationLightsView#onDraw`；`VoiceGestureModule#onAssistantGestureStart` 又经 `AssistManager#updateUi` 调 `DefaultUiController#updateUi` 把 Assist 悬浮窗缩成波浪宽。

## Decision

- 桌面 `RestoreAssistantGesture`（HOT，键 `Keys.Launcher.restoreAssistantGesture`，DexKit 查询 `launcher_assist_gate`）：从稳定入口 `canTriggerAssistantAction(MotionEvent)` 的 `invokes` 中按「static、无参、返回 boolean、声明类 methodCount<=2/fieldCount==0」定位 `f1.b.a()`，再用 sourceFile `FeatureFlagsInternalAbroad` 交叉校验；Deopt `canTriggerAssistantAction` 与该类后 hook，使其恒返回 true（保留其余 AOSP 护栏）。
- SystemUI 并入 `RestoreAospGestureNavigation` P7：Deopt `InvocationLightsView`/`InvocationLightsViewAdapt`/`DefaultUiController#updateUi`；`handleOnDraw`→false、`getViewHeight`→入参、`updateUi`→置空，并在 `InvocationLightsView#onFinishInflate` 后 `setColors(Google 四色)` 且 `isForceDarkAllowed=false`，恢复四段 EdgeLight 随进度靠拢。
- 组合需另开 SystemUI「手势打开默认数字助理」与系统「滑动即可调用助理」（写 `Settings.Secure.assist_touch_gesture_enabled=1`）。

## Alternatives considered

- A14 适配：其门控尾项为 `(!j2.h0.w0() || j2.h0.v0())` 且无 `FeatureFlagsInternalAbroad` 类，按用户要求放弃，仅 A16。
- 新增独立 SystemUI 开关：用户要求并入 `RestoreAospGestureNavigation`，不单列。
- 直接 hook `canTriggerAssistantAction` 重算护栏（方案 A2）：需反射私有字段，脆弱；A1 仅翻转单一 flag，语义最小且经 Deopt 稳定。

## Consequences

- DexKit 查询新增使 launcher 表 `schemaVersion 2→3`，旧表自动重建；查询失败仅本功能静默跳过，不影响同表其余查询。
- 四色动画依赖 `InvocationLightsView` 颜色属性；已固定为 Google 四色并禁 force-dark，若 ZTE 主题仍重染需再兜底。
- 边缘返回、全屏、旋转等 AOSP 护栏不变；本改动仅沿用既有权衡（游戏空间返回屏蔽等见前一篇 Note）。
