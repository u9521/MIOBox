# Agent Note: 修复第三方默认启动器下最近任务壁纸黑屏

Status: implemented

## Problem

第三方启动器设为默认后，系统桌面的 Fallback 最近任务（`com.android.quickstep.RecentsActivity`）壁纸被不透明蒙层盖死。系统桌面正常路径 `OverviewState#y` 返回 `setAlphaComponent(Q.I0(I5.U().Y().a()), Q.e0() ? 51 : 76)`，即保留主题黑/白 RGB、把 alpha 降到 51（开模糊）或 76（关模糊）；而 Fallback 的 `RecentsState#getScrimColor(Context)` 在 `FLAG_SCRIM` 状态直接返回不透明的 `0xFF000000` / `0xFFFFFFFF`，漏掉降透步骤，于是壁纸被遮住。同时 Fallback 路径完全没有复刻系统桌面的窗口背景高斯模糊。

## Decision

- `Keys.Launcher` 新增 `fixThirdPartyRecentsWallpaper`；`LauncherHook` 注册 `FixThirdPartyRecentsWallpaper`；`ReloadPolicy.HOT` + `ApplyEffect.HotReload`（进入最近任务时才动态调用，且 `onDispose` 可彻底清零，切换开关无需重启桌面）。
- **零 DexKit**：目标类/方法均未混淆（`RecentsState#getScrimColor`、`ScrimView#setBackgroundColor`、`RecentsActivity#onStop`），直接用固定类名反射，不新增查询、不改 `LauncherDexQueries.schemaVersion`。
- **Hook A（半透明蒙层）**：拦截 `RecentsState#getScrimColor(Context)`，`original == 0`（`HOME` / `BG_LAUNCHER` / `BACKGROUND_APP` 等非 `FLAG_SCRIM` 态）原样返回 0；否则返回 `(original and 0x00FFFFFF) or ((if (blurActive) 51 else 76) shl 24)`，与 `OverviewState` 数学等价，仅替换 alpha。
- **Hook B（背景模糊）**：拦截 `ScrimView#setBackgroundColor(int)`，严格守卫 `view.javaClass.name == "com.android.launcher3.views.ScrimView"` 且解包 `ContextWrapper` 后的 Activity 为 `com.android.quickstep.RecentsActivity`，确保不波及系统桌面的 `ShelfScrimView`（`extends ScrimView`）。半径：动态读 `integer/max_depth_blur_radius`（读不到或 `<= 0` 兜底 200px）；`!blurActive` 取 0，否则 `progress = (Color.alpha(color) / 51f).coerceIn(0, 1)`，`target = (maxBlurPx * progress).roundToInt()`，使模糊随蒙层淡入同步增强。
- **SurfaceControl 提交**：反射 `View#getViewRootImpl() -> getSurfaceControl()`（校验 null 与 `isValid`），反射 `Transaction#setBackgroundBlurRadius(surface, r)` 与 `setOpaque(surface, false)`；有 `rootSurfaceControl` 时优先 `applyTransactionOnDraw(tx)`（由其接管，绝不 close，避免 use-after-close），在 `applyTransactionOnDraw` 返回 false 或清理/清零路径（无下一帧）改用 `tx.apply()` 并在 `finally` 中 `close()`，避免 native leak。
- **120Hz 热路径**：`maxBlurRadiusPx` 首次解析后缓存复用；`isBlurActive` 采用 500ms TTL 缓存（`SystemClock.uptimeMillis`），并在 Hook A `getScrimColor` 主动刷新，使 Hook B 进出场动画每帧无 Binder IPC / 资源查表，开关在下次进入最近任务时立即生效。
- **边界**：冷启动未 attach / surface 未就绪时把目标半径写入 `WeakHashMap<View, BlurState>`，挂 `OnAttachStateChangeListener` + 一次性 `OnPreDrawListener` 待就绪补发；以 `lastAppliedRadius` + `WeakReference<SurfaceControl>` 去重（surface 更换或旋转会重新应用）；`onViewDetachedFromWindow` 清理监听与状态；已附着视图也注册 `OnAttachStateChangeListener`，attach 补发后 `invalidate()` 触发下一帧提交；Hook `RecentsActivity#onStop` 按 `thisObject` 仅清理对应 Activity 的视图（取不到则全清）归零模糊；`ctx.onDispose` 对所有跟踪视图归零并移除监听。
- **降级**：模糊 `blurActive` 复刻 `DrawerScrimPalette.isBlurActive`（`WindowManager.isCrossWindowBlurEnabled` + `display_gaussian_blur == 0`）并额外检查 `persist.sysui.disableBlur`；任一反射（`getViewRootImpl` / `getSurfaceControl` / `setBackgroundBlurRadius`）抛 `Throwable` 时置 `blurHardwareFailed` 并只记一次 `HookLog.w`，Hook A 随即退回 alpha 76，保证可读且不刷屏。
- Deopt `RecentsState#getScrimColor`、`ScrimView#setBackgroundColor`，以及可能内联调用的 `FallbackRecentsStateController#setProperties`、`FallbackActivityInterface#getOverviewScrimColorForState`、`FallbackWindowInterface#getOverviewScrimColorForState`。

## Alternatives considered

- 给 Fallback 单独渲染一次壁纸或改用不透明背景：偏离系统 `OverviewState` 语义，且无法恢复实时壁纸与模糊景深，否决。
- 全局 Hook `ScrimView#setBackgroundColor`：会污染系统桌面 `ShelfScrimView` 与 Home 的 Scrim，故加双守卫（精确类名 + `RecentsActivity`）后仅处理 Fallback 最近任务。
- 用 `view.setBackgroundBlurRadius` 等公开/自绘 API：底层窗口无对应能力，仍须走 `SurfaceControl.Transaction`，与系统实现一致。

## Consequences

- 单一 `com.zte.mifavor.launcher` 作用域、零 DexKit，模块更新后无需重新生成反混淆表即可启用。
- 模糊依赖 `SurfaceControl` 隐藏 API 与 `max_depth_blur_radius` 资源；若 OEM 改版隐藏签名或资源名，插件会静默降级为 alpha 76（壁纸仍可见，仅无模糊），需按新 ROM 复核反射签名。
- `RecentsActivity#onStop` 归零依赖该生命周期方法仍在自身声明；若迁移到父类需同步核对。
