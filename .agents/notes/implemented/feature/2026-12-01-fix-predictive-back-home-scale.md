# Agent Note: 修复预测返回到桌面后桌面布局保持缩小

Status: implemented

## Problem

RedMagicOS 11（API 36）启用预测返回缩放预览后，`com.android.quickstep.LauncherBackAnimationController#tryStartBackAnimation` 会把 `Workspace` 与 `Hotseat` 缩放至 `0.85f`，并将 `BaseDepthController.stateDepth` 置为 `1.0f`。松手提交返回时，`startTransition` 仅向 `QuickstepTransitionManager`（混淆类 `C0980r5#U`）传入关闭目标 `mBackTarget`，导致条件短路跳过 `WorkspaceRevealAnim`，`finishAnimation` 也不复位缩放，桌面因此长期停留在 `0.85f`。

## Decision

- 在 `Keys.Launcher` 新增 `fixPredictiveBackHomeScale`（`LauncherHook` 下独立插件 `FixPredictiveBackHomeScale`，`ReloadPolicy.HOT`），不新增 DexKit 查询。
- Deopt `LauncherBackAnimationController` 及其内部类 `OnBackInvokedCallbackStub`、`RemoteAnimationRunnerStub`，使用 `WeakHashMap<Any, Animator>` 绑定 controller 生命周期管理恢复动画。
- `tryStartBackAnimation` 前取消进行中的恢复动画（带取消标记，严禁写回 `1.0f`）；`startTransition` 若原本 `mBackInProgress == true` 且当前未处于其他显隐动画（`workspace.alpha >= 0.5f`）但缩放仍小于 `1.0f`，启动 350ms 平滑 `ValueAnimator`（`PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f)`）插值恢复 `setLauncherScale(v)` 至 `1.0f`，并结构反射 `BaseDepthController.stateDepth`（`MULTI_PROPERTY_VALUE` 或唯一 `() -> float` / `(float) -> void` 方法）同步插值回 `0.0f`，解析失败时安全降级仅恢复缩放。
- `startTransition` 期间标记 `inStartTransition` 防止同步触发的 `finishAnimation` 提前硬切；`onCancelFinished`、`finishAnimation` 与 `RemoteAnimationRunnerStub#onAnimationCancelled` 在空闲且仍缩小时兜底复位至 `1.0f`。

## Alternatives considered

- 强行触发 `WorkspaceRevealAnim`：ZTE 魔改的 `AppOCAnimHelper#v0` 首帧会将桌面 `alpha` 置 `0` 导致黑闪，且起始缩放写死 `0.9f` 并修改 pivot。
- 复用 DexKit 定位 `QuickstepTransitionManager#U` 改写短路分支：耦合混淆方法且仍受 OEM 动画助理解构影响，维护成本更高。

## Consequences

- 零闪屏与零 DexKit 查询开销；`LauncherBackAnimationController` 及 `BaseDepthController.stateDepth` 均依赖 AOSP 未混淆签名，若后续大版本重命名需补充结构回退或 DexKit 兜底。
