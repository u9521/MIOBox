# AGENTS.md

Agent 入口索引：只列基础状态与文档指针，不重复规则正文。`AGENTS.md` 与 `.agents/` 可整体剥离。

## 项目定位

Redmagic OS 模块控制台（LSPosed 模块）：由 `:config`（共享配置键与反混淆契约）、`:hook`（libxposed API 102 运行时与插件）与 `:app`（Breeze 五层 Compose UI、DexKit 扫描与诊断）构成。

## 目录导航

| 路径 | 内容 | 改动前先读 |
|:-----|:-----|:-----------|

<!-- repo:begin -->
| `ui/BreezeApp.kt`、`ui/BreezeShell.kt`、`ui/nav/`、`ui/animation/` | 组合根、皮肤外壳、路由、分栏、深链、转场 | [导航与分栏](.agents/architecture/navigation.md) |
| `ui/component/breeze/{overlay,dialog,sheet,bar}/` | 共享全屏 overlay、对话框、弹层、顶栏 | [弹窗与 overlay](.agents/architecture/overlay.md) |
| `ui/screen/`、`ui/component/{breeze,common}/`、`ui/config/` | 页面（Home/ScopeList/Scope/SubPage/Settings/Playground）、组件与配置渲染 | [页面与组件](.agents/architecture/screens.md) |
| `ui/theme/`、`ui/icons/`、`data/`、`tools/` | 主题、响应式设置仓库、生成图标包 | [主题与图标](.agents/architecture/theme.md) |
| `config/`（`:config` 与 `:app/config/`）、`hook/`、`foundation/dexkit/` | 强类型 `PrefKey`、DSL/存储、libxposed 插件与 DexKit 协议 | [Hook 与反混淆](.agents/architecture/hooks.md) |
| `foundation/system/`、`res/`、`*.gradle.kts`、`gradle/`、`keystore/` | 系统诊断、资源、构建配置、签名与 R8 | [构建与验证](.agents/architecture/build.md) |
| `device-extract/`、`docs/` | 本地脱敏快照、用户/兼容性/开发文档 | `device-extract/TARGETS.md`、`docs/dev/README.md` |
<!-- repo:end -->
| `.agents/skills/` | 按场景调用的操作步骤 | 各 `SKILL.md` |
| `.agents/notes/` | 横向决策记录 | [治理契约](.agents/notes/README.md) |

`:app` 源码省略前缀 `app/src/main/java/u9521/mioBox/`。

## 命令矩阵

| 目的 | 命令 |
|:-----|:-----|

<!-- repo:begin -->
| 框架闸门 | `node .agents/gates/verify-all.mjs` |
| 构建 / Lint（WSL+`/mnt/*`） | `cmd.exe /c gradlew.bat :app:assembleDebug :app:lintDebug` |
| 构建 / Lint（原生） | `./gradlew :app:assembleDebug :app:lintDebug --no-daemon` |
| 生成图标 | `python3 tools/fetch_material_icons.py` |
<!-- repo:end -->

<!-- repo:begin -->
无单元、仪器与截图测试（不要跑 `connectedDebugAndroidTest`）。IDE MCP 与 `verify-ui-on-device`（AVD 无法验 Hook）均为可选项，除非用户明确指定否则不强求。
<!-- repo:end -->

## 参考入口

- 模块约束 → `.agents/architecture/`
- 决策记录 → `.agents/notes/`
- 操作技能 → `.agents/skills/`
- 闸门与预算 → `.agents/gates/config.mjs`
- 项目文档 → `docs/`、`README.md`

## 三条纪律

- 改动前按导航表读对应架构文档；`docs/` 已有说明不在框架内重复；提交信息用英文祈使单行（不加 `feat:`/`fix:` 前缀）。
- 非平凡的架构、契约或缺陷修复，在同一变更中新增或更新 `.agents/notes/`。
- 结束前运行 `node .agents/gates/verify-all.mjs` 并确保全绿且无预算告警。

未经显式同意不得修改（需先给出文件、diff 与理由）：`gradle/**`、`*.gradle.kts`、`gradle.properties`、`AndroidManifest.xml`、`.gitignore`、`keystore/**`、`hook/src/main/resources/META-INF/xposed/**`。永不触碰 `local.properties`。
