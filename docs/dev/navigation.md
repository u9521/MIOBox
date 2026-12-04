# 导航、back stack 与分栏

Covers: `ui/nav/`, `ui/animation/`, `ui/BreezeApp.kt`, `ui/BreezeShell.kt`, `ui/component/breeze/bottombar/`, `ui/component/common/pager/`, `ui/screen/main/`

## 单一 back stack

[`BreezeNavigator`](../../app/src/main/java/u9521/mioBox/ui/nav/BreezeNavigator.kt) 持有 `SnapshotStateList<NavKey>`：

- **Tab 路由**（[`BreezeRoute`](../../app/src/main/java/u9521/mioBox/ui/nav/BreezeRoute.kt) 的 `TabRoute`）：`push` 时清空并重置整个 back stack，栈底恒为当前 tab。
- **二级路由**：`push` 直接压入栈顶；`pushOrReplaceSameClass` 或分栏左列选中同级项时 `replace` 栈顶，避免同级详情无限堆叠。

## 组合根 `BreezeApp` 与皮肤外壳 `BreezeShell`

[`BreezeApp`](../../app/src/main/java/u9521/mioBox/ui/BreezeApp.kt) 是唯一组合根：订阅 `SettingsRepository.settings`、按 `pageScale` 缩放 `LocalDensity`、监听未激活周期的预览写入提示、创建 `navigator` 与 `pagerState`，并用 `movableContentOf` 包裹 `AppNavHost`。

[`BreezeShell`](../../app/src/main/java/u9521/mioBox/ui/BreezeShell.kt) 只负责皮肤运行外壳：`LocalEnableBlur` → `BreezeTheme` → `BreezeOverlayHost`。换肤只替换该层，`navigator`、`pagerState` 与各 `NavEntry` 的 `ViewModelStore` 留在上层，切换不丢栈、不重启协程。

## Pager 归属与同一场景

切换 tab 会替换栈底 `NavEntry`，因此 `PagerState` 在 `BreezeApp` 创建，并通过 `movableContentOf` 渲染 [`MainEntry`](../../app/src/main/java/u9521/mioBox/ui/screen/main/MainEntry.kt)（切勿移入普通 entry lambda）。

所有 `TabRoute` 在 `entryProvider` 的 `fallback` 中共用 [`BreezeMainHostContentKey`](../../app/src/main/java/u9521/mioBox/ui/nav/NavExt.kt)，Navigation 3 将全部 tab 视为同一 Scene，切页不触发 `BreezeNavHost` 场景转场。

## Pager 与路由双向同步

[`MainEntry`](../../app/src/main/java/u9521/mioBox/ui/screen/main/MainEntry.kt)（零组件 import）装配 `List<NavTabSpec>` 与路由回调；双向同步由 [`MainScreenBreeze`](../../app/src/main/java/u9521/mioBox/ui/screen/main/MainScreenBreeze.kt) 持有：

- **路由 → pager**：`LaunchedEffect(tabRouteIndex)` 调用 `mainPagerState.animateToPage(index)`。
- **pager → 路由**：监听 `pagerState.settledPage`（不读 `currentPage`，防止跨页途经中间页误写路由），并加两重守卫：
    - `!mainPagerState.isNavigating`：避免路由发起的动画重复写栈；
    - `navigator.isTopRoute()`：避免预测性返回预组合底层主页时清栈。
- **底栏高亮跟随**：监听 `pagerState.currentPage` 调用 `mainPagerState.syncPage()`。

## Pager 配置与边界过冲

[`BreezeHorizontalPager`](../../app/src/main/java/u9521/mioBox/ui/component/common/pager/BreezeHorizontalPager.kt) 与 [`springAnimateToPage`](../../app/src/main/java/u9521/mioBox/ui/component/common/pager/PagerScroll.kt) 收口三项行为：

1. **全量预组合**：`beyondViewportPageCount = pageCount - 1` 与稳定 `key`，消除首滑白帧与状态丢失。
2. **自定义弹簧滚动**：通过 `scroll(MutatePriority.UserInput)` 全程驱动弹簧动画，并在 mutation 内提交 `updateCurrentPage`，避免跨多页切换时先瞬移再滑动。
3. **首尾页切页过冲**：pager 滚动钳位在合法边界内，`animateToPage` 将未消费位移写入 [`BreezePagerOverscroll`](../../app/src/main/java/u9521/mioBox/ui/component/common/pager/BreezePagerOverscroll.kt) 做纯水平平移并随弹簧归零（弹簧参数 `dampingRatio = 0.88f, stiffness = 450f`）；边缘手势拖拽保持平台默认拉伸。

