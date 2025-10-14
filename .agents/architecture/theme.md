# 主题、设置与图标

Covers: app/src/main/java/u9521/mioBox/ui/theme/, app/src/main/java/u9521/mioBox/ui/icons/, app/src/main/java/u9521/mioBox/data/, tools/icons.toml, tools/fetch_material_icons.py

## 单一主题与响应式设置仓库

- `data/` 是 Layer 1：纯 Kotlin + Coroutines + `SharedPreferences`， **禁止 import `androidx.compose.*` 与 `u9521.mioBox.ui.*`**。
- [`UiSettings`](../../app/src/main/java/u9521/mioBox/data/UiSettings.kt) 是 6 字段不可变快照，`ColorMode` 只有 `SYSTEM` / `LIGHT` / `DARK` / `DARK_AMOLED` 四值；禁止再加只写不读的字段。
- [`SettingsRepository`](../../app/src/main/java/u9521/mioBox/data/repository/SettingsRepository.kt) 暴露 `settings: StateFlow<UiSettings>` 与原子 `update(transform)`，仅落盘变化键；不要引入版本号或手动重读机制。
- [`BreezeTheme`](../../app/src/main/java/u9521/mioBox/ui/theme/BreezeTheme.kt) 是唯一主题入口，直接消费 `UiSettings`，并在 `LaunchedEffect(darkTheme)` 设置系统栏图标对比度。
- `LocalEnableBlur` 由 `BreezeShell` 下发，是顶栏、底栏、overlay 与 `BreezeScaffold` 模糊的唯一开关。
- 新增全局设置项须同步三处：`UiSettings` 字段、`SettingsRepositoryImpl` 读写键、设置页（`ColorPaletteEntry` / `ColorPaletteScreenBreeze`）。

## 主题、尺寸与开屏

- `ui/theme/` 禁止 import `ui.component`、`ui.nav`、`ui.screen`（Layer 2 边界）。
- 窗口档位由 [`WindowSize.kt`](../../app/src/main/java/u9521/mioBox/ui/util/WindowSize.kt) 按 **物理屏幕密度**换算，避免 `pageScale` 缩放 `LocalDensity` 后误判为侧栏；分段列表动效常量在 `ui/component/breeze/list/SegmentedMotion.kt`（Layer 3）。
- **启动图标与开屏共用真源**：`drawable/ic_logo_vector.xml` 为唯一几何源；开屏拆为四条命名 `<path>`（pivot 取包围盒中心），圆盘 `ic_splash_plate`（`system_accent1_200`）高于桌面底板（`system_accent1_100`，夜间单独在 `values-night`）。
- 开屏窗口底色跟随 `surfaceContainer`（日 `system_neutral1_50`、夜 `system_neutral1_900`）；时间轴前段内置保持段不用 `startDelay`，`MainActivity` 保底停留 1800ms；勿留 `windowSplashScreenAnimationDuration`。关于页借 `animation-graphics` 的 `AnimatedImageVector` 点击重播。

## 图标生成规范

`ui/icons/` 图标与 `MaterialSymbols.kt` 由 `tools/fetch_material_icons.py` 按 `tools/icons.toml` 生成：

- 禁止手写图标或引入 `material-icons-extended`（`MaterialSymbols.kt` 每次全量覆盖，移除清单的图标会被 `--prune` 删除）。
- `tools/icons.toml` 的 `[defaults]` 必须与 `MaterialSymbol.kt` 的 `SymbolStyle.FilledRounded` 一致。
- 新增图标三步：写 `tools/icons.toml` → 跑 `python3 tools/fetch_material_icons.py` → 手动登记到 [`IconCatalog.kt`](../../app/src/main/java/u9521/mioBox/ui/icons/IconCatalog.kt)（`BreezeIconGroups`）。详见 `.agents/skills/material-symbols-icons/SKILL.md`。
