# Agent Note: 应用抽屉添加 AOSP 风格背景蒙层（AddDrawerScrim）

Status: implemented

## Problem

RedMagicOS 11（API 36）开启 `sysui_water_drop`（`p146y1.Q.v() == true`）后，`ShelfScrimView` 构造将 `mEndScrim` 硬编码为 `0` 并误判 `mIsScrimDark = true`；`BaseDepthController.mMaxBlurRadius` 因 `C1548y0.b()` 未命中回退 `200px`；抽屉图标、搜索栏、索引条、标题、空提示、工作暂停卡片及系统栏反色（`p146y1.Q#U`）均读取壁纸前景色 `Launcher.getForeColor()`。此外： (1) 打断退出动画经 `goToTargetState(ALL_APPS, animated=false)` 回退后 `mFromState` 残留 `NORMAL`，再次下拉时 `onAnimationStart` 将 `cur` 与 `animPair` 设为 `NORMAL` 导致首帧丢失 Scrim； (2) 原生 `drawBackground` 在 `mProgress <= 0` 时平涂全屏并将 `mShelfTop` 顶进 `-mRadius`； (3) `surface_effect_0/1_color` 原 0.50/0.54 alpha 叠外层过浓发灰/偏粉，且列表滚动后 `ActivityAllAppsContainerView#z0(MotionEvent)` 仅放行内层搜索框胶囊导致头部留白与搜索栏周边无法下拉退出。

## Decision

- 在 `Keys.Launcher` 新增 `addDrawerScrim`（`LauncherHook` 注册 `AddDrawerScrim`），采用 `ReloadPolicy.RESTART_HOST` / `ApplyEffect.RestartScope` 避免缓存条目残色。
- **状态隔离（联合稳定态）**：通过 DexKit 定位 `AllAppsState`（`p045h2.a`）、`StateManager` 当前态（`C()`）、目标态（`E()`）及稳定态（`x()`，经 `QuickstepLauncher#logAppLaunch` 定位 `mCurrentStableState`），联合 `animPair.second` 与 `appsView.visibility` 判定抽屉态：只要 `cur` / `target` / `stable` 任一为 `AllAppsState` 且非排他状态即持续激活，直至 `onStateTransitionEnd(NORMAL)` 完成。
- **双层圆角磨砂与关模糊半透明回退**：竖屏拦截 `ShelfScrimView#onDraw` 自行绘制两层：模糊开启时外层全屏压暗统一用 `0x4D000000`（30% 黑），上层提取 `surface_effect_0_color` / `surface_effect_1_color` RGB（兜底 `system_accent1_800/100` 与 `0xFF141414` / `0xFFFAF8FA`），按深色 `56 / 118`、浅色 `46 / 97` alpha 合成；关模糊回退采用「均衡档」半透明透底——外层统一用 `0x59000000`（35% 黑），上层基于 `materialColorSurfaceDim` / `allAppsScrimColor` / `system_surface_dim_*` 按深色 alpha `204`（80%，叠加总不透明度 `87.0%`）、浅色 `209`（82%，叠加总不透明度 `88.3%`）绘制，`isFullyOpaque()` 改为判定 `isBackgroundFullyOpaque()`（当前开/关模糊均返回 `false`，避免系统裁掉底层壁纸出黑底）；卡片停靠 `topInset` 下缘并沿 `restingTop + shiftRange * progress` 升降，居中绘制 `32dp×4dp` 把手，`AllAppsMenuBarLayout#setInsets` 竖屏增加 `18dp` 上边距。
- **模糊半径、系统栏反色与头部拖拽热区**：Hook `BaseDepthController` 对齐 `dimen/max_depth_blur_radius_enhanced`（兜底 `34dp`）；`shouldUseLightSysUiIcons()` 在外层压暗为半透明（`Color.alpha(outer) < 255`，含开模糊 `30%` 黑与关模糊 `35%` 黑）时深/浅色模式均使用 `SYSUI_LIGHT_ICONS`（白色图标），仅当未来外层全不透明时按外层亮度切换；`isScrimDark()` 仍按上层卡片亮度判定抽屉前景对比度；通过反射定位 `ActivityAllAppsContainerView#z0(MotionEvent)`（排除 `onInterceptTouchEvent` / `onTouchEvent` 的唯一公开 `MotionEvent -> boolean` 方法），在保护 `fast_scroller` / `scroll_letter_layout` 的前提下将 `y <= headerBottom`（覆盖状态栏、把手留白、`search_container_all_apps` 及可见 `tabs`）放行用于下拉退出。
- `com.zte.mifavor.launcher` DexKit 表 `schemaVersion = 5`。
- **模块化拆分**：`AddDrawerScrim.kt` 保留在 `launcher` 包内作为插件与 Hook 注册入口；句柄解析、调色盘/模糊计算、Scrim 绘制与状态判断、前景对比度与头部热区分别拆入 `launcher.drawerscrim` 子包的 4 个 `internal` 类（`DrawerScrimHandles`、`DrawerScrimPalette`、`DrawerScrimRenderer`、`DrawerForegroundStyler`），`findField`、`findMethod`、`MemberAccessor`、`findMemberAccessor` 抽至 `HookHelpers.kt`。

## Alternatives considered

- 全局 Hook `Launcher.getForeColor()`：会破坏桌面与 Hotseat 图标跟随壁纸的效果，予以否决。
- 直接按原生 0.50/0.54 alpha 合成 `surface_effect_0/1_color`：实机叠加全屏压暗后总不透明度偏高且暖/棕偏色明显，改为提取 RGB 并降 alpha 合成以贴近参考图通透度。

## Consequences

- 共新增 12 项 `com.zte.mifavor.launcher` DexKit 查询（`schemaVersion = 5`），模块更新后需重新生成反混淆表方可启用本特性。
- `AllAppsMenuBarLayout#setInsets` 竖屏额外 `18dp` 上边距与 `z0(MotionEvent)` 头部热区均按当前布局 `search_container_all_apps` / `tabs` / `fast_scroller` / `scroll_letter_layout` 定位，若 OEM 改版容器布局需同步核对。
