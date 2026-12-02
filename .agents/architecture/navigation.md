# 导航与分栏

Covers: app/src/main/java/u9521/mioBox/ui/BreezeApp.kt, app/src/main/java/u9521/mioBox/ui/BreezeShell.kt, app/src/main/java/u9521/mioBox/ui/nav/, app/src/main/java/u9521/mioBox/ui/animation/, app/src/main/java/u9521/mioBox/ui/component/breeze/bottombar/, app/src/main/java/u9521/mioBox/ui/component/common/pager/, app/src/main/java/u9521/mioBox/ui/screen/main/

机制详述见 [`docs/dev/navigation.md`](../../docs/dev/navigation.md)，本页仅列改动约束。

## 组合根与皮肤外壳

- [`BreezeApp`](../../app/src/main/java/u9521/mioBox/ui/BreezeApp.kt) 是唯一组合根：订阅设置、缩放 `LocalDensity`、持有 `navigator` / `PagerState`，并用 `movableContentOf` 渲染 `AppNavHost`；切勿把 pager 移入 entry 或改为普通 lambda。
- [`BreezeShell`](../../app/src/main/java/u9521/mioBox/ui/BreezeShell.kt) 只包 `BreezeTheme` + `BreezeOverlayHost`（`LocalEnableBlur`）。换肤只换这层，navigator、pager 与 `ViewModelStore` 必须存活。
- `ui/nav/` 与 `ui/animation/` 禁止 `import u9521.mioBox.ui.screen.*`（顶层路由装配只在 `BreezeApp.kt`，由 `verify-arch-layers.mjs` 守护）。

## 路由表与连续深度宿主

- 所有 `TabRoute` 共用 `BreezeMainHostContentKey` 归属同一 Scene；`push` 任一 `TabRoute` 清空并重置 back stack。
- **每个 tab 的 `hostGroups` 必含 `PaneGroup.MainHost`**：保证切 tab 不换 `scene::class` 与 `scene.key`、仅原地刷新；场景身份由路由声明，不靠装饰器统一。
- `entryProvider` 只做一行一调路由注册（直接调 `*Entry`）；查表、状态与无效参数 `navigator.pop()` 写在 `*Entry` 内。
- [`MainEntry`](../../app/src/main/java/u9521/mioBox/ui/screen/main/MainEntry.kt) 解析 `List<NavTabSpec>` 并绑定回调；pager 同步与返回拦截写在 `MainScreenBreeze`。增删 tab 须同步 [`TabRoute`](../../app/src/main/java/u9521/mioBox/ui/nav/BreezeRoute.kt) 与 `MainEntry` 的 `when` 分支（页数由 `TabRoute.entries` 推导）。
- [`BreezeNavHost`](../../app/src/main/java/u9521/mioBox/ui/nav/BreezeNavHost.kt) 沿 `previousEntries` 剥离建栈，同 `(scene::class, scene.key)` 停止重复入栈；单轴 `animatedTop` 驱动偏移、暗幕与左缘阴影（`d` 延迟到绘制阶段读取）。
- 退场场景标 `isRemoving` 保留原 `index` 至 `d <= -1f` 且非手势期再卸载；若与新活跃栈重叠 `entry.contentKey`（如窄/宽屏切换），立即驱逐并 snap `animatedTop`。
- 预测返回经 [`PredictiveBackController`](../../app/src/main/java/u9521/mioBox/ui/nav/NavDepthDriver.kt) 的 `NavigationEventHandler`：递增奇偶代际并原子 `stop()`，抓 `anchor` 后经无界 `Channel` 集帧算速；提交排空尾帧后 `onBack`，取消走 `updateBounds` 临界阻尼弹簧；Settle 区分静止满步 `tween` 与带速临界阻尼 `spring`（`-sqrt(stiffness) * remainingDistance` 钳位速度防过冲）。
- 仅稳态互动顶页允许 `LocalLifecycleOwner` 到 `RESUMED`，其余可见页封顶 `STARTED`；非互动顶页与退场页在 `PointerEventPass.Initial` 拦截触摸；`LocalNavSceneActive` 与 `LocalNavBackCallback` 防被覆盖分栏抢占返回。

## Pager 同步与过冲

- `MainScreenBreeze` 中 pager → 路由必须监听 `settledPage`（禁读 `currentPage`），并保留 `!mainPagerState.isNavigating` 与 `isTopRoute` 守卫。
- `BreezePagerOverscroll` 须同时传给 `BreezeHorizontalPager` 与 `springAnimateToPage`，仅补切向首尾页程序化过冲，不接管边缘拖拽手势。

## 分栏与深链

- 分栏靠类型配对：路由实现 [`PaneRoles`](../../app/src/main/java/u9521/mioBox/ui/nav/PaneGroup.kt) 并经 `paneMarkers()` 写入 `PANE_MARKERS_KEY`。旧项 `hostGroups` ∩ 新项 `detailGroups` 非空且 `contentKey` 不同才并排（`Scope` / `Playground` / `SubPage` 构成连续分栏链）；`MainHost` 写进 `detailGroups` 首帧 `error`。
- 分栏比例经 `SplitRatioSource.ratioFor(startKey, endKey)` 外层注入（`LocalSplitRatio` / `LocalPaneSlot` 为读出口）；[`StripPane`](../../app/src/main/java/u9521/mioBox/ui/nav/BreezeScene.kt) 在 `lone`（单栏全屏）下发 `LocalPaneSlot = null`，供 `ScopeListBreeze` 隐藏 `PaneBackButton`。
- tab 共用 `contentKey`，`metadata[PANE_ROUTE_KEY]` 携带路由；栈底变化时整条轨道按 `snapVersion` 同帧 `snapTo`。`PaneBackButton` 在 `End` 列不渲染；`SplitScreenRatioButton` 放 `End` 列 `actions`。
- [`BreezeStripLayout`](../../app/src/main/java/u9521/mioBox/ui/nav/BreezeScene.kt) 拆 `cursor` / `seam` / `cover` 三独立通道，按 `i - cursor` 排布（`400/340/320` ms）；换右栏以 `coveringKey` 从右缘覆盖，覆盖途中 pop 保留 `coveringKey` 随被覆盖页协同滑出，三通道全落稳后再裁剪；组合前 `deduped()` 满足 `SaveableStateHolder` 约束；内层预测返回仅锁活动通道（`Cursor`/`Seam`）不冻结其余动画。
- `MainActivity`（`singleTop`）经 `Channel<Intent>` 将链接交给 [`BreezeIntentRouter`](../../app/src/main/java/u9521/mioBox/ui/nav/BreezeIntentRouter.kt)，解析 `miobox://home|scopes|settings|about|theme|palette`、`miobox://playground`（`/node?node=`）、`miobox://scope?id=`、`miobox://subpage?node=` 与 `miobox://node?node=`（无 `BROWSABLE`）；命中用 `replaceAll` 重建含 `SubPage` 祖先链的栈并同步 pager，无效弹 Toast 不改栈。
