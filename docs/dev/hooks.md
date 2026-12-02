# Hook 运行时与 DexKit 反混淆

Covers: `:config/deobfuscation`, `:config/i18n`, `:hook/`, `app/.../foundation/dexkit/`

## 1. 模块入口与作用域挂载

[module.prop](../../hook/src/main/resources/META-INF/xposed/module.prop) 声明 `minApiVersion=101`、`targetApiVersion=102` 与 `staticScope=true`，作用域列表位于 [scope.list](../../hook/src/main/resources/META-INF/xposed/scope.list)。

[`MIOBoxModule`](../../hook/src/main/java/u9521/mioBox/hook/MIOBoxModule.kt) 作为 `XposedModule` 入口按进程生命周期挂载：

1. `onModuleLoaded`：记录 `isSystemServer` 与 `processName`，绑定 [`HookLog`](../../hook/src/main/java/u9521/mioBox/hook/base/HookLog.kt) 到 `XposedInterface`。
2. `onPackageReady`（跳过 `system_server`）与 `onSystemServerStarting`（包名 `"android"`）：按 [`HookRegistry`](../../hook/src/main/java/u9521/mioBox/hook/base/HookRegistry.kt) 匹配包名并按 [`AppHook.processes`](../../hook/src/main/java/u9521/mioBox/hook/base/AppHook.kt) 过滤——声明进程白名单（如共享进程 `android.process.media` 中的 `cn.nubia.filebrowser`）时按 `processName` 放行（允许 `isFirstPackage == false`）；未声明时仍仅在 `isFirstPackage == true` 时挂载，避免被其它作用域经 `createPackageContext` 误加载。
3. 构建 [`RemotePrefsDataSource`](../../hook/src/main/java/u9521/mioBox/hook/datasource/RemotePrefsDataSource.kt) 与（若需反混淆）[ `RemoteDexTableDataSource`](../../hook/src/main/java/u9521/mioBox/hook/datasource/RemoteDexTableDataSource.kt)，注册全部插件并调用 [`ProcessRuntime`](../../hook/src/main/java/u9521/mioBox/hook/base/ProcessRuntime.kt) 的 `boot`。

## 2. 插件契约与重载生命周期

每个功能单元实现 [`FeaturePlugin`](../../hook/src/main/java/u9521/mioBox/hook/kernel/FeatureContract.kt)，声明 `id`、`reloadPolicy`（[`ReloadPolicy`](../../hook/src/main/java/u9521/mioBox/hook/kernel/FeatureContract.kt)）、[`ConfigSpec`](../../hook/src/main/java/u9521/mioBox/hook/kernel/ConfigContract.kt)、订阅的 `dexQueries: Set<DexQuery<*>>`、`isEnabled` 与 `apply(ctx, config)`。

[`ProcessRuntime`](../../hook/src/main/java/u9521/mioBox/hook/base/ProcessRuntime.kt) 为每个激活插件分配独立子作用域 [`HookContext`](../../hook/src/main/java/u9521/mioBox/hook/base/AppHook.kt)（底层基于 [`EffectScope`](../../hook/src/main/java/u9521/mioBox/hook/kernel/EffectScope.kt) 按 LIFO 幂等清理已注册 Hook 与释放回调；[`HookExt.kt`](../../hook/src/main/java/u9521/mioBox/hook/ext/HookExt.kt) 自动追踪 `HookHandle`；[`DexExt.kt`](../../hook/src/main/java/u9521/mioBox/hook/ext/DexExt.kt) 提供强类型 `ctx.resolve` / `ctx.resolveClassName` / `ctx.query` / `ctx.queryOk`）：

| 重载策略       | 适用场景                                                    | 运行期变更处理                                                                                                                                                              |
|:---------------|:------------------------------------------------------------|:----------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `HOT`（默认）  | 可动态挂载/卸载或响应信号变化的钩子                         | 随开关热挂载或热卸载；配置变化时通过 [`MutableSignal`](../../hook/src/main/java/u9521/mioBox/hook/kernel/MutableSignal.kt) 原地推送；订阅的 `dexQueries` 变更时卸载并重挂载 |
| `RESTART_HOST` | 启动期一次性钩子（如 `system_server` 初始化、只读状态注入） | 仅在 `boot` 按基线挂载；运行期配置或订阅 Dex 结果偏离启动基线时不现场改动，记入 `pendingRestart` 并弹一次宿主重启 Toast                                                     |

## 3. 远程数据源与 Fail-Closed 校验

- **配置源**：[`RemotePrefsDataSource`](../../hook/src/main/java/u9521/mioBox/hook/datasource/RemotePrefsDataSource.kt) 读取 `PrefsGroups.CONFIG`，以 250ms 防抖推送不可变 [`ConfigSnapshot`](../../hook/src/main/java/u9521/mioBox/hook/kernel/ConfigContract.kt)。
- **Dex 表源（Fail-Closed）**：[`RemoteDexTableDataSource`](../../hook/src/main/java/u9521/mioBox/hook/datasource/RemoteDexTableDataSource.kt) 读取 `PrefsGroups.DEX_TABLE`（250ms 防抖），经 [`DexTable`](../../config/src/main/java/u9521/mioBox/config/deobfuscation/DexTable.kt) 校验以下四项，任一失配即整表丢弃返回 `null` 并触发一次过期提示 Toast：
    1. `formatVersion`（表格式版本，`FORMAT_VERSION = 1`）；
    2. 单包 `schemaVersion`（由各包 [`ScopeDexQuerySet`](../../hook/src/main/java/u9521/mioBox/hook/dex/ScopeDexQuerySet.kt) 定义，经 [`DexQueryRegistry`](../../hook/src/main/java/u9521/mioBox/hook/dex/DexQueryRegistry.kt) 派生 `DexPackageSpec`）；
    3. `queryIds` 集合完整性；
    4. [`DexCrc`](../../config/src/main/java/u9521/mioBox/config/deobfuscation/DexCrc.kt) 计算的宿主 APK DEX CRC。

