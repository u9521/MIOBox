# Hook 与反混淆

Covers: hook/, config/, app/src/main/java/u9521/mioBox/foundation/dexkit/

机制与规范详见 [`docs/dev/hooks.md`](../../docs/dev/hooks.md) 与 [`docs/dev/config.md`](../../docs/dev/config.md)，离线逆向清单见 [`device-extract/TARGETS.md`](../../device-extract/TARGETS.md)，本页仅列改动硬约束。

## 模块边界

- **`:config`（library）**：[`PrefKey`](../../config/src/main/java/u9521/mioBox/config/model/PrefKey.kt) + [`Keys`](../../config/src/main/java/u9521/mioBox/config/model/Keys.kt)（`BoolKey`/`IntKey`/`LongKey`/`FloatKey`/`StringKey`/`StringSetKey` 单一真源，`PropertyDelegateProvider` 派生蛇形键名）、`PrefsGroups`、`deobfuscation/`（仅保留 [`DexTable`](../../config/src/main/java/u9521/mioBox/config/deobfuscation/DexTable.kt) 含 `DexPackageSpec` / `FORMAT_VERSION = 1` / `QueryKind` / `validate()`，与 [`DexCrc`](../../config/src/main/java/u9521/mioBox/config/deobfuscation/DexCrc.kt)）、`HookStrings`（仅宿主 Toast）。
- **`:hook`（library）**：双向静态隔离， **全模块严禁 `System.loadLibrary("dexkit")` 或 `DexKitBridge.create`**：
    - `hook/dex/`（[`DexQuery`](../../hook/src/main/java/u9521/mioBox/hook/dex/DexQuery.kt) / [`ScopeDexQuerySet`](../../hook/src/main/java/u9521/mioBox/hook/dex/ScopeDexQuerySet.kt) / [`DexQueryRegistry`](../../hook/src/main/java/u9521/mioBox/hook/dex/DexQueryRegistry.kt)）与 `components/<target>/**/*DexQueries.kt`：纯 Kotlin + `org.luckypray.dexkit.*` 查询文件（顶级 `DexQuery` / `DexAnchor` 属性委托），可用 `DexKitBridge` 查询 DSL， **严禁导入 `io.github.libxposed.*` 及 `:hook` 运行时类（`kernel`/`base`/`ext`/`datasource`/`MIOBoxModule`）**。
    - 运行时与插件（非查询文件）：仅用 `org.luckypray.dexkit.wrap.*` 纯 JVM 包装类（`DexClass`/`DexMethod`/`DexField`）， **严禁引用 `DexKitBridge`**。
    - [`MIOBoxModule`](../../hook/src/main/java/u9521/mioBox/hook/MIOBoxModule.kt)（入口）与 `META-INF/xposed/{module.prop,java_init.list,scope.list}`
    - `hook/kernel/`（`Disposer` / `FeatureContext` / `EffectScope` / [`ConfigSnapshot`](../../hook/src/main/java/u9521/mioBox/hook/kernel/ConfigContract.kt) / `KeyedConfigSpec` / `ReadOnlySignal` / [`FeaturePlugin`](../../hook/src/main/java/u9521/mioBox/hook/kernel/FeatureContract.kt)（`dexQueries: Set<DexQuery<*>>`） / `ReloadPolicy`）
    - `hook/datasource/`（[`RemotePrefsDataSource`](../../hook/src/main/java/u9521/mioBox/hook/datasource/RemotePrefsDataSource.kt) / [`RemoteDexTableDataSource`](../../hook/src/main/java/u9521/mioBox/hook/datasource/RemoteDexTableDataSource.kt)：250ms 防抖）
    - `hook/ext/`（`HookExt.kt` / [DexExt.kt](../../hook/src/main/java/u9521/mioBox/hook/ext/DexExt.kt) 强类型 `resolve`/`resolveClassName`/`query`/`queryOk`）与 `hook/base/`（`AppHook` / `HookContext` / [`ProcessRuntime`](../../hook/src/main/java/u9521/mioBox/hook/base/ProcessRuntime.kt) / `HostToast` / `HookRegistry` / `HookHelpers` / `FieldRestorer` / `Deopt` / [`DexResolve`](../../hook/src/main/java/u9521/mioBox/hook/base/DexResolve.kt) / [`HookLog`](../../hook/src/main/java/u9521/mioBox/hook/base/HookLog.kt)）
    - `hook/components/<target>/`（`*Hook.kt` 同文件顶层并列 `AppHook` 与纯聚合 `ScopeDexQuerySet`，仍禁导原生 DexKit；`*DexQueries.kt` 放顶级 `DexQuery` / `DexAnchor` 节点；一特性一 `FeaturePlugin`）
- **`:app`**：仅 `foundation/dexkit/` 允许导入 `u9521.mioBox.hook.dex.*`（禁触碰 Xposed 运行时），其余层禁止直连 `:hook`。[`DexKitRepository`](../../app/src/main/java/u9521/mioBox/foundation/dexkit/DexKitRepository.kt) 包装 `DexQueryRegistry` 向 UI 暴露查询状态；[`DexGenerator`](../../app/src/main/java/u9521/mioBox/foundation/dexkit/DexGenerator.kt) 仅负责加载 `libdexkit.so`、建桥并按拓扑顺序执行 `ScopeDexQuerySet`。

## 关键约束

- **单一默认值**：`ConfigSnapshot[key]` 与 `ConfigNode.Field.sources` 编译期直读 `PrefKey.default`，禁止传覆写默认值；纯 UI 容器用纯 `String` ID。
- **查询注册、DAG 与 Fail-closed**：`ScopeDexQuerySet` 须作为独立顶层 `object`（禁嵌套于 `AppHook`，仅共享 `private const val` 包名以免 `:app` 触发加载 `AppHook`/`libxposed`）置于同包 `*Hook.kt` 并注册到 `DexQueryRegistry`；非 `private` 持久化 `*Query` 委托须挂入 `ScopeDexQuerySet.queries`（`camelToSnakeCase()` 生成包内唯一 ID；`*Anchor` 瞬态锚点编译期与 `DexQuery` 隔离，经 `dep`/`depOutcome` 自动收集且不落盘）；改查询须递增 `schemaVersion`，`RemoteDexTableDataSource` 校验任一不符整表拒载并单次 Toast；`DexResolve` 用三级 ClassLoader 回退反射重建。
- **生命周期与热应用**：Hook 与副作用须经 `FeatureContext`（`hook*`/`onDispose`）注册以保证 LIFO 清理；`HOT` 增量挂载或经 `ReadOnlySignal` 原地推送；`RESTART_HOST` 记入 `pendingRestart` 并经 `HostToast` 提示重启。
- **日志边界**：[`HookLog`](../../hook/src/main/java/u9521/mioBox/hook/base/HookLog.kt) 仅留 `d/i/w/e(scope, msg)` 全英文输出，`INFO` 限生命周期与 `LogUpdate`，`DEBUG` 由 `BuildConfig.DEBUG || Keys.Android.debugLog` 门控；`HookStrings` 仅限宿主 Toast。
- **离线样本对齐**：新增或适配目标 Hook 前按 [`device-extract/TARGETS.md`](../../device-extract/TARGETS.md) 提取本地快照核验真实签名，不靠猜测改查询。
