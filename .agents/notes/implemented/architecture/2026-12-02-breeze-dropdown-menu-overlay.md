# Agent Note: 用 BreezeOverlay 承接下拉菜单替代平台 Popup

Status: implemented

## Problem

在下拉菜单展开期间触发系统预测性返回手势，应用会抛出 `IllegalStateException: This input is not added to any dispatcher.` 并崩溃。根因是 Material 3 `DropdownMenuPopup` 底层使用 Jetpack Compose `PopupLayout`（独立 `WindowManager` 窗口 + 自带 `DirectNavigationEventInput` / `NavigationEventDispatcher`），在窗口销毁或状态切换时与 AndroidX `navigationevent` 1.1.1 存在分发器注册/移除竞态；且项目中所有对话框与弹层均已统一到 `BreezeOverlay` 宿主体系。

## Decision

1. **新增 [`BreezeDropdownMenuPopup`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/menu/BreezeDropdownMenuPopup.kt)**：
   - **共享宿主窗口**：挂载到 [`BreezeOverlay`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlay.kt)，随 [`BreezeOverlayHost`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlay.kt) 复用同一个全屏 overlay 窗口与 `OverlayLayer` 顶层返回栈，不再新建平台 `Popup` / `PopupLayout`。
   - **像素级锚点定位**：在调用处保留始终组合的 `0.dp` 锚点探针，读取父坐标（或自身）的 `positionOnScreen()` 与尺寸；在 overlay 内换算相对屏幕原点并传入 `PopupPositionProvider.calculatePosition`（默认 `MenuDefaults.rememberDropdownMenuPopupPositionProvider(MenuAnchorPosition.Below)`，保留 `SegmentedMenuRow` 按压偏移探针、`DropdownActionPopup` 与 `SplitScreenRatioButton` `Modifier.padding(end = 16.dp)` 行为）。尚未测得锚点或非零尺寸前不放置且保持 `alpha = 0f`，消除首帧 `(0, 0)` 闪烁。
   - **动效与交互隔离**：采用展开 `fastSpatialSpec()` / 收起无超调 `fastEffectsSpec()`（`0.8f <-> 1f` 缩放）与 `fastEffectsSpec()`（`0f <-> 1f` 透明度），根据锚点与菜单矩形交集实时计算 `TransformOrigin`，并用 `present` + `MutableTransitionState` 等到退场动画结束后再卸载层；使用 `OverlayBackdrop.scrim(alpha = 0f)` 避免 Haze 离屏模糊并在左侧预测返回 `ACTION_DOWN` 滑入时不误触关闭（`Scrim` 仅响应完整 tap）；菜单容器在内容区域声明 `pointerInput(Unit) { detectTapGestures {} }` 于抬手阶段消费空白点击，既防止穿透到 `OverlayScrim`，又不在 `DOWN`/`MOVE` 干扰子项点击与 `Slider` 拖动；退场期保持 `Scrim` 吸收点击并以当前 `expanded` 状态门控 `onDismissRequest` 防二次回调。
2. **透明层不翻转系统栏图标**：修改 `OverlayWindow` 的 `topSurface` 选择逻辑，跳过 `surfaceColor == Color.Unspecified` 的透明层（菜单传入 `Color.Unspecified`），使其延续下层对话框/弹层或主题 `background` 的浅/深色系统栏图标对比度。
3. **全量迁移调用点**：将 [`DropdownActionPopup`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/menu/DropdownActionPopup.kt)、[`SegmentedMenuRow`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/list/SegmentedRows.kt) 与 [`SplitScreenRatioButton`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/button/SplitScreenRatioButton.kt) 中的 `DropdownMenuPopup` 全部替换为 `BreezeDropdownMenuPopup`。

## Alternatives considered

- **在 `PopupLayout` 外补拦截返回或升降级 `navigationevent`**：属于围绕三方库生命周期竞态打补丁，仍会为每个菜单创建独立 `WindowManager` 窗口，且与项目已有 `BreezeOverlayHost` 单窗口体系割裂。
- **使用无动画 `ModalBottomSheet` 或手写 `Popup`**：自定义原生 `Popup` 仍会引入 `PopupLayout` 的窗口输入通道；复用 `BreezeOverlay` 无需额外 `Window` 即可获得完整栈序与返回管理。

## Consequences

- `app/src` 下不再存在 `DropdownMenuPopup` 或 `Popup(` 调用，普通屏与 `BreezeAlertDialog` / `BreezeOverlaySheet` 之上打开菜单均复用同一套 `OverlayStack` 返回顺序。
- 菜单定位坐标依赖 `positionOnScreen()` 差值；假设调用方不将菜单节点置于 `DialogProperties(usePlatformDefaultWidth = true)` 等被系统额外偏移且未同步布局的私有容器内（当前所有弹层均经由 `BreezeOverlay`）。
