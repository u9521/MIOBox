# 页面与组件

Covers: app/src/main/java/u9521/mioBox/ui/screen/, app/src/main/java/u9521/mioBox/ui/component/, app/src/main/java/u9521/mioBox/ui/config/

## 五层单向依赖

`data/` → `ui/theme|icons|util/` → `ui/component/{common,breeze}/` → `ui/nav|animation/` → `ui/screen/`（及 `ui/config/`），下层严禁反向 import，由 `verify-arch-layers.mjs` 守护：

- `ui/component/` 禁止依赖 `data`、`config`、`foundation`、`ui/config`、`ui/nav`、`ui/screen`；`common/` 禁止依赖 `breeze/`。
- 组件文件必须落在 `ui/component/common/` 或 `ui/component/breeze/` 下。

## 页面骨架与配置渲染

标准页面由 [`BreezeScaffold`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/scaffold/BreezeScaffold.kt) + `BreezeTopAppBar` 组成（见 [`docs/dev/ui.md`](../../docs/dev/ui.md)）：

1. 自动 `union` `LocalNavigationBottomInset`， **禁传 `bottomInnerPadding`**；非主壳页面传 `fabLift = true`（配 `fabVisible`）抬升 FAB。
2. 根节点挂 `scrollBehavior` 与 `searchBarScrollBehavior`；仅 `LocalEnableBlur` 为真时挂 `hazeSource`；`message: UiMessage?` 自动转 snackbar 并回调 `onMessageShown`。
3. 滚动内容用 [`BreezeScrollColumn`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/scaffold/BreezeScaffold.kt)，不要手写 `onlyHorizontal()` + 顶底 `Spacer`。

**配置页例外**（详见 [`docs/dev/config.md`](../../docs/dev/config.md)）：[`ConfigRenderer`](../../app/src/main/java/u9521/mioBox/ui/config/ConfigRenderer.kt) 自持 `LazyColumn`（传 `innerPadding`、`LazyListState` 与 `topBarScrollBehavior`）， **禁套 `BreezeScrollColumn`**：

- 扁平化 `Header`/`Row` 并按可见首末自理 16dp 圆角；可选 `headerContent` 占位 index 0（跳转 `animateScrollToItem` 须偏移 `headerOffset`）。
- 业务状态横幅 [`ServiceStatusBanner`](../../app/src/main/java/u9521/mioBox/ui/screen/common/ServiceStatusBanner.kt) 属 `ui/screen/common/`（Playground 传 `null` 不显）。
- `HIDE` 留零高折叠；[`searchNodes`](../../app/src/main/java/u9521/mioBox/ui/screen/scopelist/ScopeListSearch.kt) 索引命名 `Category`/`SubPage` 与叶节点，命中 `HIDE` 揭示为只读帮助样式。
- 数值/文本与滑块行内只读，点击非滑块区弹 [`ConfigInputSheet`](../../app/src/main/java/u9521/mioBox/ui/config/ConfigInputSheet.kt)（等 `Expanded` 后再弹键盘；恢复默认只填不写）；高亮动画由渲染器持有（行内 `LocalHighlightTint`，`Category` 用 `LocalCategoryHighlightColor` 脉冲外背景）。

## 帮助模式与重启

- 配置页顶栏问号切入帮助模式（[`HelpModeState`](../../app/src/main/java/u9521/mioBox/ui/screen/help/HelpModeState.kt) 与 `LazyListState` 由 `Entry` 持有），点击节点弹出 [`HelpSheet`](../../app/src/main/java/u9521/mioBox/ui/screen/help/HelpSheet.kt)（关掉 sheet 不退出帮助模式）。
- 正文由 [`toHelpMarkdown`](../../app/src/main/java/u9521/mioBox/config/help/NodeHelpMarkdown.kt) 从节点声明派生五段式双语内容（含 `ApplyEffect` 与失败 DexKit 查询警告）， **不要另写文案**。
- 重启作用域：`android`→`reboot`、`systemui`→`pkill`、其余 `am force-stop`，无包名不显。

## 三层业务漏斗与 Playground

`ui/screen/<feature>/` 固定三层：

| 层   | 文件                           | 硬约束                                                                            |
|:-----|:-------------------------------|:----------------------------------------------------------------------------------|
| 状态 | `*ViewModel.kt`、`*UiState.kt` | 禁止 `ui.component.*` 与 `material3.*`；管理派生、弹窗状态与 `UiMessage`          |
| 绑定 | `*Entry.kt`                    | 零 `ui.component.*` 与 `material3.*` import；只做状态装配、导航与无效参数 `pop()` |
| 皮肤 | `*Breeze.kt`                   | 纯 UI，只收 `(state, actions)`                                                    |

- `*Entry.kt` 不持有 `SnackbarHostState` 等命令式句柄；一次性反馈走 `UiMessage`。
- Playground 位于 `ui/screen/playground/`（设置页仅用 `BuildConfig.DEBUG` 门控入口），挂于独立 `playgroundHost`（`ConfigStore(MemoryConfigBackend())` + `registerPlaygroundScope`），不触碰生产树或 `RemotePreferences`。
