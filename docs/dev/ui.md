# UI 组件与页面约定

Covers: `ui/component/`, `ui/config/`, `ui/screen/`, `ui/theme/`, `data/`

## 单一主题入口

唯一主题入口为 [`BreezeTheme`](../../app/src/main/java/u9521/mioBox/ui/theme/BreezeTheme.kt)，无多皮肤分支。[`UiSettings`](../../app/src/main/java/u9521/mioBox/data/UiSettings.kt) 与 4 值 `ColorMode`（`SYSTEM` / `LIGHT` / `DARK` / `DARK_AMOLED`）均为纯 Kotlin，零 Compose 依赖。

[`SettingsRepository`](../../app/src/main/java/u9521/mioBox/data/repository/SettingsRepository.kt) 暴露响应式 `StateFlow<UiSettings>` 与原子 `update`，每次写入发布新快照并只落盘变化键；页面用 `collectAsStateWithLifecycle()` 订阅。`BreezeTheme` 同时通过 `WindowInsetsControllerCompat` 设置主窗口系统栏图标对比度（overlay 独立窗口自行处理），并读取 [`BreezeShell`](../../app/src/main/java/u9521/mioBox/ui/BreezeShell.kt) 下发的 `LocalEnableBlur`。

## 页面标准骨架

标准页面由 [`BreezeScaffold`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/scaffold/BreezeScaffold.kt) + [`BreezeTopAppBar`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/bar/BreezeTopAppBar.kt) + `BreezeScrollColumn` 构成，四项基础约束均已收进 `BreezeScaffold`：

1. **自动合成悬浮底栏 Insets**：`contentWindowInsets.union(WindowInsets(bottom = LocalNavigationBottomInset.current))`。底栏模式下 `innerPadding.bottom` 为底栏可见高度，侧栏与二级页为系统 `navigationBars`。不在 [`BreezeNavigationLayout`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/bottombar/BreezeNavigationLayout.kt) 内的二级页若带 FAB，需成对传 `fabLift = true` 与 `fabVisible`（抬的是 `effectiveInsets.bottom`，使 FAB、snackbar 与列表底部同步抬升，避免底部留白）。
2. **自动处理 `UiMessage`**：`message != null` 时由 `snackbarHostState.showSnackbar` 展示，触发动作后回调 `onAction`，随后必定回调 `onMessageShown(message.id)`。
3. **根级 `nestedScroll` 与按需 `hazeSource`**：根节点依次挂载顶栏 `scrollBehavior` 与 `searchBarScrollBehavior`；仅在 `LocalEnableBlur` 为真时挂 `hazeSource(hazeState)`，关闭模糊时零离屏录制开销。
4. **`BreezeScrollColumn` 统一滚动列**：内部处理水平 padding、顶底折叠 `Spacer`（扣掉 `verticalArrangement.spacing` 防止底部多出间隔）以及对齐顶底 inset 的 `BreezeVerticalScrollbar`。

顶栏与搜索栏另提供 `BreezeScaffoldScope` 作用域重载，自动复用同一 `scrollBehavior`、`hazeState` 与 `snackbarHostState`。

## 页面文件组织与 MIOBox 页面清单

源码包保持单向依赖，下层禁止反向引用上层（`component/` 严禁依赖 `data/`、`config/`、`ui/nav/`、`ui/screen/`）：

```text
config/ · foundation/ · data/          领域模型、配置存储、系统诊断、设置仓库
  → ui/theme/ · ui/icons/ · ui/util/   主题令牌、生成图标包、跨层协议
  → ui/component/{common,breeze}/      跨皮肤无样式底座与 Breeze 组件库
  → ui/nav/ · ui/animation/            路由、back stack、分栏场景与转场
  → ui/config/                         业务配置渲染器、输入弹窗与控件注册表
  → ui/screen/<feature>/               页面与业务编排
```

每个页面按三层拆分：

| 层   | 文件                            | 职责                                                                               |
|:-----|:--------------------------------|:-----------------------------------------------------------------------------------|
| 状态 | `*ViewModel.kt` / `*UiState.kt` | 状态派生与业务规则；禁止 `ui.component.*` 与 `material3.*`                         |
| 绑定 | `*Entry.kt`                     | 接入仓库 / `ConfigStore` / `LocalBreezeNavigator`、无效参数 `pop()`；零组件 import |
| 皮肤 | `*Breeze.kt`                    | 纯 UI，只收状态与动作回调                                                          |

