# 全屏 Overlay 与 Haze 约束

Covers: `ui/component/breeze/overlay/`, `ui/BreezeShell.kt`

## 为什么必须共用一个全屏 Overlay 窗口

弹窗全部通过 [`BreezeOverlayHost`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlay.kt) 托管于单个全屏 `OverlayWindow`，禁止调用方直接新建平台 `Dialog`：

- **全屏固定大小**：`OverlayWindow` 使用 `usePlatformDefaultWidth = false`、`decorFitsSystemWindows = false` 与 `scrimAlpha = 0f`，通过 `setWindowAnimations(0)` 禁用系统窗口动画，避免内容高度变化触发 `WindowManager` 重布局。
- **模糊仅在需采样时开启**：`BreezeOverlayHost` 仅在 `capturesBackdrop` 为真（存在可见层且 `samplesHost == true`）时才在主体外包层挂载 `hazeSource(state.hazeState, zIndex = 0f)` 与不透明 `background`；无模糊弹窗时全站零离屏录制。
- **全屏扩展层需注册 `overlayBackdrop`**：类似展开态搜索栏的全屏叠层须挂载 [`overlayBackdrop`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlay.kt)（默认 `zIndex = 1f`），且同样受 `LocalOverlayCapturesBackdrop` 门控，防止无模糊时实底色遮挡原页面。
- **系统栏图标对比度**：`OverlayWindow` 根据当前最顶层可见 `BreezeOverlayEntry.surfaceColor` 的亮度（`luminance() > 0.5f`）实时同步状态栏与导航栏图标明暗。

## 叠层顺序、背景策略与进度

每个 [`BreezeOverlay`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlay.kt) 向宿主注册一个按打开序号 `sequence` 排序的 `BreezeOverlayEntry`：

- **扁平列表键值渲染**：`OverlayStack` 使用 `layers.forEachIndexed` + `key(entry)` 扁平渲染，严禁按 index 递归嵌套（否则叠层变化会重置下层组合位置并重放模糊）。
- **按需注册叠层源**：仅位于「最后一个 `samplesHost` 层」之下的层才附加 `hazeSource(zIndex = 2f + index)`，供上层采样；返回键与外部点击仅由 `isTopmost` 最顶层处理。
- **背景策略 [`OverlayBackdrop`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/OverlayBackdrop.kt)**：内置 `Unspecified`（跟随宿主，默认 `Blur`）、`Blur`（[`OverlayBlur`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/OverlayBlur.kt)）、`Scrim`、`scrim(...)`、`blur(...)` 与 `sheetBlur(...)`。开启模糊时底层遮罩 `scrimAlphaBlurred = 0f`，其上每层额外叠加 `scrimAlphaStacked = 0.12f` 防止多层模糊越叠越亮；不采样宿主时回退 `scrimAlpha`（对话框 `0.6f`，弹层 `0.32f`）。
- **统一进度源 [`OverlayProgress`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/OverlayProgress.kt)**：支持 `Fade`（默认入场 220ms / 退场 150ms Emphasized 曲线）与 `External`（按帧读取外部 `0f..1f` 进度，使背景模糊与手势/卡片动画严格同步）。

## 对话框：`BreezeAlertDialog` 与 `BreezeDialogState`

[`BreezeAlertDialog`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeAlertDialog.kt) 参数对齐 Material 3 `AlertDialog`，但通过 [`BreezeDialogState`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeDialogState.kt)（`rememberBreezeDialogState(visible = ...)`）驱动显隐与退场动画：

- 内部以 `present` 状态保持挂载直到 `AnimatedVisibility` 退场结束，调用方直接无条件组合并传入 `rememberBreezeDialogState(shown)`，或持状态调用 `show()` / `hide()`。
- `AlertDialogContent` 对正文 `text` 施加 `weight(1f, fill = false)`，长内容自动滚出而不挤掉底部按钮。

## 底部弹层：`BreezeOverlaySheet` 与 `WindowInsets`

[`BreezeOverlaySheet`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlaySheet.kt) 参数对齐 M3 `ModalBottomSheet`，由调用方通过 `if (open) { BreezeOverlaySheet(...) }` 挂载；高度完全由内容决定（占满全屏用可滚动 `weight(1f)` 子项）：

1. **挂载与退场时序**：内部等待 `sheetState.hasExpandedState && sheetHeight > 0` 并过一帧后再调 `sheetState.show()`，防止锚点未就绪时半屏被直接提升为全屏；关闭时先 `sheetState.hide()` 再回调 `onDismissRequest`。
2. **进度与背景联动**：通过 `SheetFraction` 计算拖拽/动画进度，以 `OverlayProgress.External` 驱动背景同步渐隐；`backdrop` 为 `Unspecified` 时按宿主是否有模糊自动解析为 `OverlayBackdrop.sheetBlur()` 或 `0.32f` 实色遮罩。
3. **`WindowInsets` 规则**：
    - `contentWindowInsets` 套在包含拖拽手柄与内容的 `Column` 上，外层 `Surface` 背景仍铺至窗口边缘；
    - `BottomSheet` 内部挂 `consumeWindowInsets(SheetWindowInsets(sheetState))` 消耗已被 sheet 覆盖的状态栏高度，避免半屏或短内容顶部出现状态栏空白；
    - 调用方传入的 `modifier`（如 `statusBarsPadding()`）必须排在 `consumeWindowInsets` **之前**，否则拖拽时实时 inset 收缩会与消费值相互抵消产生 60Hz 抖动；
    - 自定义动态 `WindowInsets`（如 `SheetWindowInsets`）必须按值实现 `equals` / `hashCode`。
