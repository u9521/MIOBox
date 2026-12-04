# 弹窗、overlay 与栏

Covers: app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/, app/src/main/java/u9521/mioBox/ui/component/breeze/dialog/, app/src/main/java/u9521/mioBox/ui/component/breeze/sheet/, app/src/main/java/u9521/mioBox/ui/component/breeze/menu/, app/src/main/java/u9521/mioBox/ui/component/breeze/bar/

机制详述见 [`docs/dev/overlay.md`](../../docs/dev/overlay.md)，本页仅列改动约束。

## 共享全屏 overlay 窗口

所有弹窗与下拉菜单必须基于 [`BreezeOverlay`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlay.kt)（对话框用 `BreezeAlertDialog`，弹层用 `BreezeOverlaySheet`，菜单用 [`BreezeDropdownMenuPopup`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/menu/BreezeDropdownMenuPopup.kt)），禁止新建平台 `Dialog` 或 `Popup`。不可破坏的约束：

1. 内容根 `fillMaxSize()`，不在窗口级别动画高度（防 `WindowManager` relayout）。
2. `DialogProperties` 设 `scrimAlpha = 0f` + `dismissOnClickOutside = false`，遮罩统一由 Compose `Scrim` 绘制并在进退场期间保持组合防触摸穿透。
3. `setWindowAnimations(0)` 禁用系统窗口缩放动画。
4. 不画模糊的层回退 `scrimAlpha`（对话框 `0.6f`，弹层 `0.32f`，下拉菜单 `0f`）。

## 自包含模糊、叠层与预测返回

- [`BreezeOverlayHostState`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlay.kt) 持有 `hazeState`；仅当有可见层采样宿主时才将 `content()` 以 `zIndex = 0f` 注册为源，调用方不得手工接线。
- **模糊开关归宿主，overlay 内部不读 `LocalEnableBlur`**：`BreezeOverlayHost(backdrop = …)` 为全叠层默认值（`BreezeShell` 映射为 `OverlayBackdrop.Blur` 或 `.Scrim`），单层传入的 `OverlayBackdrop` 覆盖宿主（`BreezeDropdownMenuPopup` 固定 `scrim(alpha = 0f)`，`BreezeOverlaySheet` 跟随宿主切 `sheetBlur()` 或 `scrim(0.32f)`）；`LocalEnableBlur` 只服务顶栏/底栏与按钮。
- [`OverlayBackdrop`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/OverlayBackdrop.kt) 与 [`OverlayProgress`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/OverlayProgress.kt) 驱动 0..1 进度；`OverlayEnterEasing` / `OverlayExitEasing` 为唯一曲线，手势不叠第二层。
- 全屏中间层（如展开的 `SearchAppBarBreeze`）挂 `Modifier.overlayBackdrop(1f)`；宿主未捕获时原样返回，不得改为常驻不透明底。
- 叠层按 `entry.sequence` 扁平 `key(entry)` 叠放，仅最靠上采样层之下挂 `hazeSource(2f + index)`。
- **预测返回（[`OverlayBackController`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/OverlayBackState.kt)）**：在 `overlay/` 独立实现，禁止引用 `ui/nav/`。`OverlayLayer` 顶层挂 `NavigationEventHandler` 经 `LocalOverlayBackState` 下发 `0..1` 进度，背景乘 `lerp(1f, 0.72f, progress)`。偶数代际（无 `onBackStarted` 的三键/按键返回）直接归零并 `onBack`；奇数代际非拖动返回保持 `progress = 0` 走常规退场，真实拖动提交切 `Committed` 推进至 `1f`。`syncEnabled` 禁用时不打断排空/`Committed`/`Cancelling`（`Dragging` 调 `releaseToIdle()`，仅 `onDispose` 调 `abort()`）；重开、降级或提交滞留由守卫复位。
- **退场与状态**：[`BreezeDialogState`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeDialogState.kt) 以单轴 `visibilityProgress` 驱动可打断进退场至归零再卸载 `present`；[`BreezeAlertDialog`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeAlertDialog.kt) 单层 `graphicsLayer` 融合手势缩放/横移（`LoadingDialogBreeze` 保持 `dismissOnBackPress = false`）；`BreezeDropdownMenuPopup` 须设 `outsets = LayerOutsets(24.dp)` 防离屏裁剪阴影并叠乘手势缩放/透明（`0.95f`）。
- `HazeBlurStyle { }` 非 `@Composable`，主题色须先在外部读取；`OverlayWindow` 系统栏图标跳过 `surfaceColor == Color.Unspecified` 的透明层（如下拉菜单），按其下可见层或主题 `background` 自设。

## 底部弹层与顶栏

- `BreezeOverlaySheet` 高度只由内容决定，全屏滚动画给内容挂 `weight(1f)`；`SheetState` 由调用方 `rememberBottomSheetState` 传入，组件内不得再建。
- 参数对齐 `ModalBottomSheet`（末加 `backdrop`）；`backHandlerEnabled = false`，`Expanded` 含半屏锚点时 `onBack` 调 `releaseToIdle()` + `partialExpand()`，否则保持压缩态 `dismiss()`；手势期禁 `gesturesEnabled`，底边锚点等比压缩（上限 `48.dp`）需先检查 `hasExpandedState` 与非零宽高再读 `requireOffset()`。
- `contentWindowInsets` 默认 `modalWindowInsets` 套在手柄与内容外 `Column`；必须挂 `consumeWindowInsets(SheetWindowInsets(sheetState))`，且调用方 `modifier` 排在其前防止 `statusBarsPadding()` 抖动。
- 自定义动态 `WindowInsets` 须按值实现 `equals` / `hashCode`。`BreezeTopAppBar` 与 `SearchAppBarBreeze` 复用 `BreezeScaffold` 自动挂载的 `hazeSource`。