| 页面         | Entry                                                                                                   | 说明                                                                                                                                                                                                                                |
|:-------------|:--------------------------------------------------------------------------------------------------------|:------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 首页 Tab     | [`HomeEntry`](../../app/src/main/java/u9521/mioBox/ui/screen/home/HomeEntry.kt)                         | LSPosed 服务状态、DexKit 反混淆表详情、内核 / SELinux / Seccomp、Root 诊断                                                                                                                                                          |
| 作用域 Tab   | [`ScopeListEntry`](../../app/src/main/java/u9521/mioBox/ui/screen/scopelist/ScopeListEntry.kt)          | 作用域目录与全站配置节点搜索                                                                                                                                                                                                        |
| 设置 Tab     | [`SettingsEntry`](../../app/src/main/java/u9521/mioBox/ui/screen/settings/SettingsEntry.kt)             | 主题入口、调试日志、全量重建 Dex 表、JSON 备份/恢复、Playground 与关于                                                                                                                                                              |
| 作用域配置页 | [`ScopeEntry`](../../app/src/main/java/u9521/mioBox/ui/screen/scope/ScopeEntry.kt)                      | 配置树渲染、搜索高亮、帮助模式（[`HelpSheet`](../../app/src/main/java/u9521/mioBox/ui/screen/help/HelpSheet.kt)）与重启按钮（[`RestartScopeButton`](../../app/src/main/java/u9521/mioBox/ui/screen/restart/RestartScopeButton.kt)） |
| 子页         | [`SubPageEntry`](../../app/src/main/java/u9521/mioBox/ui/screen/subpage/SubPageEntry.kt)                | 渲染 `ConfigNode.SubPage` 并支持多级分栏下钻                                                                                                                                                                                        |
| 主题与调色板 | [`ColorPaletteEntry`](../../app/src/main/java/u9521/mioBox/ui/screen/colorpalette/ColorPaletteEntry.kt) | `ColorMode`、种子色、`PaletteStyle`、`ColorSpec`、模糊开关与页面缩放                                                                                                                                                                |
| 关于         | [`AboutEntry`](../../app/src/main/java/u9521/mioBox/ui/screen/about/AboutEntry.kt)                      | 模块信息与仓库链接                                                                                                                                                                                                                  |
| Playground   | [`PlaygroundEntry`](../../app/src/main/java/u9521/mioBox/ui/screen/playground/PlaygroundEntry.kt)       | 独立内存态配置 DSL 试验场                                                                                                                                                                                                           |

## 组件清单

| 目录                 | 主要组件                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |
|:---------------------|:-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `breeze/scaffold/`   | [`BreezeScaffold`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/scaffold/BreezeScaffold.kt)、`BreezeScaffoldScope`、`BreezeScrollColumn`                                                                                                                                                                                                                                                                                                                                                             |
| `breeze/bar/`        | [`BreezeTopAppBar`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/bar/BreezeTopAppBar.kt)、[`SearchAppBarBreeze`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/bar/SearchBarBreeze.kt)、[`ExpressiveTabRow`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/bar/ExpressiveTabRow.kt)、[`TabBreeze`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/bar/TabBreeze.kt)                                                                                                  |
| `breeze/bottombar/`  | [`BreezeNavigationLayout`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/bottombar/BreezeNavigationLayout.kt)、[`BottomBarBreeze`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/bottombar/BottomBarBreeze.kt)、[`NavigationRailBreeze`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/bottombar/NavigationRailBreeze.kt)、[`rememberMainPagerState`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/bottombar/BreezeMainPagerState.kt)、`LocalNavigationBottomInset` |
| `common/pager/`      | [`BreezeHorizontalPager`](../../app/src/main/java/u9521/mioBox/ui/component/common/pager/BreezeHorizontalPager.kt)、[`BreezePagerOverscroll`](../../app/src/main/java/u9521/mioBox/ui/component/common/pager/BreezePagerOverscroll.kt)、[`springAnimateToPage`](../../app/src/main/java/u9521/mioBox/ui/component/common/pager/PagerScroll.kt)（见 [docs/dev/navigation.md](navigation.md)）                                                                                                                     |
| `breeze/list/`       | [`SegmentedListGroup`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/list/SegmentedListGroup.kt)、[`SegmentedNavItem`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/list/SegmentedRows.kt) / `SegmentedAppIconItem` / `SegmentedSwitchItem` / `SegmentedRadioItem` / `SegmentedDropdownItem` / `SegmentedMenuRow` / `SegmentedSliderItem`、[`BreezeVerticalScrollbar`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/list/BreezeScrollbar.kt) / `BreezeHorizontalScrollbar`    |
| `common/list/`       | `VerticalScrollbar`、`HorizontalScrollbar`、`ScrollToTopOnChange`                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| `breeze/dialog/`     | [`ConfirmDialogBreeze`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/dialog/DialogBreeze.kt) / [`rememberConfirmDialog`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/dialog/Dialog.kt)、`LoadingDialogBreeze` / `rememberLoadingDialog`、[`SelectDialogBreeze`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/dialog/SelectDialogBreeze.kt)、[`InputDialogBreeze`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/dialog/InputDialogBreeze.kt)                     |
| `breeze/overlay/`    | [`BreezeOverlayHost`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlay.kt)、`BreezeOverlay`、[`BreezeAlertDialog`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeAlertDialog.kt)、[`BreezeOverlaySheet`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/overlay/BreezeOverlaySheet.kt)、`overlayBackdrop`（见 [docs/dev/overlay.md](overlay.md)）                                                                                               |
| `breeze/sheet/`      | [`ActionSheetBreeze`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/sheet/ActionSheetBreeze.kt)、[`MultiSelectBottomSheet`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/sheet/MultiSelectBottomSheet.kt)、[`ColorPickerSheetBreeze`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/sheet/ColorPickerSheetBreeze.kt)                                                                                                                                                           |
| `breeze/menu/`       | [`DropdownActionPopup`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/menu/DropdownActionPopup.kt)                                                                                                                                                                                                                                                                                                                                                                                                    |
| `breeze/button/`     | [`BreezeBackButton`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/button/BreezeBackButton.kt)、`BreezeActionButton`、[`PaneBackButton`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/button/PaneBackButton.kt)、[`ActionButton`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/button/ButtonRow.kt)、[`SplitScreenRatioButton`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/button/SplitScreenRatioButton.kt)                                                    |
| `breeze/feedback/`   | `StatusTagBreeze`、`BreezeSnackBarHost`                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| `breeze/expressive/` | `TonalCard`、`ExpressiveSwitch`、`ExpressiveSingleSelectToggleButtonGroup`、`ExpressiveMultiSelectToggleButtonGroup`、`BreezePullToRefresh`                                                                                                                                                                                                                                                                                                                                                                      |
| `breeze/text/`       | [`OutlinedTextEdit`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/text/InputText.kt)、[`ShellLogScaffold`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/text/ShellLogs.kt) / `ShellLogText`                                                                                                                                                                                                                                                                                              |
| `breeze/markdown/`   | [`LazyMarkdownContent`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/markdown/MarkdownContent.kt)、`BreezeMarkdownStyle`、`breezeMarkdownDefault`                                                                                                                                                                                                                                                                                                                                                    |
| `common/`            | `AppIconImage`、`KeyEventBlocker`                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |

