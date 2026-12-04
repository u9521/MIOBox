# Agent Note: 最近任务隐藏默认桌面卡片

Status: implemented

## Problem

第三方启动器（如 Lawnchair）设为默认桌面时，从桌面直接上滑进入最近任务后，默认桌面卡片残留。上一版用「手势起手即阻断 stub」或「改 `isGoingUp`」都会破坏手感或引入新缺陷。按 `a16_launcher` 字节码核实：

- **ZTE 松手自滚**：`AbsSwipeUpHandler#handleNormalGestureEnd` 在 `RECENTS` 且 `destinationPage==0`、`childCount>1`、非网格时执行 `mRecentsView.snapToPage(1, ~350ms)`（`zte_feature_recent_snap_to_next`），已把列表平滑滚 +1 页，最新有效卡片居中。
- **`isGoingUp` 是陷阱**：`FallbackRecentsView:170` 调 `createTaskDismissAnimation(..., false, 150L, false, false, false)`，ZTE 第 8 参 `isGoingUp=false`。改成 `true` 会让 `RecentsView:5701` 再叠一次 -1 页 `translateTaskWhenDismissed`，叠加 ZTE 的 +1 页变 +2 页（最新任务冲出屏幕）；150ms 结束 `resetTaskVisuals()` 清平移又闪回最新任务。**故绝不改 `isGoingUp`。**
- **150ms vs 350ms**：`onPrepareGestureEndAnimation` 的 `V(150L)` 在 150ms 回调 `setCurrentTask(-1)`（清 `mHomeTask` 并 `setRunningTaskHidden(false)`），而 `snapToPage(1)` 要滚 350ms；若 150ms 放行，第 0 页隐藏 home 卡会在滚动中途现形。
- **松手前闪现与池污染**：`AbsSwipeUpHandler:1129-1130` 在 `onPrepareGestureEndAnimation` 之前（仍处 `DRAGGING`）调用 `RecentsView#setRunningTaskHiddenKeepThumbnailInvisible(false)` 与 `setTasksTitleHidden(false)`。`Fallback` 未覆写前者，导致 `mRunningTaskAttachAlpha=1f` 且仅把 `SnapshotView` 设为 `INVISIBLE(4)`，随后标题/图标淡入闪现 ~270ms；更糟的是 `TaskView#onRecycle()/bind()` 均不重置 `snapshotView.visibility`，被设成 `4` 的 `homeView` 回收到 `mTaskViewPool` 后会污染其余任务卡，使缩略图整块透明。

## Decision

仅 `com.zte.mifavor.launcher` 作用域，零 DexKit（不改 `LauncherDexQueries.schemaVersion`），不硬编码混淆名，按稳定签名反射。按 `FallbackRecentsView` 实例挂 `WeakHashMap<Any, ViewState>`，主线程状态机 `GesturePhase { IDLE, DRAGGING, SETTLING }`。核心：**松手后全交给 ZTE `snapToPage(1)` 滚动，删除改 `isGoingUp` 的 Hook**；在 350ms 滚动结束的 `onPageEndTransition` 同帧静默移除 home 卡并重锚。

| Hook | 目标 | 作用 |
|:-----|:-----|:-----|
统一守卫 `isGuardingHome(owner)`：`SETTLING || (DRAGGING && currentHomeTaskId != null)`。

| Hook | 目标 | 作用 |
|:-----|:-----|:-----|
| 1 / 1b | `Fallback#onGestureAnimationStartOnHome` / `RecentsView#onGestureAnimationStart`（1 参） | 桌面起手置 `DRAGGING` 并记 `homeTaskId`；非 `DRAGGING` 直接进 `onGestureAnimationStart` 说明来自真实 App，立即 `resetState` 防残留 `SETTLING` 误伤。 |
| 2 | `Fallback#onPrepareGestureEndAnimation`（3 参） | `proceed` 原样放行；`endTarget==RECENTS` 且有 home 时转 `SETTLING`。 |
| 3a | `Fallback/RecentsView#setRunningTaskHidden` + `RecentsView#setRunningTaskHiddenKeepThumbnailInvisible` | `isGuardingHome` 且 `false` 时改传 `true`，保 `attachAlpha=0f` 且绝不调 `setSnapshotViewVisible(..., 4)`。 |
| 3b | `Fallback#setCurrentTask`（`int`） | `SETTLING` 且 `-1` 时暂缓，`finishSettling` 补调。 |
| 3c / 3d | `RecentsView#applyAttachAlpha` / `setTasksTitleHidden`（`after`） | `isGuardingHome` 时压 `homeView.setAttachAlpha(0f)`；`setTasksTitleHidden(false)` 后取消 `homeView.mTitleAnimator` 并置 `setTitleHidden(true)`+`setTitleAlpha(0f)`。 |
| 4 | `Fallback/RecentsView#applyLoadPlan` + `shouldAddStubTaskView` | `DRAGGING` 放行；`SETTLING` 暂存过滤后 plan；`IDLE` 过滤默认桌面、清 `mHomeTask`、阻断 stub。 |
| 5 / 6 / 7 | `onPageEndTransition` / `onGestureAnimationEnd` / `reset` | 正常收口 `finishSettling`、兜底收口或退出清状态。 |
| 8 | `TaskView#onRecycle`（0 参，`after`） | 底线恢复 `setThumbnailVisibility(VISIBLE, -1)`，杜绝 `INVISIBLE` 快照入池。 |

