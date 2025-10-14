# Hook 与反混淆

Covers: hook/, config/, app/src/main/java/u9521/mioBox/foundation/dexkit/

机制与规范详见 [`docs/dev/hooks.md`](../../docs/dev/hooks.md) 与 [`docs/dev/config.md`](../../docs/dev/config.md)，离线逆向清单见 [`device-extract/TARGETS.md`](../../device-extract/TARGETS.md)，本页仅列改动硬约束。

## 模块边界

- **`:config`（library）**：[`PrefKey`](../../config/src/main/java/u9521/mioBox/config/model/PrefKey.kt) + [`Keys`](../../config/src/main/java/u9521/mioBox/config/model/Keys.kt)（`BoolKey`/`IntKey`/`LongKey`/`FloatKey`/`StringKey`/`StringSetKey` 作为 `key + type + default` 单一真源，`PropertyDelegateProvider` 派生蛇形键名）、`PrefsGroups`、`deobfuscation/`（`DexScopes` 按包定义 `DexPackageSpec(packageName, schemaVersion, queryIds)`；`DexTable` 含 `FORMAT_VERSION = 1`、`QueryKind`、`descriptors: List<String>` 与 `validate()`；`DexCrc` / `DexQueries` / `DexFeatureKeys`）、`HookStrings`（仅宿主 Toast）。
- **`:hook`（library）**：仅用 `libs.dexkit` 纯 JVM 包装类（`DexClass`/`DexMethod`/`DexField`）， **严禁加载 `libdexkit.so` 或调用 `DexKitBridge`**：
    - [`MIOBoxModule`](../../hook/src/main/java/u9521/mioBox/hook/MIOBoxModule.kt)（`XposedModule` 入口；表失效弹单次 Toast）与 `META-INF/xposed/{module.prop,java_init.list,scope.list}`
    - `hook/kernel/`（`Disposer` / `FeatureContext` / `EffectScope` / [`ConfigSnapshot`](../../hook/src/main/java/u9521/mioBox/hook/kernel/ConfigContract.kt) / `KeyedConfigSpec` / `ReadOnlySignal` / [`FeaturePlugin`](../../hook/src/main/java/u9521/mioBox/hook/kernel/FeatureContract.kt) / `ReloadPolicy`）
    - `hook/datasource/`（[`RemotePrefsDataSource`](../../hook/src/main/java/u9521/mioBox/hook/datasource/RemotePrefsDataSource.kt) 与 [`RemoteDexTableDataSource`](../../hook/src/main/java/u9521/mioBox/hook/datasource/RemoteDexTableDataSource.kt)：均用 250ms 防抖监听）
    - `hook/ext/`（`HookExt.kt` / `DexExt.kt`）与 `hook/base/`（`AppHook` / `HookContext` / [`ProcessRuntime`](../../hook/src/main/java/u9521/mioBox/hook/base/ProcessRuntime.kt) / `HostToast` / `HookRegistry` / `HookHelpers` / `FieldRestorer` / `Deopt` / [`DexResolve`](../../hook/src/main/java/u9521/mioBox/hook/base/DexResolve.kt) / [`HookLog`](../../hook/src/main/java/u9521/mioBox/hook/base/HookLog.kt)）
    - `hook/components/<target>/`（每包一个 `XxxHook` 聚合器 + 一特性一 `FeaturePlugin`）
- **`:app`**：前端配置树/存储（`config/`）、[`DexGenerator`](../../app/src/main/java/u9521/mioBox/foundation/dexkit/DexGenerator.kt) / [`DexKitRepository`](../../app/src/main/java/u9521/mioBox/foundation/dexkit/DexKitRepository.kt) 与 `DexStatusMarkdown`。

## 关键约束

- **单一默认值**：`ConfigSnapshot[key]` 与 `ConfigNode.Field.sources` 编译期直读 `PrefKey.default`，禁止调用方传覆写默认值；纯 UI 容器（`category`/`subPage`/`info`）用纯 `String` ID。
- **Fail-closed 反混淆**：`RemoteDexTableDataSource` 校验 `FORMAT_VERSION`、包名、`schemaVersion`、`queryIds` 与 `DexCrc`，任一不符拒载返回 `null` + 单次 Toast；`DexResolve` 用三级 ClassLoader 回退反射重建。
- **生命周期与热应用**：所有 Hook 与副作用必须经 `FeatureContext`（`hook*` / `onDispose`）注册以保证幂等 LIFO 清理；`HOT` 随配置/表更新增量挂载或 `needsRemount = false` 推 `ReadOnlySignal`；`RESTART_HOST` 运行期不变更，入 `pendingRestart` 并经 `HostToast` 提示重启。
- **日志边界**：[`HookLog`](../../hook/src/main/java/u9521/mioBox/hook/base/HookLog.kt) 仅留 `d/i/w/e(scope, msg)` 全英文输出，`INFO` 限框架生命周期与 `LogUpdate`，`DEBUG` 由 `BuildConfig.DEBUG || Keys.Android.debugLog` 门控；`HookStrings` 仅限宿主 Toast。
- **离线样本对齐**：新增或适配目标 Hook 前按 [`device-extract/TARGETS.md`](../../device-extract/TARGETS.md) 提取本地快照校验真实签名，不靠猜测改查询。