## 搜索链路

[`ScopeListBreeze`](../../app/src/main/java/u9521/mioBox/ui/screen/scopelist/ScopeListBreeze.kt) 顶栏使用 [`SearchAppBarBreeze`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/bar/SearchBarBreeze.kt) 搜索全部作用域下的配置节点：

1. **收起态**：随顶栏折叠，上报查询字符串，过滤由 `ConfigTree.searchNodes` 完成。
2. **展开态**：全屏搜索框挂载 `Modifier.overlayBackdrop(zIndex = 1f)` 以便上层弹窗模糊它；点击命中项先调 `closeSearch()` 再构建目标作用域 + `SubPage` 祖先链并高亮目标节点。
3. **结果列表**：`LazyColumn` + `SegmentedListItem`。

## 主题与设置读取

| `UiSettings` 字段                       | 消费方                                                                                   |
|:----------------------------------------|:-----------------------------------------------------------------------------------------|
| `colorMode`                             | `BreezeTheme` 解析 `darkTheme` / `amoledMode`                                            |
| `keyColor`、`paletteStyle`、`colorSpec` | `BreezeTheme` 生成色板（`keyColor == 0` 走动态取色）                                     |
| `enableBlur`                            | `BreezeShell` 经 `LocalEnableBlur` 下发，并切换 `BreezeOverlayHost` 的 `OverlayBackdrop` |
| `pageScale`                             | [`BreezeApp`](../../app/src/main/java/u9521/mioBox/ui/BreezeApp.kt) 缩放 `LocalDensity`  |

新增全局外观项须同步三处：[`UiSettings`](../../app/src/main/java/u9521/mioBox/data/UiSettings.kt)、[`SettingsRepositoryImpl`](../../app/src/main/java/u9521/mioBox/data/repository/SettingsRepositoryImpl.kt) 与 [`ColorPaletteEntry`](../../app/src/main/java/u9521/mioBox/ui/screen/colorpalette/ColorPaletteEntry.kt) / [`ColorPaletteScreenBreeze`](../../app/src/main/java/u9521/mioBox/ui/screen/colorpalette/ColorPaletteScreenBreeze.kt)。

## 图标与无预览约定

- **图标包**：`ui/icons/` 由 `tools/fetch_material_icons.py` 按 `tools/icons.toml` 从 Google Fonts 生成，入口为 [MaterialSymbols.kt](../../app/src/main/java/u9521/mioBox/ui/icons/MaterialSymbols.kt)（[`MaterialSymbols`](../../app/src/main/java/u9521/mioBox/ui/icons/MaterialSymbols.kt)）；禁止手写图标或引入 `material-icons-extended`。
- **无预览与截图测试**：项目不写 `@Preview`，也不引入 `ui-tooling` 或 Compose 截图测试插件；UI 交互与状态流转在真机或模拟器验证。

## 分段列表

[`SegmentedListGroup`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/list/SegmentedListGroup.kt) 统一处理组标题、首尾 `16.dp` / 中间 `4.dp` 圆角与 3D 显隐折叠（常量见 [SegmentedMotion.kt](../../app/src/main/java/u9521/mioBox/ui/component/breeze/list/SegmentedMotion.kt)）：

- 行组件通过 `LocalSegmentedItemShapes` 读取形状；组外单独使用时回退单行全圆角。
- 隐藏行以顶边为轴做 `rotateX(-38°)` 折叠并收缩高度，尺寸动画采用临界阻尼 `tween`（展开 500ms / 收起 400ms）防止弹簧过冲闪烁；退场期冻结 `EnterExitState.PostExit` 的首尾标记以防圆角中途变尖。