**同帧无跳变重锚（`finishSettling`，镜像 `AnonymousClass23#onEnd` 非网格清理）**：`homeIndex=indexOfChild(homeView)`、`oldPage=mCurrentPage`、`newPage=if (homeIndex in 0..oldPage) maxOf(0, oldPage-1) else oldPage`。免污染 `TaskViewPool` 先取消 `mTitleAnimator` 并恢复 `homeView` 的 `alpha=1f`/`VISIBLE`/`setAttachAlpha(1f)`/`setTitleHidden(false)`/`setTitleAlpha(1f)`/`setSnapshotViewVisible(VISIBLE)`/`setThumbnailVisibility(VISIBLE,-1)`；再 `removeViewInLayout(homeView)`（触发 `onViewRemoved -> clearAndRecycleTaskView`，`mTaskViewCount--`）；`removeFromTopRowSet`；`updateTaskSize()`；`updateScrollSynchronously()`（`onMeasure+onLayout` 重算 `mPageScrolls`）；`setCurrentPage(newPage)`（`updateCurrentPageScroll` 直接 `setPrimary(getScrollForPage(newPage))` + `forceFinishScroller`）。删卡使后续子卡左移一页，同步把滚动改到 `newPage`，同一帧完成，居中卡片 1 像素不动（LTR/RTL、竖/横屏由 `getScrollForPage` 处理）。再清 `mHomeTask=null` + `setCurrentTask(-1)` + `setRunningTaskHidden(false)`；剩余任务为 0 则 `updateEmptyMessage()`。最后置 `IDLE` 重放 `pendingPlan`（`applyLoadPlan` 按 `getTaskViewAt(mCurrentPage)` 记住并滚回同一张卡，重放不跳）。

**150ms 防露头（实证选择）**：`setCurrentTask(-1)` 内部先 `super.setCurrentTask`（此时 `mHomeTask!=null`，`setRunningTaskHidden(false)` 被 Fallback 强制成 `true`，home 仍隐藏），再清 `mHomeTask` 并二次 `setRunningTaskHidden(false)`（此时 `getRunningTaskView()` 为 null 仅 no-op）。但 `mHomeTask` 一旦为 null，后续 `applyAttachAlpha/resetTaskVisuals` 会把 home alpha 拉回 1 而露头。故**`SETTLING` 期间暂缓 `setCurrentTask(-1)`（Hook 3b），让 `mHomeTask` 全程非空**，Fallback 的 `setRunningTaskHidden` 强制为真自然维持附着 alpha=0；Hook 3a 双保险。移除后由 `finishSettling` 补调。

对 `Fallback`、`RecentsView`（含 `onGestureAnimationStart`/`setRunningTaskHidden*`/`applyAttachAlpha`/`setTasksTitleHidden`/`setSnapshotViewVisible`）及 `TaskView`（`onRecycle`/`setThumbnailVisibility`/`setAttachAlpha`/`setTitleHidden`/`setTitleAlpha`）做 `Deopt.methods`，防 ART 内联。

默认桌面识别（多信号、防字段失效）：`TaskInfo.taskId==mHomeTask.key.id`；`getActivityType()/topActivityType` 或 `configuration.windowConfiguration.activityType==2`；`baseIntent` 为 `ACTION_MAIN+CATEGORY_HOME`；组件/realActivity/topActivity 等于动态解析默认 HOME（`resolveActivity`，2s TTL，忽略 `ResolverActivity`）。仅组内全部为默认桌面才排除。

## Alternatives considered

- 改 `isGoingUp`：叠加 ZTE `snapToPage(1)` 变 +2 页过冲，150ms 清平移闪回，否决（本次改造动因）。
- 「手势起手即阻断 stub」：丢失隐藏占位，手指跟踪最新任务、松手跳变，否决。
- 依赖原生 `onEnd` 清理：其只在 `isGoingUp=true` 时执行，而 Fallback 传 `false`，正是残留根因；故改为 `onPageEndTransition` 自建同帧重锚。
- 只 `removeViewInLayout` 不重算 `mPageScrolls`：页码错位闪烁；必须 `updateScrollSynchronously`+`setCurrentPage` 同帧完成。

## Consequences

- 仅覆盖 fallback 最近任务（第三方桌面场景）；组件非默认 HOME 不触发。
- 反射句柄按类缓存；目标缺失时 `HookLog.w` 一次并安全降级，不影响桌面运行。
- 状态表按视图弱引用；`SETTLING` 由 `onPageEndTransition` 或 `onGestureAnimationEnd` 收口，异常路径由 `reset` 清理；`pendingPlan` 仅 `SETTLING` 暂存、`IDLE` 重放。
