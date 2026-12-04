# 全屏 Overlay 与 Haze 约束

Covers: `ui/component/breeze/overlay/`, `ui/component/breeze/menu/`, `ui/BreezeShell.kt`

## 为什么必须共用一个全屏 Overlay 窗口

弹窗与下拉菜单全部通过 [`BreezeOverlayHost`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlay.kt) 托管于单个全屏 `OverlayWindow`，禁止调用方直接新建平台 `Dialog` 或 `Popup`（下拉菜单不再新建平台 `PopupLayout`，避免其 `NavigationEventDispatcher` 在预测返回时的卸载竞态）：

- **全屏固定大小**：`OverlayWindow` 使用 `usePlatformDefaultWidth = false`、`decorFitsSystemWindows = false` 与 `scrimAlpha = 0f`，通过 `setWindowAnimations(0)` 禁用系统窗口动画，避免内容高度变化触发 `WindowManager` 重布局。
- **模糊仅在需采样时开启**：`BreezeOverlayHost` 仅在 `capturesBackdrop` 为真（存在可见层且 `samplesHost == true`）时才在主体外包层挂载 `hazeSource(state.hazeState, zIndex = 0f)` 与不透明 `background`；无模糊弹窗时全站零离屏录制。
- **全屏扩展层需注册 `overlayBackdrop`**：类似展开态搜索栏的全屏叠层须挂载 [`overlayBackdrop`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlay.kt)（默认 `zIndex = 1f`），且同样受 `LocalOverlayCapturesBackdrop` 门控，防止无模糊时实底色遮挡原页面。
- **系统栏图标对比度**：`OverlayWindow` 跳过 `surfaceColor == Color.Unspecified` 的透明层（如下拉菜单），按当前最靠上非透明可见层的 `surfaceColor` 亮度（`luminance() > 0.5f`）实时同步状态栏与导航栏图标明暗；若叠层内均未指定颜色，则回退 `MaterialTheme.colorScheme.background`，避免透明菜单翻转系统栏对比度。

## 叠层顺序、背景策略与进度

每个 [`BreezeOverlay`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlay.kt) 向宿主注册一个按打开序号 `sequence` 排序的 `BreezeOverlayEntry`：

- **扁平列表键值渲染**：`OverlayStack` 使用 `layers.forEachIndexed` + `key(entry)` 扁平渲染，严禁按 index 递归嵌套（否则叠层变化会重置下层组合位置并重放模糊）。
- **按需注册叠层源**：仅位于「最后一个 `samplesHost` 层」之下的层才附加 `hazeSource(zIndex = 2f + index)`，供上层采样；返回键与外部点击仅由 `isTopmost` 最顶层处理。
- **背景策略 [`OverlayBackdrop`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/OverlayBackdrop.kt)**：内置 `Unspecified`（跟随宿主，默认 `Blur`）、`Blur`（[`OverlayBlur`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/OverlayBlur.kt)）、`Scrim`、`scrim(...)`、`blur(...)` 与 `sheetBlur(...)`。开启模糊时底层遮罩 `scrimAlphaBlurred = 0f`，其上每层额外叠加 `scrimAlphaStacked = 0.12f` 防止多层模糊越叠越亮；不采样宿主时回退 `scrimAlpha`（对话框 `0.6f`，弹层 `0.32f`，下拉菜单 `0f`）。
- **统一进度源 [`OverlayProgress`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/OverlayProgress.kt)**：支持 `Fade`（默认入场 220ms / 退场 150ms，采用 `OverlayEnterEasing` / `OverlayExitEasing`）与 `External`（按帧读取外部 `0f..1f` 进度，使背景模糊与手势/卡片动画严格同步）。`OverlayLayer` 会将基础进度乘以 `lerp(1f, 0.72f, backState.progress)` 实现预测返回平滑衰减；进度已含缓动，不得再叠第二层曲线。

## 预测返回基础设施：`OverlayBackState` 与 `OverlayBackController`

