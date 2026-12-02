# 开发与构建指南

本文档面向参与 MIOBox 开发、适配与维护的贡献者，涵盖三模块架构、本地构建、签名与 CI、图标生成及设计文档索引。

## 三模块架构

仓库在 [settings.gradle.kts](../../settings.gradle.kts) 中拆分为三个 Gradle 模块：

- **`:config`**：共享配置键与反混淆表契约层。定义强类型键 [`PrefKey`](../../config/src/main/java/u9521/mioBox/config/model/PrefKey.kt)、[`Keys`](../../config/src/main/java/u9521/mioBox/config/model/Keys.kt)、远程偏好组 [`PrefsGroups`](../../config/src/main/java/u9521/mioBox/config/PrefsGroups.kt)、反混淆表模型与校验 [`DexTable`](../../config/src/main/java/u9521/mioBox/config/deobfuscation/DexTable.kt)（含 `DexPackageSpec`）/ [`DexCrc`](../../config/src/main/java/u9521/mioBox/config/deobfuscation/DexCrc.kt)，以及注入进程内使用的双语文案 [`HookStrings`](../../config/src/main/java/u9521/mioBox/config/i18n/HookStrings.kt)。
- **`:hook`**：运行在宿主进程内的 libxposed API 102 模块，同时内聚纯 Kotlin 反混淆查询（`hook/dex/` 与各包 `*DexQueries.kt`，由 [`DexQueryRegistry`](../../hook/src/main/java/u9521/mioBox/hook/dex/DexQueryRegistry.kt) 汇总）。入口 [`MIOBoxModule`](../../hook/src/main/java/u9521/mioBox/hook/MIOBoxModule.kt) 按 [`HookRegistry`](../../hook/src/main/java/u9521/mioBox/hook/base/HookRegistry.kt) 装配各作用域插件，经 [`ProcessRuntime`](../../hook/src/main/java/u9521/mioBox/hook/base/ProcessRuntime.kt) 管理热重载与重启策略，并用纯 JVM 描述符 [`DexResolve`](../../hook/src/main/java/u9521/mioBox/hook/base/DexResolve.kt) 解析目标类与方法。
- **`:app`**：配置应用与诊断前端。入口 [`MIOBoxApp`](../../app/src/main/java/u9521/mioBox/MIOBoxApp.kt) 持有设置仓库、[`ConfigStore`](../../app/src/main/java/u9521/mioBox/config/store/ConfigStore.kt) / [`ConfigTree`](../../app/src/main/java/u9521/mioBox/config/tree/ConfigTree.kt) 与 [`LspServiceManager`](../../app/src/main/java/u9521/mioBox/foundation/system/LspServiceManager.kt)；负责 DexKit 离线扫描（[`DexKitRepository`](../../app/src/main/java/u9521/mioBox/foundation/dexkit/DexKitRepository.kt)）、JSON 配置备份/恢复，以及 Breeze UI 展示。

模块默认静态作用域声明于 [scope.list](../../hook/src/main/resources/META-INF/xposed/scope.list)，UI 目录注册于 [ScopeRegistry.kt](../../app/src/main/java/u9521/mioBox/config/scopes/ScopeRegistry.kt)。

## 本地构建与 Lint

- **目标运行基线**：仅面向 **RedMagic OS 11 / MyOS（Android 16）** 适配与维护，**不再支持 RedMagic OS 9 / Android 14**（`minSdk = 32` 仅用于安装预览界面）。
- **前置要求**：本地构建需 JDK 21、Android SDK 37.1（Build-Tools 37.0.0）与完整 Git 克隆（`fetch-depth: 0`，用于按提交计数计算 `versionCode`）。
- **WSL（仓库位于 `/mnt/*` 下）**：直接通过 Windows 侧 `gradlew.bat` 构建，避免跨文件系统增量缓存或文件锁冲突：

```bash
cmd.exe /c gradlew.bat :app:assembleDebug :app:lintDebug
```

- **原生 Linux / macOS / Windows**：

```bash
./gradlew :app:assembleDebug :app:lintDebug :config:lintDebug :hook:lintDebug --no-daemon
```

## 版本派生、签名与 CI

- **动态版本**：`versionCode`（Git 提交计数，从 `1` 递增）与 `versionName`（`git describe --tags --always`）由完整 Git 历史派生（浅克隆会主动失败，CI 需使用 `fetch-depth: 0`）。
- **Release 签名（可选）**：Release 产物命名为 `MIOBox_<versionName>_<versionCode>[_debugkey]-<abi>.apk`。复制 [keystore/example-sign.properties](../../keystore/example-sign.properties) 为 `keystore/sign.properties` 并填入签名信息（或提供同名环境变量）；未配置时自动回退至 debug key 并附加 `_debugkey` 标记。
- **GitHub Actions**：
    - [build.yml](../../.github/workflows/build.yml)：在推送 `master` / `dev`、手动触发（`workflow_dispatch`）或由 `release.yml` 通过 `workflow_call` 调用时执行 Lint 与 Release 构建并上传产物。
    - [release.yml](../../.github/workflows/release.yml)：在推送 `v*` tag 时创建含 `arm64-v8a` APK 与 SHA-256 校验和的 Draft Release（需配置 `KEYSTORE`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD` Secrets）。

## 图标生成

Material Symbols 图标由 `tools/fetch_material_icons.py` 从 `tools/icons.toml` 生成至 [`MaterialSymbols`](../../app/src/main/java/u9521/mioBox/ui/icons/MaterialSymbols.kt)，请勿手写图标矢量路径或引入 `material-icons-extended`。

## 架构与设计文档

- [ui.md](ui.md) — 主题、页面骨架、Entry/Breeze 分层、组件与分段列表约定
- [navigation.md](navigation.md) — 单一 back stack、Pager 同步、列表/详情分栏与 `miobox://` 深链
- [overlay.md](overlay.md) — 共享全屏 overlay 窗口、`OverlayBackdrop` 与 Haze 2.x 约束
- [config.md](config.md) — 强类型配置系统、`ConfigStore` 热插拔、DSL、HelpSheet 与备份恢复
- [hooks.md](hooks.md) — `MIOBoxModule`、插件生命周期、远程数据源与 DexKit 反混淆契约