## 返回键拦截

[`MainScreenBreeze`](../../app/src/main/java/u9521/mioBox/ui/screen/main/MainScreenBreeze.kt) 在 `isTopRoute` 且满足 `tabRouteIndex != 0 || selectedPage != 0 || isNavigating` 时拦截返回键并跳回 `Home`，避免非首页 tab 或切页动画中途按返回直接退出 Activity。

## 连续深度宿主与预测返回

[`BreezeNavHost`](../../app/src/main/java/u9521/mioBox/ui/nav/BreezeNavHost.kt) 保留 Navigation 3 Runtime（`NavKey` / `NavEntry` / `rememberDecoratedNavEntries` / `SceneStrategy`），沿 `scene.previousEntries` 迭代构建 `sceneStack`（同 `(scene::class, scene.key)` 跳过重复入栈，防止宽屏分栏连续弹出时外层深度跳变），并以单轴 `animatedTop` 统一驱动：

- **线性深度绘制**：相对深度 `d = animatedTop - index` 在 `graphicsLayer` 与 `drawWithContent` 阶段延迟读取，分别控制推入/弹出位移、[`drawCoveredPageDim`](../../app/src/main/java/u9521/mioBox/ui/nav/BreezeDimScene.kt) 遮盖暗幕与 [`drawPageLeadingShadow`](../../app/src/main/java/u9521/mioBox/ui/nav/BreezeDimScene.kt) 左边缘阴影。
- **退场保留与碰撞驱逐**：退出场景标记 `isRemoving` 并保留原 `index`，直到手势结束且 `d <= -1f` 再卸载以保全状态；窄/宽屏切换或同一 `entry.contentKey` 碰撞时立即驱逐旧场景并同帧 `snapTo`。
- **统一手势驱动**：外层 `BreezeNavHost` 与内层分栏共用 [`PredictiveBackController`](../../app/src/main/java/u9521/mioBox/ui/nav/NavDepthDriver.kt) 的 `NavigationEventHandler`。`onBackStarted` 递增奇偶代际、原子 `stop()` 并抓取当前 `anchor`，经无界 `Channel` 顺序收集进度与估算速度；`onBackCompleted` 在偶数代际（无 `onBackStarted` 的三键/按键返回）先取消并等待残留弹簧后直达 `onBack()`，奇数代际排空尾帧后再 `onBack()`；取消时走 `updateBounds` 保护的临界阻尼弹簧（`DEPTH_CANCEL_STIFFNESS = 800f`）。Settle 静止满步走 `NAV_TRANSITION_DURATION`（500ms）`IosPageEasing` `tween`，带速或中途抢占切换临界阻尼 `spring`（`DEPTH_SETTLE_STIFFNESS = 700f`）并以 `-sqrt(stiffness) * remainingDistance` 钳位提交速度防过冲。
- **生命周期封顶与触摸隔离**：仅非移除、位于栈顶、无手势且 `|d| <= 1e-3f` 的稳态页面由 `rememberLifecycleOwner` 升至 `RESUMED`，其余可见页封顶 `STARTED`；`|d| > 0.02f` 或手势期间在 `PointerEventPass.Initial` 拦截触摸；`LocalNavSceneActive` 与 `LocalNavBackCallback` 防止被覆盖的分栏场景抢占返回键。

## 列表 / 详情分栏

[`BreezeListDetailSceneStrategy`](../../app/src/main/java/u9521/mioBox/ui/nav/BreezeScene.kt) 按栈尾连续 entry 的 [`PaneGroup`](../../app/src/main/java/u9521/mioBox/ui/nav/PaneGroup.kt) 配对：旧项 `hostGroups` 与新项 `detailGroups` 有交集且 `contentKey` 不同时在宽屏（Rail 模式）并排展示，窄屏退回单栏覆盖。配对元数据通过 `NavKey.paneMarkers()` 写入 `NavEntry.metadata`：

