# Agent Note: Overlay 体系（Sheet / Dialog / Menu）统一接入预测返回

Status: implemented

## Problem

在完成 `BreezeNavHost` 连续深度预测返回与 `BreezeDropdownMenuPopup` 迁入 [`BreezeOverlay`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlay.kt) 后，overlay 层的返回仍使用传统 `BackHandler`，弹窗、底栏与下拉菜单在预测返回滑行阶段没有跟手反馈；同时 `BreezeDialogState` 与 `BreezeAlertDialog` 基于离散的 `MutableTransitionState` + `AnimatedVisibility`，既无法在中途打断入场/退场，也难以与连续的预测返回进度融合到同一变换层。

## Decision

1. **独立的 [`OverlayBackController`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/OverlayBackState.kt) 与 [`OverlayBackState`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/OverlayBackState.kt)**：
   - 保持 Layer 3 独立实现而不复用 Layer 4 `NavDepthDriver`，维护 `Idle` / `Dragging` / `Cancelling` / `Committed` 四态机、奇偶代际与无界 `Channel`，通过 `LocalNavigationEventDispatcherOwner` 在 `OverlayLayer` 顶层注册 `NavigationEventHandler`。
   - 偶数代际收到 `onBackCompleted`（无 `onBackStarted` 的 `targetSdk <= 35` / 三键 / 按键返回）且非 `Committed` 时取消残留回弹、归零进度并执行 `onBack()`；奇数代际排空尾帧后按是否真实产生拖动进度分流：非拖动完成（如三键返回）保持 `progress = 0f` 直接走常规关闭；真实拖动提交切至 `Committed` 将 `progress` 推进至 `1f`（`150ms` `OverlayExitEasing`）。`syncEnabled` 禁用时不打断 `isCommittingDrain` / `Committed` / `Cancelling`，`Dragging` 禁用改走 `releaseToIdle()` 平滑回弹，仅 `onDispose` 调 `abort()`；同时通过 `sawDisabledWhileCommitted`、显式 `releaseToIdle()` 与滞留兜底守卫处理退场重开与状态降级保活。
   - `OverlayLayer` 将 `baseProgress` 乘以 `lerp(1f, 0.72f, backState.progress)`，统一背景遮罩与模糊衰减。
2. **Menu 与 Sheet 接入**：
   - [`BreezeDropdownMenuPopup`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/menu/BreezeDropdownMenuPopup.kt) 将展开/收起缩放曲线拆分为 `fastSpatialSpec()` 与无超调 `fastEffectsSpec()`，并在同一 `graphicsLayer` 顶层配置 `outsets = LayerOutsets(24.dp)` 防止 `alpha < 1f` 离屏 `RenderNode` 裁剪 `DropdownMenuGroup` 3D 阴影，再叠乘 `0.88f` 缩放与 `0.95f` 透明度；退场重开由 `OverlayBackController.syncEnabled` 触发 `releaseToIdle()` 复位，使 `DropdownActionPopup`、`SegmentedMenuRow` 与 `SplitScreenRatioButton` 自动获得跟手回弹。
   - [`BreezeOverlaySheet`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlaySheet.kt) 在手势期禁用 `Sheet` 自身拖拽，以窗口底边为轴心做 `48.dp` 上限等比压缩；`Expanded` 且存在半屏锚点时 `onBack` 调用 `releaseToIdle()` 回弹并 `partialExpand()`，否则保持压缩态执行 `dismiss()`，使 [`ConfigInputSheet`](../../../../app/src/main/java/u9521/mioBox/ui/config/ConfigInputSheet.kt) 与 [`HelpSheet`](../../../../app/src/main/java/u9521/mioBox/ui/screen/help/HelpSheet.kt) 同步支持预测返回。
3. **重构 [`BreezeDialogState`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeDialogState.kt) 与 [`BreezeAlertDialog`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeAlertDialog.kt)**：
   - 保持全部公开 API 不变，内部用 `Animatable<Float>` 单轴 `visibilityProgress` 替代 `MutableTransitionState`，支持入退场中途打断；`BreezeAlertDialog` 移除 `AnimatedVisibility` 改用单层 `graphicsLayer` 融合可见度与手势缩放/边缘横移，使 [`ScopeRestartDialog`](../../../../app/src/main/java/u9521/mioBox/ui/screen/restart/ScopeRestartDialog.kt) 与 [`ConfirmDialogBreeze`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/dialog/DialogBreeze.kt) 等调用点零改动直接继承完整预测返回能力（[`LoadingDialogBreeze`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/dialog/DialogBreeze.kt) 保持 `dismissOnBackPress = false`）。

## Alternatives considered

- **将 `NavDepthDriver` 抽象后共享给 `overlay/`**：会把导航宿主特有的场景栈、`AnimatedContent` 速度钳位等概念带入基础组件包，且需要额外下沉到 `ui/util` 或打破分层；`overlay/` 只需 0..1 单轴进度与状态回调，独立 `OverlayBackController` 更轻量且零跨层耦合。
- **使用 M3 内置 `ModalBottomSheet` 预测返回缩放**：`ModalBottomSheet` 会自建平台 `Dialog` 窗口，违背共享全屏 `BreezeOverlayHost` 与统一模糊背景约束。

## Consequences

- `BreezeOverlay` 栈内全部弹窗、底栏与菜单共享一致的预测返回调度与背景衰减；任何新增 `BreezeOverlay` 组件均可通过 `LocalOverlayBackState` 与 `LocalOverlayBackController` 接入。
- 若自定义 `BreezeOverlay` 调用方在 `onDismissRequest` 中拒绝关闭且层仍保持 `dismissOnBackPress = true`，会在提交动画结束后约 120ms 由兜底守卫自动弹簧复位至 `0f`。
