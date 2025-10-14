# 弹窗、overlay 与栏

Covers: app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/, app/src/main/java/u9521/mioBox/ui/component/breeze/dialog/, app/src/main/java/u9521/mioBox/ui/component/breeze/sheet/, app/src/main/java/u9521/mioBox/ui/component/breeze/bar/

机制详述见 [`docs/dev/overlay.md`](../../docs/dev/overlay.md)，本页仅列改动约束。

## 共享全屏 overlay 窗口

所有弹窗必须基于 [`BreezeOverlay`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlay.kt)（如 `BreezeAlertDialog`、`BreezeOverlaySheet`），禁止新建平台 `Dialog`。六条不可破坏的约束：

1. 内容根 `fillMaxSize()`，防止高度变化触发 `WindowManager` relayout。
2. `scrimAlpha = 0f` + `dismissOnClickOutside = false`，遮罩统一由 Compose `Scrim` 绘制。
3. 不在窗口级别动画高度。
4. `setWindowAnimations(0)` 禁用系统窗口缩放动画。
5. 进退场期间保持 `Scrim` 组合，防止触摸穿透。
6. 不画模糊的层回退 `scrimAlpha`（对话框 `0.6f`，弹层 `0.32f`）。

## 自包含模糊与叠层生命周期

- [`BreezeOverlayHostState`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlay.kt) 持有 `hazeState`；仅当有可见层采样宿主时才将 `content()` 以 `zIndex = 0f` 注册为源，调用方不得手工接线。
- **模糊开关归宿主，overlay 内部不读 `LocalEnableBlur`**：`BreezeOverlayHost(backdrop = …)` 为全叠层默认值（`BreezeShell` 映射为 `OverlayBackdrop.Blur` 或 `.Scrim`），单层传入的 `OverlayBackdrop` 覆盖宿主；`LocalEnableBlur` 只服务顶栏/底栏与按钮。
- [`OverlayBackdrop`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/OverlayBackdrop.kt) 作为背景实现槽提供 `.Blur` / `.Scrim`；返回键、外点、进退场 scrim 与叠层加成归宿主，经 `OverlayBackdropScope` 传入。
- **0..1 进度是唯一时间轴**：`OverlayProgress.Fade` 自管理动画，`External` 只读每帧值（如弹层拖拽 `SheetFraction`），据此派生模糊半径、scrim 与叠层加成。
- 全屏中间层（如展开的 `SearchAppBarBreeze`）挂 `Modifier.overlayBackdrop(1f)`；宿主未捕获时原样返回，不得改为常驻不透明底。
- 叠层按 `entry.sequence` 排序，仅顶层响应返回键；只在该层以下注册 `hazeSource(2f + index)`，叠层保持扁平 + `key(entry)`。
- 退场：`BreezeAlertDialog` 走 `BreezeDialogState`；`BreezeOverlaySheet` 由调用方 `if (open)` 组合，scrim/back 先 `hide()` 再回调。`HazeBlurStyle { }` 非 `@Composable`，主题色须提前在外部读取；overlay 系统栏图标明暗按顶层 `surfaceColor` 自设。

## 底部弹层与顶栏

- 弹层高度由内容决定，全屏滚动画给内容挂 `weight(1f)`；`SheetState` 由调用方 `rememberBottomSheetState` 传入，组件内不得再建。
- 参数对齐 M3：`BreezeOverlaySheet` 对齐 `ModalBottomSheet`（末加 `backdrop`）；`BreezeAlertDialog` 前 13 参对齐 `AlertDialog`，用 `BreezeDialogState` 取代 `visible`/`progress`。
- `contentWindowInsets` 默认 `modalWindowInsets`（套在手柄与内容外 `Column` 上，背景延至状态栏下）；必须挂 `consumeWindowInsets(SheetWindowInsets(sheetState))`，且调用方 `modifier` 排在其前防止 `statusBarsPadding()` 抖动。
- 自定义动态 `WindowInsets` 须按值实现 `equals` / `hashCode`。`BreezeTopAppBar` 与 `SearchAppBarBreeze` 依赖 `BreezeScaffold` 自动挂载的 `hazeSource`。