[`OverlayLayer`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlay.kt) 使用基于 `LocalNavigationEventDispatcherOwner` 的 `NavigationEventHandler` 替代 `BackHandler`，由 [`OverlayBackController`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/OverlayBackState.kt) 独立驱动（不引用 `ui/nav/`，遵守五层单向依赖），并经 `LocalOverlayBackState` 与 `LocalOverlayBackController` 下发只读 [`OverlayBackState`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/OverlayBackState.kt)（`progress`、`swipeEdge`、`isGesturing`、`isCommitted`）：

- **四态机与序列号守卫**：状态在 `Idle` / `Dragging` / `Cancelling` / `Committed` 间流转，配合奇偶 `generation` 租约与无界 `Channel` 顺序集帧，进度经 `CubicBezierEasing(0.1f, 0.1f, 0f, 1f)` 映射到 `0f..1f`。
- **区分真实拖动与按键返回**：取消手势使用无过冲临界阻尼弹簧（`stiffness = 800f`）回弹至 `0f`；完成回调在偶数代际（无 `onBackStarted` 的三键/按键返回）先取消残留回弹、归零 `progress` 并直接触发 `onBack`；奇数代际先排空 `Channel` 尾帧，若未发生真实拖动（`progress <= 1e-4f`，如三键返回）保持 `progress = 0f` 直接触发 `onBack` 走常规退场；真实拖动提交进入 `Committed`，保留当前释放进度并按 `OverlayExitEasing`（150ms）推进至 `1f`，同时立即调用 `onBack`。
- **防卡死与重入守卫**：`syncEnabled(enabled)` 在 `!enabled` 时不打断 `isCommittingDrain`、`Committed` 退场动画或已启动的 `Cancelling` 弹簧；仅当 `phase == Dragging`（如被上方新弹层压住）时调用 `releaseToIdle()` 平滑回弹至 `0f`，仅在层彻底离开组合（`onDispose`）时调用 `abort()`。若 `Committed` 退场期经历禁用后重新启用（`false -> true`，如退场中途重开）或层主动降级保活（如 Sheet 回退半屏），自动调用 `releaseToIdle()` 复位至 `0f`；提交后若层仍保持启用，约 120ms 滞留兜底守卫亦会自动复位 `0f`。

## 对话框：`BreezeAlertDialog` 与 `BreezeDialogState`

[`BreezeAlertDialog`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeAlertDialog.kt) 参数对齐 Material 3 `AlertDialog`，由 [`BreezeDialogState`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeDialogState.kt)（`rememberBreezeDialogState(visible = ...)`）驱动显隐与退场动画：

- 内部以 `Animatable<Float>` 单轴 `visibilityProgress`（`0f..1f`）驱动可打断进退场并按剩余比例衔接剩余时长；`isVisible` 立即响应 `show()` / `hide()`，`present` 状态保持挂载直到进度归零，调用方直接无条件组合或持状态调用 `show()` / `hide()`。
- `BreezeAlertDialog` 用单层 `graphicsLayer` 融合常规进退场与预测返回（`0.88f` 缩放、随左右滑入边缘 `14.dp` 横移、`0.85f` 淡出、非拖动时保留 `20.dp` 竖移）；`LoadingDialogBreeze` 传 `dismissOnBackPress = false` 保持不可返回关闭。
- `AlertDialogContent` 对正文 `text` 施加 `weight(1f, fill = false)`，长内容自动滚出而不挤掉底部按钮。

## 底部弹层：`BreezeOverlaySheet` 与 `WindowInsets`

[`BreezeOverlaySheet`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlaySheet.kt) 参数对齐 M3 `ModalBottomSheet`，由调用方通过 `if (open) { BreezeOverlaySheet(...) }` 挂载；高度完全由内容决定（占满全屏用可滚动 `weight(1f)` 子项）：