- `PaneGroup.MainHost` 仅标记「归属主场景」，严禁放入 `detailGroups`。
- `TabRoute.Scope`、`Scope` 与 `Playground` 均主持 `PaneGroup.Scope`；`SubPage` 同时作为 `Scope` / `SubPage` 的详情与下级 `SubPage` 的宿主，因此子页可连续多级分栏。
- 分栏比例与列位由 [SplitPaneLocals.kt](../../app/src/main/java/u9521/mioBox/ui/util/SplitPaneLocals.kt) 与 [PaneSlot.kt](../../app/src/main/java/u9521/mioBox/ui/util/PaneSlot.kt) 下发；[`SplitScreenRatioButton`](../../app/src/main/java/u9521/mioBox/ui/component/breeze/button/SplitScreenRatioButton.kt) 自动绑定两者。[`StripPane`](../../app/src/main/java/u9521/mioBox/ui/nav/BreezeScene.kt) 在 `lone`（`stack.size == 1` 单栏全屏）时提供 `LocalPaneSlot = null`，供 `ScopeListBreeze` 隐藏 `PaneBackButton`；在左列（`LocalPaneSlot == PaneSlot.Start`）点击同级子项时 `replace` 栈顶，右列或单页时 `push` 下钻。
- 宽屏轨道 [`BreezeStripLayout`](../../app/src/main/java/u9521/mioBox/ui/nav/BreezeScene.kt) 维护 `cursor`、`seam`、`cover` 三条独立 `Animatable` 通道与 `snapVersion`，组合前按 `contentKey` 去重：换右栏时新页以 `coveringKey` 从右侧覆盖旧页，若覆盖途中有弹出操作会保留 `coveringKey` 随被覆盖页协同滑出，直到三条通道全部落稳再裁剪多余页；内层预测返回同样经 `PredictiveBackController` 接管当前活动通道（`Cursor` 或 `Seam`），仅锁定手势通道而不冻结其余收敛动画。

## 路由表与 `miobox://` 深链

`BreezeApp` 的 `entryProvider` 只保留一行一调的路由注册；参数校验与无效 `pop()` 收进各 `*Entry`。

[`MainActivity`](../../app/src/main/java/u9521/mioBox/MainActivity.kt) 将冷启动与 `onNewIntent` 写入缓冲 `Channel<Intent>`，由 [`BreezeIntentRouter`](../../app/src/main/java/u9521/mioBox/ui/nav/BreezeIntentRouter.kt) 解析 `miobox://` 链接并整栈替换（Manifest 仅声明 `VIEW` + `DEFAULT`，不加 `BROWSABLE`）：

| 深链                                                      | 目标路由栈                                                |
|:----------------------------------------------------------|:----------------------------------------------------------|
| `miobox://home` / `miobox://scopes` / `miobox://settings` | 对应 `TabRoute`（`Home` / `Scope` / `Settings`）          |
| `miobox://about`                                          | `[TabRoute.Settings, About]`                              |
| `miobox://theme` / `miobox://palette`                     | `[TabRoute.Settings, ColorPalette]`                       |
| `miobox://playground`                                     | `[TabRoute.Settings, Playground()]`                       |
| `miobox://playground/node?node=<key>`                     | `Settings` → `Playground`（+ `SubPage` 祖先链并高亮目标） |
| `miobox://scope?id=<scopeId>`                             | `[TabRoute.Scope, Scope(scopeId)]`                        |
| `miobox://subpage?node=<subPageKey>`                      | `Scope` → `Scope(scopeId)` → 祖先链 → `SubPage`           |
| `miobox://node?node=<nodeKey>`                            | `Scope` → `Scope(scopeId)` → 祖先链（末页高亮目标节点）   |

目标不存在或 URI 格式无效时分别弹出短 Toast 提示；非 `miobox://` Intent 静默忽略。

## 增删 Tab

[`BreezeRoute`](../../app/src/main/java/u9521/mioBox/ui/nav/BreezeRoute.kt) 的 `TabRoute` 为唯一真源（顺序即 pager 顺序，自带 `labelRes` / `selectedIcon` / `unselectedIcon`）。增删 tab 仅需同步 `TabRoute` 枚举与 [`MainEntry`](../../app/src/main/java/u9521/mioBox/ui/screen/main/MainEntry.kt) 的 `when` 分支（编译器穷举检查），页数与导航项数量均由 `TabRoute.entries` 自动推导。
