# Agent Note: SystemUI 下拉时钟宽度棘轮、通知样式 Deopt 与蓝牙冷启动守卫

Status: implemented

## Problem

1. **下拉时钟宽度被锁死在 35% 上限**：控制中心头部 `CCHeaderView` 的 `status_icons_group_container` 内含 `android:id="@+id/footer_actions_spacer"`（`visibility="invisible"` 且 `layout_width="match_parent"`）。[`CustomClock`](../../../../hook/src/main/java/u9521/mioBox/hook/components/systemui/CustomClock.kt) 的 `estimateContentWidth` 仅跳过 `View.GONE`，将该占位 `View` 的宽度当作右侧真实内容宽度并叠加 `RIGHT_GAP_DP`，经由 `OnLayoutChangeListener` 形成每次布局递减 `gapPx` 的正反馈棘轮，最终把 `clock.maxWidth` 锁死在 `35%`。同时 `StatusIconContainer`（`id/statusIcons`）的隐藏图标仅置 `visibleState = 2` 而保持 `View.VISIBLE`，普通 `LinearLayout` 求和将其误算且漏算实际排版跨度，`qs_footer_actions_container` 也未纳入布局监听。
2. **Android 16 通知容器内联类变更导致 `deopt_failed`**：原 `NotificationIconContainerViewBinder\$bindIcons\$5\$2\$1` 在 Android 16 SystemUI 中已随 `collectTracingEach` 内联重构为 `NotificationIconContainerViewBinder\$bindIcons\$5\$invokeSuspend\$\$inlined\$collectTracingEach\$1`，触发 [`AospNotificationStyle`](../../../../hook/src/main/java/u9521/mioBox/hook/components/systemui/AospNotificationStyle.kt) 的 `ClassNotFoundException` 警告并漏掉内联调用点及 `PermanentIslandManager` 中的 `mfvUpdateBackground`。
3. **冷启动调用 `Dependency.get` 空指针告警**：[`AutoHideBluetoothIcon`](../../../../hook/src/main/java/u9521/mioBox/hook/components/systemui/AutoHideBluetoothIcon.kt) 挂载后立即调度 `refreshBluetoothIcon`；冷启动早期 `Dependency.sDependency` 尚未初始化，回退路径直接调用 `Dependency.get(...)` 抛出 `NullPointerException`（`refresh_via_dependency_failed`）。

## Decision

1. **[`CustomClock`](../../../../hook/src/main/java/u9521/mioBox/hook/components/systemui/CustomClock.kt) 右侧宽度估算与监听收敛**：
    - `estimateContentWidth` 对非 `VISIBLE` 叶子/空容器返回 `0`，对 `MATCH_PARENT` 叶子/空容器仅采纳 `minimumWidth`，切断 `footer_actions_spacer` 反馈循环；对固定像素宽度的非空容器（如 `MultiUserSwitch`）保留其显式宽度以免内部 `MATCH_PARENT` 子视图丢宽。
    - 新增 `estimateStatusIconContainerWidth`，基于 `StatusIconDisplayable`（`isIconVisible()`、`!isIconBlocked()`、`getVisibleState() != 2`）过滤活跃图标；已布局时按 `child.left + child.translationX` 计算实际占用边界（兼容 LTR/RTL），未布局时回退累加活跃子项 `measuredWidth`。
    - `ensureHeaderLayoutWatchers` 增加监听 `qs_footer_actions_container`。
2. **[`AospNotificationStyle`](../../../../hook/src/main/java/u9521/mioBox/hook/components/systemui/AospNotificationStyle.kt) 更新 Android 16 目标**：
    - 将 `MFV_EXT_CALLERS` 中的 `bindIcons\$5\$2\$1` 直接替换为 `NotificationIconContainerViewBinder\$bindIcons\$5\$invokeSuspend\$\$inlined\$collectTracingEach\$1`。
    - 通过 `Deopt.methods` 精准反优化 `PermanentIslandManager` 的 `resetNotificationContainerWidth` 与 `updateNotificationContainerWidthFullScreen`。
3. **[`AutoHideBluetoothIcon`](../../../../hook/src/main/java/u9521/mioBox/hook/components/systemui/AutoHideBluetoothIcon.kt) 增加 `sDependency` 守卫**：
    - 提取 `resolveDependency(cl, targetCls)`，在调用 `Dependency.get` 前先检查 `Dependency.sDependency != null`，统一用于 Hook 拦截与 `refreshBluetoothIcon`，冷启动期静默跳过而热重载期正常刷新。

## Alternatives considered

- **在 `AospNotificationStyle` 中同时保留旧版 `bindIcons\$5\$2\$1` 与新版类名并加存在性过滤**：仓库明确仅面向当前 Android 16 基线且不维护旧版前向兼容，直接替换更简洁且无冗余反射探针，故否决。
- **对 `PermanentIslandManager` 执行 `Deopt.all`**：该类体积较大且仅两个宽度重置方法调用 `mfvUpdateBackground`，改用 `Deopt.methods` 最小化反优化面，故否决。

## Consequences

- 后续适配新版本 SystemUI 或重构通知视图绑定协程时，需同步核对 `NotificationIconContainerViewBinder` 内联类名。
- 任何在挂载即刻触发 `Dependency.get` 的 `SystemUI` 插件均须复用 `sDependency != null` 守卫（与 `BatteryIconAdjust`、`AospChargingRipple` 保持一致）。
