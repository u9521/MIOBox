# Agent Note: 修复 AOSP 手势还原下游戏模式 SystemUI 崩溃并恢复防误触与 GameCC 避让

Status: implemented

## Problem

在 RedMagicOS 11（Android 16）开启「还原 AOSP 手势导航」（[`RestoreAospGestureNavigation`](../../../../hook/src/main/java/u9521/mioBox/hook/components/systemui/RestoreAospGestureNavigation.kt)，见 [2026-11-29-restore-aosp-gesture-navigation-a16](../feature/2026-11-29-restore-aosp-gesture-navigation-a16.md)）后，P0 禁用 `FullScreenGestureFeature`（FSGF）令 `onSystemUiReady()` 跳过执行，`mGestureStubBar` 与 `mContext` 保持为 `null`：

1. 进入游戏或切换游戏控制中心时，`GameSpaceController.handleGestureSize()` 调用无 `getMEnabled()` 守卫的 `FSGF.setGameCCEnabled()`，直接解引用 `mGestureStubBar.setGameCCEnabled()` 抛出 `NullPointerException`，触发 SystemUI 约每 2.5s 循环重启；`setStreamGameCCEnabled`、`setBackGestureDisabled`、`onSettingsChanged`、`updateDisplaySize`、`updateBackStub`、`handleModeChange`、`hasCarVirtualDisplay` 同样缺少 `getMEnabled()` 守卫。
2. 禁用 FSGF 一并丢失了游戏模式「侧边单滑返回防误触」与「避让 GameCC 侧滑条顶部触发区」行为。

## Decision

仅面向 Android 16 扩展 [`RestoreAospGestureNavigation`](../../../../hook/src/main/java/u9521/mioBox/hook/components/systemui/RestoreAospGestureNavigation.kt)：

1. **FSGF 未守卫方法兜底拦截与 Deopt**：对 `CLS_FSGF`、`GameSpaceController`（`handleGestureSize`/`handleGameMode`/`start`）与 `EdgeBackGestureHandler#isWithinInsets` 做 `Deopt`；拦截 `setBackGestureDisabled` / `setGameCCEnabled` / `setStreamGameCCEnabled` 同步三个 `@Volatile` 布尔状态并返回 `null`，其余未守卫方法（`onSettingsChanged`、`updateDisplaySize`、`updateBackStub`、`handleModeChange`、`hasCarVirtualDisplay`）返回 `null` / `false`。
2. **初始状态同步与串流监听**：hook `GameSpaceController#start()` 读取一次 `nubia_game_scene == 1` 与 `streamgame_game_scene > 0`，并注册一次 `ContentObserver` 监听 `streamgame_game_scene`；`ctx.onDispose` 复位状态、像素缓存并注销观察者。
3. **恢复单滑防误触（P5）**：`EdgeBackGestureHandlerAdapt#isBackGestureDisabled(long, boolean)` 返回 `!gameSpaceBackDisabled`，放行普通全屏应用同时在游戏防误触激活时禁用单滑返回。
4. **恢复 GameCC 顶部避让（P8）**：Apply 期预缓存 `EdgeBackGestureHandler` 的 `mContext`/`mDisplayId`/`mDisplaySize`/`mSysUiFlags` 字段；hook `isWithinInsets(int, int)`，仅在 `gameCCEnabled || streamGameCCEnabled`、主屏（`mDisplayId == 0`）且未开单手模式（`(mSysUiFlags & 65536L) == 0L`）时，按 `mDisplaySize.x > mDisplaySize.y` 与 `densityDpi` 缓存读取 `dimen/back_gesture_game_margin_top`（兜底 `266dp`/`124dp`），`y < topMarginPx` 返回 `false`。

## Alternatives considered

- **仅修崩溃，不恢复防误触与避让**：可止崩但游戏内极易误触且与 GameCC 顶部侧滑冲突，体验不完整，故合并补全。
- **置空 `Feature.get("FULL_SCREEN_GESTURE")`**：`GameSpaceController.handleGameMode()` 等直接强解引用返回值不判空，会立刻在调用点抛出 NPE，否决。
- **在 AOSP 路径自建「二次滑动 + Toast」防误触**：原厂 FSGF 在 `setBackGestureDisabled(true)` 时即通过 `hideDoubleBackGestureStub()` 完全屏蔽单滑返回；复用原生语义实现简洁且与原厂一致，否决自建状态机。
- **省略 `GameSpaceController#start()` 同步仅依赖 setter 回调**：`startObserving()` 仅读 `nubia_game_scene` 而不调用 `setGameCCEnabled()`，重启 SystemUI 时若已在游戏内会导致初态缺失，故保留 `start()` 同步与 `ContentObserver`。

## Consequences

- 消除游戏模式触发的 SystemUI NPE 重启循环，并在 AOSP 边缘手势路径完整保留游戏防误触与 GameCC 顶部避让。
- 非游戏状态 `isWithinInsets` 通过布尔短路零反射直通；若后续 ROM 新增直接解引用 `mGestureStubBar`/`mContext` 的无守卫 FSGF 方法，需同步加入拦截。
- 2026-12-02 真机 NX769J（`RedMagicOS11.0.8MR6`）验证通过：游戏模式无崩溃，侧边单滑防误触与 GameCC 顶部避让均正常生效。