## 4. 反混淆查询 DAG、离线扫描与纯 JVM 解析分离

- **查询定义（`:hook/dex/`、`*DexQueries.kt` 与 `*Hook.kt`）**：[`DexNode`](../../hook/src/main/java/u9521/mioBox/hook/dex/DexQuery.kt) 派生出持久化 [`DexQuery`](../../hook/src/main/java/u9521/mioBox/hook/dex/DexQuery.kt)（`ClassQuery` / `MethodQuery` / `FieldQuery` 及列表查询）与仅扫描期瞬态锚点 [`DexAnchor`](../../hook/src/main/java/u9521/mioBox/hook/dex/DexQuery.kt)（`ClassAnchor` / `MethodAnchor` / `FieldAnchor` 及 `*ListAnchor`；无 `features`、不写入 `DexTable`，编译期与 `DexQuery` 隔离使 Hook 运行时无法解析）。顶层属性委托（`classQuery` / `methodQuery` / `fieldQuery` / `*ListQuery` / `*OutcomeQuery` 及 `*Anchor`）按 `camelToSnakeCase()` 生成包内唯一蛇形 ID 并关联 `PrefKey`，在 [`DexScanContext`](../../hook/src/main/java/u9521/mioBox/hook/dex/DexQuery.kt) 中通过 `EQ`、`dep(node)`（依赖失败自动短路）与 `depOutcome(node)`（返回 [`DexScanOutcome`](../../hook/src/main/java/u9521/mioBox/hook/dex/DexQuery.kt) `Ok`/`Failed`）声明 DAG 依赖。各特性查询置于 `hook/components/<target>/**/*DexQueries.kt`（零
  `libxposed` 与运行时依赖）；各包 [`ScopeDexQuerySet`](../../hook/src/main/java/u9521/mioBox/hook/dex/ScopeDexQuerySet.kt)（直接管理 `packageName`、`schemaVersion` 与 `queries: List<DexQuery<*>>`，无中间 `DexRule`/`DexMatcher` 层；前置校验非空、全节点 ID 唯一、持久化依赖已纳入 `queries` 与 3 色 DFS 判环，违例抛 [`DexQueryContractException`](../../hook/src/main/java/u9521/mioBox/hook/dex/DexQuery.kt)）作为独立顶层 `object` 与 `AppHook` 并列置于同包 `*Hook.kt`（仅共享 `private const val` 包名，编译为独立 `.class` 避免 `:app` 加载 `AppHook` / `libxposed`，且 `*Hook.kt` 不导入原生 `org.luckypray.dexkit.*`），并统一注册至 [`DexQueryRegistry`](../../hook/src/main/java/u9521/mioBox/hook/dex/DexQueryRegistry.kt)（以 [`DexQueryRef`](../../hook/src/main/java/u9521/mioBox/hook/dex/DexQueryRegistry.kt)`(packageName, queryId)` 关联功能键）。
- **离线生成（仅 `:app`）**：[`DexKitRepository`](../../app/src/main/java/u9521/mioBox/foundation/dexkit/DexKitRepository.kt) 包装 `DexQueryRegistry`，向 UI 层暴露 `requiringPackages`、`hasFailedQuery(keyName)` 与 `failedQueriesFor(keyName)`；[`DexGenerator`](../../app/src/main/java/u9521/mioBox/foundation/dexkit/DexGenerator.kt) 仅在控制台进程加载 `libdexkit.so` 创建 `DexKitBridge` 并按拓扑顺序执行对应 `ScopeDexQuerySet`（前置契约校验 fail-fast，单节点异常隔离），结果经 [`DexTableStore`](../../app/src/main/java/u9521/mioBox/foundation/dexkit/DexTableStore.kt) 写入远程 `DEX_TABLE`。
- **纯 JVM 解析（`:hook` 运行时）**：[`DexResolve`](../../hook/src/main/java/u9521/mioBox/hook/base/DexResolve.kt) 与 [`DexExt.kt`](../../hook/src/main/java/u9521/mioBox/hook/ext/DexExt.kt) 仅使用 `org.luckypray.dexkit.wrap` 的纯 JVM 描述符包装类（`DexClass` / `DexMethod` / `DexField`）在候选 `ClassLoader` 中反射解析目标， **绝不在被注入宿主进程加载 `libdexkit.so` 或调用 `DexKitBridge.create`**。

## 5. 日志与宿主进程多语言文案

- **[`HookLog`](../../hook/src/main/java/u9521/mioBox/hook/base/HookLog.kt)**：绑定 `XposedInterface.log`（tag 前缀 `MIOBox/<scope>`），调试级受 `BuildConfig.DEBUG || Keys.Android.debugLog` 控制；日志统一使用英文。
- **[`HookStrings`](../../config/src/main/java/u9521/mioBox/config/i18n/HookStrings.kt)**：由于宿主进程无法直接读取模块资源，面向用户的宿主 Toast 文案以纯 Kotlin 表收口于此（当前支持 `EN` / `ZH`，按宿主 `Locale` 匹配并回退 `EN`）。
