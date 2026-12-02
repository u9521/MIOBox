# Agent Note: 反混淆规则下沉 :hook 与 DAG DexQuery 架构

Status: implemented

## Problem

原反混淆链路在三个模块间横向撕裂：[`DexTable`](../../../../config/src/main/java/u9521/mioBox/config/deobfuscation/DexTable.kt) 堆叠 `DexQueries` / `DexScopes` / `DexFeatureKeys` 手工字符串表，原生扫描集中在 `:app` [`DexGenerator`](../../../../app/src/main/java/u9521/mioBox/foundation/dexkit/DexGenerator.kt) 巨型 `when` 中，引发字符串 ID 漂移、规则与消费割裂及粗放边界闸门。首轮下沉后保留的 `DexRule` + `DexMatcher` 中间层仍需人工编排多输出匹配器且无法跨节点复用意图。

## Decision

1. **DAG 节点模型与 `ScopeDexQuerySet`（`:hook/dex/`、`*DexQueries.kt` 与 `*Hook.kt`）**：
    - 在 [`DexQuery`](../../../../hook/src/main/java/u9521/mioBox/hook/dex/DexQuery.kt) 体系删除 `DexRule` / `DexMatcher` 中间层，建立共同基类 [`DexNode`](../../../../hook/src/main/java/u9521/mioBox/hook/dex/DexQuery.kt) 的双分支隔离：
        - **持久化查询 [`DexQuery`](../../../../hook/src/main/java/u9521/mioBox/hook/dex/DexQuery.kt)**：`ClassQuery` / `MethodQuery` / `FieldQuery` 及 `*ListQuery`，经顶层属性委托（`classQuery` / `methodQuery` / `fieldQuery` / `*ListQuery` / `*OutcomeQuery`）按 `camelToSnakeCase()` 派生包内唯一蛇形 ID 并关联 `PrefKey`，结果写入 `DexTable`。
        - **瞬态锚点 [`DexAnchor`](../../../../hook/src/main/java/u9521/mioBox/hook/dex/DexQuery.kt)**：`ClassAnchor` / `MethodAnchor` / `FieldAnchor` 及 `*ListAnchor`（对应 `*Anchor` 委托），无 `features`、不落盘，且编译期与 `DexQuery` 隔离使 Hook 运行时无法解析。
        - **显式 DAG 执行上下文**：[`DexScanContext`](../../../../hook/src/main/java/u9521/mioBox/hook/dex/DexQuery.kt) 提供 `EQ`、`dep(node)`（依赖失败自动短路）与 `depOutcome(node)`（返回完整 [`DexScanOutcome`](../../../../hook/src/main/java/u9521/mioBox/hook/dex/DexQuery.kt) `Ok`/`Failed`）。
    - [`ScopeDexQuerySet`](../../../../hook/src/main/java/u9521/mioBox/hook/dex/ScopeDexQuerySet.kt) 直接管理 `packageName`、`schemaVersion` 与 `queries: List<DexQuery<*>>`：扫描前执行契约校验（非空、全持久化与瞬态节点 ID 唯一、持久化依赖已入 `queries`、3 色 DFS 判环，违例抛 [`DexQueryContractException`](../../../../hook/src/main/java/u9521/mioBox/hook/dex/DexQuery.kt)），并按拓扑顺序顺序执行。
    - 特征查询就近置于 `*DexQueries.kt`（零 `libxposed` 依赖）：[LauncherCoreDexQueries.kt](../../../../hook/src/main/java/u9521/mioBox/hook/components/launcher/LauncherCoreDexQueries.kt)、[DrawerScrimDexQueries.kt](../../../../hook/src/main/java/u9521/mioBox/hook/components/launcher/drawerscrim/DrawerScrimDexQueries.kt)、[ThirdPartyLauncherDexQueries.kt](../../../../hook/src/main/java/u9521/mioBox/hook/components/permissioncontroller/ThirdPartyLauncherDexQueries.kt)、[NetworkSpeedDexQueries.kt](../../../../hook/src/main/java/u9521/mioBox/hook/components/systemui/NetworkSpeedDexQueries.kt)、[ZdmDexQueries.kt](../../../../hook/src/main/java/u9521/mioBox/hook/components/systemupdate/ZdmDexQueries.kt)、[WindowReplyIconLimitDexQueries.kt](../../../../hook/src/main/java/u9521/mioBox/hook/components/recommend/WindowReplyIconLimitDexQueries.kt)。
    - 5 个包的 `ScopeDexQuerySet`（[`LauncherDexQueries`](../../../../hook/src/main/java/u9521/mioBox/hook/components/launcher/LauncherHook.kt) 及 `PermissionControllerHook.kt` / `SystemUIHook.kt` / `SystemUpdaterHook.kt` / `RecommendHook.kt`）作为独立 **顶层 `object`** 与 `AppHook` 并列置于各自 `*Hook.kt`（仅共享 `private const val` 包名，`*Hook.kt` 仍禁导 `org.luckypray.dexkit.*`），避免 `:app` 加载 [`DexQueryRegistry`](../../../../hook/src/main/java/u9521/mioBox/hook/dex/DexQueryRegistry.kt)（含 [`DexQueryRef`](../../../../hook/src/main/java/u9521/mioBox/hook/dex/DexQueryRegistry.kt) 索引）时触发加载 `AppHook` / `libxposed`。
