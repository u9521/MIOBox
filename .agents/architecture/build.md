# 构建、验证与环境

Covers: build.gradle.kts, app/build.gradle.kts, config/build.gradle.kts, hook/build.gradle.kts, settings.gradle.kts, gradle/, gradle.properties, app/src/main/res/, app/src/main/AndroidManifest.xml, app/src/main/keepRules/rules.keep, .github/workflows/

## 验证分层

| 层          | 命令                                                                                                        | 触发条件                                                              |
|:------------|:------------------------------------------------------------------------------------------------------------|:----------------------------------------------------------------------|
| 框架闸门    | `node .agents/gates/verify-all.mjs`                                                                         | 每次改动必跑（含边界、双语键对等与预算）                              |
| 构建与 Lint | WSL+`/mnt/*`：`cmd.exe /c gradlew.bat :app:assembleDebug :app:lintDebug`；原生：`./gradlew ... --no-daemon` | 改动 Kotlin、资源或 Gradle 配置（按需加 `:config:lint`/`:hook:lint`） |
| UI 真机验证 | 可选（详见 `.agents/skills/verify-ui-on-device/SKILL.md`）                                                  | 仅用户要求或重大 UI/主题/overlay/导航改动                             |

`lint { abortOnError = true }` 已开启。无单元、仪器与截图测试（不要跑 `connectedDebugAndroidTest`），无 `@Preview`；AVD 无法验证 Xposed Hook。IDE MCP 仅作可选加速，除非用户明确指定否则不强求。

## 构建环境与 Gradle 规范

- **环境探测优先**（见 `.agents/skills/build-project/SKILL.md`）：WSL 下位于 `/mnt/*`（9p）禁止直接跑 `./gradlew` 增量编（易锁 `fileHashes.lock` 且增量缓存易漏编），统一通过 `cmd.exe /c gradlew.bat` 调用 Windows 侧守护进程；原生 Linux/macOS 必加 `--no-daemon`。
- `local.properties` 由本机生成，禁止修改或提交。
- 工具链：`compileSdk = 37`（minor `1`）、`minSdk = 32`、`targetSdk = 37`、Java 21；AGP 9.5.2 + Gradle 9.9.0（wrapper 带 `distributionSha256Sum`）；版本集中于 `gradle/libs.versions.toml`。
- **配置缓存已开启**（`org.gradle.configuration-cache=true`）：构建脚本禁止在配置阶段直接读文件，应使用 `providers.fileContents(...).asText.orElse("")`。
- `settings.gradle.kts` 设了 `FAIL_ON_PROJECT_REPOS`，子模块禁写 `repositories { }`；`google()` 已按组过滤。

## 清单、资源、签名与 R8

- [`AndroidManifest.xml`](../../app/src/main/AndroidManifest.xml) 含 `MIOBoxApp`、`MainActivity`（`launchMode="singleTop"`、无 `BROWSABLE` 的 `miobox://` 深链）与目标作用域 `<queries>`。
- 字符串须同步维护 `values/strings.xml` 与 `values-zh-rCN/strings.xml`（`verify-strings-parity.mjs` 守护）；删组件时同步清理专用键。
- `app/build.gradle.kts` 仅打 64 位 ABI 分包（`x86_64` 与 arm64，禁产 universal APK）。
- **版本与命名**：`versionCode` 为 `commit count`（从 1 递增，禁止浅克隆，CI 已设 `fetch-depth: 0`），`versionName` 取 `git describe --tags --always`；Release 产物命名 `MIOBox_<versionName>_<versionCode>[_debugkey]-<abi>.apk`。
- **签名可选**：`keystore/sign.properties` 与 `keystoreFile` 存在时签正式包，缺失回退 debug key 并附加 `_debugkey`；密码优先读 `keystorePassword`/`keyAlias`/`keyPassword` 环境变量。`keystore/.gitignore` 仅放行 `example-sign.properties`，真实签名材料与 `device-extract/` 快照（`device-extract/.gitignore`）严禁提交。
- **GitHub CI**：[build.yml](../../.github/workflows/build.yml) 于 `master`/`dev` push、`workflow_dispatch` 与 `workflow_call` 跑闸门、三模块 `lintDebug` 与 `assembleRelease`（Secrets `KEYSTORE`/`KEYSTORE_PASSWORD`/`KEY_ALIAS`/`KEY_PASSWORD`）；[release.yml](../../.github/workflows/release.yml) 仅 `v*` tag 触发，禁止 `_debugkey` 并生成含 `arm64-v8a` APK 与 SHA-256 的 Draft Release。
- **Release R8**：`optimization { enable = true }`（无 `packageScope`）。[`rules.keep`](../../app/src/main/keepRules/rules.keep) 仅用 `-keepnames class u9521.mioBox.** { *; }` 与 `-keepattributes SourceFile,LineNumberTable` 保堆栈可读、不阻死代码收缩， **不要改成 `-keep`**；`app/build.gradle.kts` 另声明 `compileOnly(libs.libxposed.api)` 供 R8 解析官方 `XposedModule` keep 规则。
- **格式与行尾**：以 `.editorconfig`（4 空格、行宽 120、禁星号导入）和 `.gitattributes`（文本 LF，`gradlew.bat` 为 CRLF）为准；Android Studio 需开启 `Enable EditorConfig support`。
