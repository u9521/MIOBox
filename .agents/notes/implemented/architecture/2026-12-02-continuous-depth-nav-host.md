# Agent Note: 连续深度导航宿主与预测返回锚点统一

Status: implemented

## Problem

基于 `NavDisplay`（内部 `AnimatedContent`）的转场在打断与连续预测返回下存在结构性缺陷：

1. **状态机不可连续抢占**：`AnimatedContent` 只能在离散 `targetState` 间切换；push/pop 途中再次预测返回、或 pop `C -> B` 半程立即返回 `B -> A` 时，退场页 `C` 会闪没，手势进度也无法从动画当前物理位置无跳变接管。
2. **分栏轨道与外层不同步**：`BreezeScene` 的 `PredictiveBackHandler` 未先 `stop()` 且无抓取锚点，打断动画时跳变；`cursor` / `seam` / `cover` 共用同一协程作用域导致单通道手势冻结其余动画；`cover` 覆盖途中提交返回直接清空 `coveringKey`，令底下旧页闪现。
3. **非稳态交互与生命周期抖动**：退出中的页面仍可响应误触，外层场景与内层分栏的返回优先级及 `RESUMED` 窗口缺少统一封顶。

## Decision

1. **自研 [`BreezeNavHost`](../../../../app/src/main/java/u9521/mioBox/ui/nav/BreezeNavHost.kt) 替换 `NavDisplay`**：在 [`BreezeApp`](../../../../app/src/main/java/u9521/mioBox/ui/BreezeApp.kt) 的 `AppNavHost` 中保留 Navigation 3 Runtime（`NavKey` / `NavEntry` / `rememberDecoratedNavEntries` / `SceneStrategy`），沿 `previousEntries` 剥离 `sceneStack`（同 `(scene::class, scene.key)` 时跳过重复入栈，防止 `Scope` / `Playground` → `SubPage` 多级分栏连续弹出时外层深度跳变）。
2. **单轴线性 `animatedTop` 驱动**：相对深度 `d = animatedTop - index` 统一决定偏移（`-d * width / 3f` 或 `(-d) * width`）、暗幕（[`drawCoveredPageDim`](../../../../app/src/main/java/u9521/mioBox/ui/nav/BreezeDimScene.kt)）与左边缘阴影（[`drawPageLeadingShadow`](../../../../app/src/main/java/u9521/mioBox/ui/nav/BreezeDimScene.kt)），并在 `graphicsLayer` / `drawWithContent` 绘制阶段延迟读取，移除 `LocalNavAnimatedContentScope` 包装与 `ContentTransform` spec。
3. **稳定呈现队列与 `contentKey` 不变量**：退场场景标记 `isRemoving` 保持原 `index` 渲染直至 `d <= -1f` 且非手势期再卸载（保证 `ViewModelStore` / `SaveableStateHolder` 存活至退场完成）；窄/宽屏切换或 `contentKey` 重叠时立即驱逐碰撞场景并同帧 snap `animatedTop`。
4. **奇偶代际 + 抓取锚点 + 双模式 Settle（[`PredictiveBackController`](../../../../app/src/main/java/u9521/mioBox/ui/nav/NavDepthDriver.kt)）**：统一由 `NavigationEventHandler` 驱动外层与分栏。`onBackStarted` 递增奇偶代际并原子 `stop()` 后读取 `anchor`，经无界 `Channel` 顺序集帧并估算速度；`onBackCompleted` 在偶数代际（未触发 `onBackStarted` 的 `targetSdk <= 35` / 三键 / 按键返回）先取消并等待残留取消弹簧后直达 `onBack()`，奇数代际排空尾帧后再 `onBack()`；取消使用带 `updateBounds` 保护的临界阻尼弹簧（`DEPTH_CANCEL_STIFFNESS = 800f`）。Settle 静止满步保留 500ms `IosPageEasing` `tween`，其余切换临界阻尼 `spring`（`DEPTH_SETTLE_STIFFNESS = 700f`）并以 `-sqrt(stiffness) * remainingDistance` 钳位提交速度。
5. **`LifecycleOwner` 封顶与触摸隔离**：稳态互动顶页才到 `RESUMED`，其余可见页封顶 `STARTED`；非互动页在 `PointerEventPass.Initial` 拦截触摸；`LocalNavSceneActive` 与 `LocalNavBackCallback` 阻止被覆盖分栏抢占返回。
6. **修补 [`BreezeStripLayout`](../../../../app/src/main/java/u9521/mioBox/ui/nav/BreezeScene.kt)**：拆分 `cursor` / `seam` / `cover` 为三条独立通道与 `snapVersion`，保留 `StripPane` 的 `lone` 契约（`ScopeListBreeze` 单栏全屏收到 `LocalPaneSlot = null` 以隐藏 `PaneBackButton`），并在 pop 时保留 `coveringKey` 随被覆盖页偏移协同滑出直至全部落稳再裁剪。

## Alternatives considered

- **继续围绕 `NavDisplay` 定制 `SeekableTransitionState`**：仍受 `AnimatedContent` 离散状态与双态场景槽限制，无法在不闪烁的前提下于 pop 半程连续接管下一次预测返回。
- **使用 `NavigationBackHandler` 配合 `NavigationEventState.transitionState`**：`MutableState` 快照会折叠同帧多次 `onBackProgressed`，不如直接挂载 `NavigationEventHandler` + 无界 `Channel` 保证帧序与尾帧排空。
- **在 `BreezeNavHost` 中全量改用弹簧、放弃 `tween`**：会改变静止编程导航既有的 500ms `IosPageEasing` 曲线手感。

## Consequences

- `ui/nav/` 新增 `BreezeNavHost.kt` 与 `NavDepthDriver.kt`，`BreezeDimScene.kt` 降为纯绘制辅助，`NavTransition.kt` 仅保留 `NAV_TRANSITION_DURATION` 与 `IosPageEasing`，均无跨层反向依赖。
- 若未来新增自定义 `SceneStrategy`，仍须保证 `previousEntries` 严格递减且同容器多子状态复用同一 `(scene::class, scene.key)`。
- `onContentReady` 仍由 `AppNavHost` 在首帧组合后回调；换肤或调整 `pageScale` 重建 [`BreezeShell`](../../../../app/src/main/java/u9521/mioBox/ui/BreezeShell.kt) 依然通过 `movableContentOf` 保持导航宿主存活。