2. **强类型消费与精简桥接**：
    - `FeaturePlugin.dexQueries` 为 `Set<DexQuery<*>>`（编译期排斥 `DexAnchor`）；[DexExt.kt](../../../../hook/src/main/java/u9521/mioBox/hook/ext/DexExt.kt) 提供 `resolve` / `resolveClassName` / `query` / `queryOk`。
    - `:config` 仅保留 [`DexTable`](../../../../config/src/main/java/u9521/mioBox/config/deobfuscation/DexTable.kt)（含 `DexPackageSpec`，`FORMAT_VERSION = 1`）与 [`DexCrc`](../../../../config/src/main/java/u9521/mioBox/config/deobfuscation/DexCrc.kt)；`:app` 仅 Layer 0 [`DexKitRepository`](../../../../app/src/main/java/u9521/mioBox/foundation/dexkit/DexKitRepository.kt) 桥接 `DexQueryRegistry`，[`DexGenerator`](../../../../app/src/main/java/u9521/mioBox/foundation/dexkit/DexGenerator.kt) 仅建桥并驱动 `ScopeDexQuerySet` 执行。
3. **双向静态隔离闸门**：[verify-arch-layers.mjs](../../../gates/verify-arch-layers.mjs) 守护 `:app` 仅 `foundation/dexkit/` 可导入 `hook.dex.*`；`hook/dex/` 与 `*DexQueries.kt` 禁导 `libxposed` 与运行时包；`*Hook.kt` 禁导原生 DexKit；验证所有顶层 `ScopeDexQuerySet` 已登记 `DexQueryRegistry` 且 `*DexQueries.kt` 中非 `private` 持久化 `*Query` 委托已被 `ScopeDexQuerySet` 引用（`*Anchor` 自动豁免）。

## Alternatives considered

- **保留 `DexRule` + `DexMatcher` 多输出匹配器层**：需在 `init` 中手动注册闭包与多结果映射，无法直接表达“前置类/方法锚点 + 多下游查询复用”的依赖图且中间层冗余，演进淘汰并删除。
- **将瞬态锚点也存入 `DexQuery` 列表再以标志位过滤**：会在类型系统上允许 Hook 插件误引用扫描期锚点，故拆出独立 `DexAnchor` 类型在编译期阻断误用。
- **反射/Classpath 扫描自动收集 `ScopeDexQuerySet`**：在 Android 与 R8 下脆弱，坚持显式 `DexQueryRegistry` + 静态闸门双校验。

## Consequences

- 2026-12-02 演进落地：删除 `DexMatcher.kt` / `DexRule.kt` / `DexRuleRegistry.kt` 与 `*DexRules.kt`，统一收口为 `ScopeDexQuerySet` + DAG `DexQuery`/`DexAnchor` 模型；既有 `schemaVersion`（Launcher `6`、PermissionController `3`、SystemUI/SystemUpdate/Recommend `2`）与包级隔离边界保持兼容。
- 后续新增反混淆查询仅需在 `*DexQueries.kt` 定义顶层 `*Query` / `*Anchor` 委托，将非 `private` 持久化 `DexQuery` 挂入对应 `*Hook.kt` 顶层 `ScopeDexQuerySet.queries` 并递增 `schemaVersion`。
- 本决策演进并取代 [`2026-11-25-hook-runtime-and-dexkit.md`](2026-11-25-hook-runtime-and-dexkit.md) 中“查询 ID 集中定义于 `:config`、扫描逻辑集中于 `DexGenerator`”的旧边界。
