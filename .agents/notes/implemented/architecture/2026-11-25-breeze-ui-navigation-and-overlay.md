# Agent Note: Breeze 五层 UI、导航分栏与全屏 Overlay

Status: implemented

## Problem

1. **层级越界与状态丢失**：页面、导航与组件如果互相引用或由皮肤外壳持有导航状态，切换主题/缩放时会重建 `NavBackStack`、`PagerState` 与 `ViewModelStore`。
2. **Navigation 3 场景切换撕裂**：多 tab 切换若导致 Scene 类变化或在同一帧双跑 `movableContentOf` 宿主，会导致分栏 strip 测量异常或闪烁；嵌套 `SubPage` 最初无法作为左栏宿主，深层子页被迫退回单栏。
3. **弹窗与输入法时序碎片化**：平台 `Dialog` 与独立 `ModalBottomSheet` 窗口各自管理模糊、返回键与 scrim，且输入弹层曾用固定 `delay(120)` 唤起键盘导致半展开遮挡；手写图标与引入 `material-icons-extended` 也会导致包体积膨胀。

## Decision

1. **五层单向依赖与三层业务漏斗**：
    - `data/` → `ui/theme|icons|util/` → `ui/component/{common,breeze}/` → `ui/nav|animation/` → `ui/screen/`，由 `verify-arch-layers.mjs` 静态守护禁止反向 import；`ui/component/common/` 禁止依赖 `breeze/`，组件不得包含业务代码。
    - 业务页面收口为 `*ViewModel/*UiState`（禁 Material3/组件）、`*Entry`（只做状态装配、平台能力与无效参数 `pop()`）、`*Breeze`（纯 UI）。
2. **组合根与皮肤外壳解耦**：[`BreezeApp`](../../../../app/src/main/java/u9521/mioBox/ui/BreezeApp.kt) 作为唯一组合根持有 `navigator`、`PagerState` 与 `movableContentOf` 包裹的导航宿主（初版为 `NavDisplay`，现已由 [`BreezeNavHost`](2026-12-02-continuous-depth-nav-host.md) 取代）；[`BreezeShell`](../../../../app/src/main/java/u9521/mioBox/ui/BreezeShell.kt) 仅提供 `BreezeTheme`、`LocalEnableBlur` 与 `BreezeOverlayHost`，保证换肤或调整缩放时不销毁页面状态与 ViewModel。
3. **类型化分栏路由与 `BreezeScene`**：
    - 路由实现 [`PaneRoles`](../../../../app/src/main/java/u9521/mioBox/ui/nav/PaneGroup.kt)（`hostGroups` / `detailGroups`）。所有 `TabRoute` 均包含 `PaneGroup.MainHost`（严禁写入 `detailGroups`），并通过 `PANE_ROUTE_KEY` 在切换 tab 时整条轨道同帧替换。
    - `Scope` / `Playground` → `SubPage` → 嵌套 `SubPage` 组成连续分栏链；`BreezeScene`（strip + viewport）在组合前 `deduped()` 以满足 `SaveableStateHolder` 单次组合约束（轨道三通道与预测返回演进见 [`2026-12-02-continuous-depth-nav-host`](2026-12-02-continuous-depth-nav-host.md)）。
4. **共享全屏 Overlay 与动画对齐**：
    - 所有弹窗与后续迁入的下拉菜单统一托管在 [`BreezeOverlayHost`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlay.kt) 单个全屏 `Dialog` 内（根 `fillMaxSize()`、`setWindowAnimations(0)`、Compose `Scrim` 覆盖进退场防穿透）。
    - [`BreezeAlertDialog`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeAlertDialog.kt) 使用 `BreezeDialogState`；[`BreezeOverlaySheet`](../../../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlaySheet.kt) 由调用方 `if (open)` 条件组合并先 `hide()` 再回调；背景通过 `OverlayBackdrop`（`.Blur` / `.Scrim`）与 0..1 `OverlayProgress` 统一驱动。[`ConfigInputSheet`](../../../../app/src/main/java/u9521/mioBox/ui/config/ConfigInputSheet.kt) 监听 `sheetState.currentValue == Expanded` 后再请求焦点与键盘。下拉菜单托管及 `BackHandler` → `OverlayBackController` 预测返回演进见 [`2026-12-02-breeze-dropdown-menu-overlay`](2026-12-02-breeze-dropdown-menu-overlay.md) 与 [`2026-12-02-overlay-predictive-back`](2026-12-02-overlay-predictive-back.md)。
5. **内部深链与生成图标包**：`MainActivity` 使用 `launchMode="singleTop"` 与无 `BROWSABLE` 的 `miobox://` 协议，经 [`BreezeIntentRouter`](../../../../app/src/main/java/u9521/mioBox/ui/nav/BreezeIntentRouter.kt) 重建含祖先链的 `SubPage` 栈（非法或缺失目标弹 Toast 不改栈）。图标统一经 `tools/icons.toml` + `tools/fetch_material_icons.py` 生成至 `MaterialSymbols.kt` 并登记到 [`BreezeIconGroups`](../../../../app/src/main/java/u9521/mioBox/ui/icons/IconCatalog.kt)。

## Alternatives considered

- **页面各自弹平台 `Dialog` / `ModalBottomSheet`**：无法统一多层叠放顺序、共享背景模糊采样与预测返回拦截，否决。
- **用装饰器 `withDimmedUnderneath()` 掩盖 Scene 类差异或保留 `delay(120)` 弹键盘**：前者依赖外部巧合而非路由契约，后者在低端机或动画中断时遮挡输入框，均否决。
- **引入 `material-icons-extended`**：体积冗余且与 Material Symbols Rounded 风格不统一，否决。

## Consequences

- 跨层 import 会在 `verify-arch-layers.mjs` 直接阻断；新增图标必须修改 `tools/icons.toml` 并重新生成，禁止手写矢量代码。
- `MainHost` 误写入 `detailGroups` 会在首帧触发 `error`，以代码内失败代替静默全分栏。
- 新增 `TabRoute` 需同步更新 `BreezeRoute.TabRoute` 与 [`MainEntry`](../../../../app/src/main/java/u9521/mioBox/ui/screen/main/MainEntry.kt) 的 `when` 分支。
- **后续演进取代部分**：`NavDisplay` 转场已被 [`2026-12-02-continuous-depth-nav-host`](2026-12-02-continuous-depth-nav-host.md)（`BreezeNavHost`）取代；平台 `Popup` 下拉菜单已被 [`2026-12-02-breeze-dropdown-menu-overlay`](2026-12-02-breeze-dropdown-menu-overlay.md)（托管至 `BreezeOverlay`）取代；`OverlayLayer` 的 `BackHandler` 与离散 `MutableTransitionState` 对话框动画已被 [`2026-12-02-overlay-predictive-back`](2026-12-02-overlay-predictive-back.md)（`OverlayBackController` 与 `visibilityProgress`）取代。