1. **挂载与退场时序**：内部等待 `sheetState.hasExpandedState && sheetHeight > 0` 并过一帧后再调 `sheetState.show()`，防止锚点未就绪时半屏被直接提升为全屏；关闭时先 `sheetState.hide()` 再回调 `onDismissRequest`。
2. **进度与背景联动**：通过 `SheetFraction`（先检查 `hasExpandedState` 与非零宽高再读取 `sheetState.requireOffset()`，按到展开锚点行程归一化并经 `OverlayEnterEasing` 输出）计算进度，以 `OverlayProgress.External` 驱动背景同步渐隐；`backdrop` 为 `Unspecified` 时按宿主是否有模糊自动解析为 `OverlayBackdrop.sheetBlur()` 或 `0.32f` 实色遮罩。
3. **预测返回与半屏回退**：内层传 `backHandlerEnabled = false`，由 `OverlayLayer` 统一接管返回并在手势期禁用 Sheet 自身拖拽；以窗口底边为轴心（`TransformOrigin(0.5f, windowHeight / size.height)`）做等比压缩缩放（横向最大压缩 `48.dp`）。当 `sheetState.currentValue == SheetValue.Expanded && sheetState.hasPartiallyExpandedState` 时，`onBack` 调用控制器 `releaseToIdle()` 回弹并 `partialExpand()`；否则保持压缩态触发 `dismiss()` 下滑退场。
4. **`WindowInsets` 规则**：
    - `contentWindowInsets` 套在包含拖拽手柄与内容的 `Column` 上，外层 `Surface` 背景仍铺至窗口边缘；
    - `BottomSheet` 内部挂 `consumeWindowInsets(SheetWindowInsets(sheetState))` 消耗已被 sheet 覆盖的状态栏高度，避免半屏或短内容顶部出现状态栏空白；
    - 调用方传入的 `modifier`（如 `statusBarsPadding()`）必须排在 `consumeWindowInsets` **之前**，否则拖拽时实时 inset 收缩会与消费值相互抵消产生 60Hz 抖动；
    - 自定义动态 `WindowInsets`（如 `SheetWindowInsets`）必须按值实现 `equals` / `hashCode`。

## 下拉菜单：`BreezeDropdownMenuPopup`

[`BreezeDropdownMenuPopup`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/menu/BreezeDropdownMenuPopup.kt)（`ui/component/breeze/menu/`）替代 Material 3 `DropdownMenuPopup`，统一渲染于 `BreezeOverlay`：

- **透明非采样遮罩**：固定传入 `OverlayBackdrop.scrim(alpha = 0f)` 与 `surfaceColor = Color.Unspecified`，免去 Haze 离屏录制与系统栏对比度翻转，同时借 `Scrim` 完整点击识别避免左侧预测返回 `ACTION_DOWN` 滑入误触关闭。
- **锚点探针与首帧保护**：调用处常驻 `0.dp` 探针读取父坐标（或自身）的 `positionOnScreen()` 与尺寸，在 overlay 内扣除窗口原点后交由 `PopupPositionProvider.calculatePosition`（默认 `MenuDefaults.rememberDropdownMenuPopupPositionProvider(MenuAnchorPosition.Below)`）并透传调用方 `modifier`（如 [`SplitScreenRatioButton`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/button/SplitScreenRatioButton.kt) 的 `padding(end = 16.dp)`、[`SegmentedMenuRow`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/list/SegmentedRows.kt) 的按压偏移探针与 [`DropdownActionPopup`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/menu/DropdownActionPopup.kt)）；锚点或非零尺寸未就绪前不放置且保持 `alpha = 0f`。
- **M3 动效、预测返回与交互隔离**：通过 `rememberTransition` 驱动缩放（展开 `fastSpatialSpec()`，收起无超调 `fastEffectsSpec()`，`0.8f <-> 1f`）与透明度（`fastEffectsSpec()`，`0f <-> 1f`），并在同一 `graphicsLayer`（预先设置 `outsets = LayerOutsets(24.dp)` 防止 `alpha < 1f` 时离屏合成裁剪 `DropdownMenuGroup` 3D 阴影）与 `TransformOrigin` 上叠乘 `LocalOverlayBackState` 的手势缩放（`0.88f`）与透明度（`0.95f`）；退场中途 `expanded` 重置为 `true` 时由 `OverlayBackController.syncEnabled` 触发 `releaseToIdle()` 复位。菜单 `Column` 挂载 `pointerInput(Unit) { detectTapGestures {} }` 于抬手消费空白处点击而不干扰子项点击与 `Slider` 拖动；退场期关闭 `dismissOnBackPress`（不影响已进入 `Committed` 的退场动画）并以当前 `expanded` 状态门控 `onDismissRequest` 防二次回调。
