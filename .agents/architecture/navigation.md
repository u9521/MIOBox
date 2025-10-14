# 导航与分栏

Covers: app/src/main/java/u9521/mioBox/ui/BreezeApp.kt, app/src/main/java/u9521/mioBox/ui/BreezeShell.kt, app/src/main/java/u9521/mioBox/ui/nav/, app/src/main/java/u9521/mioBox/ui/animation/, app/src/main/java/u9521/mioBox/ui/component/breeze/bottombar/, app/src/main/java/u9521/mioBox/ui/component/common/pager/, app/src/main/java/u9521/mioBox/ui/screen/main/

机制详述见 [`docs/dev/navigation.md`](../../docs/dev/navigation.md)，本页仅列改动约束。

## 组合根与皮肤外壳

- [`BreezeApp`](../../app/src/main/java/u9521/mioBox/ui/BreezeApp.kt) 是唯一组合根：订阅设置、缩放 `LocalDensity`、持有 `navigator` / `PagerState`，并用 `movableContentOf` 渲染 `NavDisplay`；切勿把 pager 移入 entry 或改为普通 lambda。
- [`BreezeShell`](../../app/src/main/java/u9521/mioBox/ui/BreezeShell.kt) 只包 `BreezeTheme` + `BreezeOverlayHost`（`LocalEnableBlur`）。换肤只换这层，其下 navigator、pager 与 `ViewModelStore` 必须存活。
- `ui/nav/` 与 `ui/animation/` 禁止 `import u9521.mioBox.ui.screen.*`（顶层路由装配只在 `BreezeApp.kt`，由 `verify-arch-layers.mjs` 守护）。

## 路由表与 Scene

- 所有 `TabRoute` 共用 `BreezeMainHostContentKey` 归属同一 Scene；`push` 任一 `TabRoute` 会清空并重置 back stack。
- **每个 tab 的 `hostGroups` 必含 `PaneGroup.MainHost`**：`NavDisplay` 按 `AnimatedSceneKey(scene::class, key)` 判定转场，类变即同帧双跑同一 `movableContentOf` 宿主导致 strip 量到 0 子节点；场景身份由路由声明，不靠装饰器统一。
- `entryProvider` 只做一行一调的路由注册（直接调 `*Entry`）；查表、状态与无效参数 `navigator.pop()` 一律写在 `*Entry` 内。
- [`MainEntry`](../../app/src/main/java/u9521/mioBox/ui/screen/main/MainEntry.kt) 解析 `List<NavTabSpec>` 并绑定导航回调；pager 同步与返回键拦截写在 `MainScreenBreeze`。
- entry 的 metadata 由 `NavKey.paneMarkers()` 生成；增删 tab 同步修改 [`TabRoute`](../../app/src/main/java/u9521/mioBox/ui/nav/BreezeRoute.kt) 与 `MainEntry` 的 `when` 分支（页数从 `TabRoute.entries` 推导）。

## Pager 同步与过冲

- `MainScreenBreeze` 中 pager → 路由必须监听 `settledPage`（不可读 `currentPage`），并保留 `!mainPagerState.isNavigating` 与 `isTopRoute` 两个守卫。
- `BreezePagerOverscroll` 必须同时传给 `BreezeHorizontalPager` 与 `springAnimateToPage`，仅补充切向首尾页的程序化过冲，不接管边缘拖拽手势。

## 分栏与深链

- 分栏靠类型配对：路由实现 [`PaneRoles`](../../app/src/main/java/u9521/mioBox/ui/nav/PaneGroup.kt)，`paneMarkers()` 写入 `PANE_MARKERS_KEY`。旧项 `hostGroups` ∩ 新项 `detailGroups` 非空才并排；`MainHost` 写进 `detailGroups` 会在首帧 `error`。
- 分栏比例由 `SplitRatioSource.ratioFor(startKey, endKey)` 按配对读取（`LocalSplitRatio` / `LocalPaneSlot` 为读出口）。
- tab 共用 `contentKey`，entry 的 `metadata[PANE_ROUTE_KEY]` 携带路由本身；栈底路由变化时整条轨道同帧替换（`cursor`/`seam` 直接 `snapTo`）。
- 返回键用 `PaneBackButton`（`End` 列不渲染）；分屏按钮 `SplitScreenRatioButton` 放 `End` 列 `actions`。
- `BreezeScene`（strip+viewport）按 `i - cursor` 排布；时长 `SPLIT_PAGE_DURATION=400` / `SEAM=340` / `COVER=320` ms；strip 组合前 `deduped()` 满足 `SaveableStateHolder` 单次组合约束。
- `MainActivity`（`launchMode="singleTop"`）经缓冲 `Channel<Intent>` 将链接交给 [`BreezeIntentRouter`](../../app/src/main/java/u9521/mioBox/ui/nav/BreezeIntentRouter.kt)，解析 `miobox://home|scopes|settings|about|theme|palette`、`miobox://playground`（`/node?node=`）、`miobox://scope?id=`、`miobox://subpage?node=` 与 `miobox://node?node=`（无 `BROWSABLE`）。命中时 `replaceAll` 重建含 `SubPage` 祖先链的栈并同步 pager；无效或缺失弹 Toast 且不改栈。
