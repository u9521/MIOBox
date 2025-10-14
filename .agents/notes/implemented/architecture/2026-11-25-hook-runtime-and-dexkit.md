# Agent Note: Hook 插件运行时与响应式 DexKit 协议

Status: implemented

## Problem

早期的 Hook 逻辑以大单体 `AppHook` 聚合在单包内，进程启动时一次性静态挂载全部 Hook：改配置必须重启目标进程才生效、单个 Hook 异常会连带中断同进程其余特性、静态字段修改缺少可逆回滚，且 `DexTableProvider` 仅在冷启动读一次自定义反射描述，无法热响应表重建或表达纯类/字段/多成员查询。同时 `HookLog` 曾混用宿主的 i18n 字符串与无作用域输出。

## Decision

1. **libxposed API 102 插件运行时**：
    - [`MIOBoxModule`](../../../../hook/src/main/java/u9521/mioBox/hook/MIOBoxModule.kt) 作为模块入口，按目标包拆分为 `hook/components/<target>/` 聚合器（`AppHook`）与一特性一 [`FeaturePlugin`](../../../../hook/src/main/java/u9521/mioBox/hook/kernel/FeatureContract.kt)。
    - [`ProcessRuntime`](../../../../hook/src/main/java/u9521/mioBox/hook/base/ProcessRuntime.kt) 为每个宿主进程管理插件生命周期，每个插件拥有独立的 `EffectScope` / `Disposer`（幂等 LIFO 清理）及按 `KeyedConfigSpec` 或强类型 `Config` 投影的配置切片。
    - **热更新与重启策略**：`ReloadPolicy.HOT` 支持运行期按开关与 `dexQueries` 变化增量挂载/卸载/重装，且支持 `needsRemount = false` 通过 `ReadOnlySignal` 原地热推参数；`ReloadPolicy.RESTART_HOST` 记录冷启动基线，运行期变更不拆不装，标记 `pendingRestart` 并经 [`HostToast`](../../../../hook/src/main/java/u9521/mioBox/hook/base/HostToast.kt) 弹窗（`android` 进程借 `getSystemUiContext` + `UiThread.getHandler` + `Binder.clearCallingIdentity` 弹设备重启提示），参数回退基线时自动清除等待状态。
2. **响应式数据源与 Fail-closed 校验**：
    - [`RemotePrefsDataSource`](../../../../hook/src/main/java/u9521/mioBox/hook/datasource/RemotePrefsDataSource.kt) 与 [`RemoteDexTableDataSource`](../../../../hook/src/main/java/u9521/mioBox/hook/datasource/RemoteDexTableDataSource.kt) 通过 `XposedModule.getRemotePreferences` 注册 `OnSharedPreferenceChangeListener`（250ms 防抖）推流不可变 [`ConfigSnapshot`](../../../../hook/src/main/java/u9521/mioBox/hook/kernel/ConfigContract.kt) 与 `DexTable`。
    - `ConfigSnapshot` 仅暴露 `get(PrefKey<T>)` 强类型读取，禁止调用方覆写默认值。
    - `DexTable`（`FORMAT_VERSION = 1`）使用标准 JVM `descriptors: List<String>` 与 `QueryKind`；[`DexScopes`](../../../../config/src/main/java/u9521/mioBox/config/deobfuscation/DexScopes.kt) 按包独立维护 `DexPackageSpec(packageName, schemaVersion, queryIds)`。`RemoteDexTableDataSource` 严格执行 **Fail-closed**：格式、包名、schema、`queryIds` 或 `DexCrc` 任一不符即拒绝返回 `null`，并通过进程内单次 Toast 提示。
3. **纯 JVM 反混淆解析**：`:app` 侧 [`DexGenerator`](../../../../app/src/main/java/u9521/mioBox/foundation/dexkit/DexGenerator.kt) 负责原生扫描（区分 `Ambiguous` 与 `NotFound`）并经 [`DexKitRepository`](../../../../app/src/main/java/u9521/mioBox/foundation/dexkit/DexKitRepository.kt) 缓存写表；`:hook` 仅使用 `libs.dexkit` 的纯 JVM 包装类（`DexClass` / `DexMethod` / `DexField`）与 [`DexResolve`](../../../../hook/src/main/java/u9521/mioBox/hook/base/DexResolve.kt) 三级 ClassLoader 回退反射重建目标， **严禁在宿主进程加载 `libdexkit.so` 或调用 `DexKitBridge`**。
4. **日志与用户提示分离**：[`HookLog`](../../../../hook/src/main/java/u9521/mioBox/hook/base/HookLog.kt) 只提供 `d/i/w/e(scope, msg)`（`MIOBox/<scope>: <msg>`）全英文输出：`INFO` 仅记框架生命周期与显式抓包日志，`DEBUG` 由 `BuildConfig.DEBUG || Keys.Android.debugLog` 热门控；`HookStrings` 仅限宿主 Toast 本地化文本。

## Alternatives considered

- **在目标宿主内直接运行 `DexKitCacheBridge` 原生扫描**：会在宿主加载 native `.so`，增加内存/启动开销且受 SELinux 与 ABI 限制，否决。
- **表过期时 Fail-open 复用旧表**：ROM 升级后签名错位可能 Hook 到错误重载并引发系统进程崩溃，故坚持 Fail-closed。
- **由各插件手动订阅 `DexTable` 信号或引入 `APPLICATION_CREATED`/`RECREATE_ACTIVITY`**：前者把并发与回滚复杂度泄露到 50+ 插件，后者在 libxposed API 102 无原生对应，均否决。

## Consequences

- 新增/修改反混淆查询必须同步对齐 `DexQueries`、`DexScopes`（递增对应包 `schemaVersion`）、`DexFeatureKeys` 与 `DexGenerator`，否则 `RemoteDexTableDataSource` 会 Fail-closed 拒载整表。
- `:hook` 依赖 `libs.dexkit` 仅供编译期纯 JVM descriptor 解析，R8 会裁剪未用 native 桥接类，代码审查须严防误调 `DexKitBridge`。
- 通过 `ctx.hook*` / `EffectScope` 登记的 Hook 与副作用由内核统一清理；绕过 `FeatureContext` 直接调 `XposedInterface` 会导致卸载泄漏。
