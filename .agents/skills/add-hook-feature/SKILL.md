---
name: add-hook-feature
description: 在 MIOBox 中新增或重构 Hook 功能与对应配置项时使用，涵盖 :config 键、:app 配置 DSL 与双语文案、:hook 反混淆规则与 FeaturePlugin 热重载策略。当用户要求新增模块功能、拆分 Hook 或补充配置开关时使用。
---

# 新增或重构 Hook 功能

按 `:config` → `:app` → `:hook` 顺序推进，先阅读 `.agents/architecture/hooks.md`。

## 1. `:config` 共享契约

- 在 `config/src/main/java/u9521/mioBox/config/model/Keys.kt` 对应分组中新增强类型 `PrefKey<T>`（`bool` / `int` / `string` 等），它是键名、类型与默认值的唯一真源。
- 目标类或方法存在混淆时 **无需修改 `:config` 或 `DexGenerator.kt`**；反混淆规则与 `PrefKey` 关联全部在 `:hook` 完成。

## 2. `:app` 配置 UI 与双语文案

- 在 `app/.../config/scopes/Scope*Config.kt` 注册节点（`switch` / `intSlider` / `stringInput` / `subPage` 等）。
- **生效方式与帮助说明**：默认 `ApplyEffect.HotReload`；仅对非热生效项显式设置 `meta = NodeMeta(applyEffect = ...)`，对原理复杂或有格式/副作用约束的项补充 `helpNote`。
- **双语同步**：在 `values/strings.xml` 与 `values-zh-rCN/strings.xml` 同步新增完全一致的键名。

## 3. `:hook` 反混淆规则与插件实现

- **若目标存在混淆（改 `hook/components/<target>/**/*DexQueries.kt` 与同包 `*Hook.kt`）**：
    1. 在对应 `hook/components/<target>/**/*DexQueries.kt` 使用顶层属性委托定义持久化 [`DexQuery`](../../../hook/src/main/java/u9521/mioBox/hook/dex/DexQuery.kt)（`classQuery` / `methodQuery` / `fieldQuery` / `*ListQuery` / `*OutcomeQuery`）并关联 `PrefKey`（`camelToSnakeCase()` 派生包内唯一蛇形 ID）；中间共用类/方法锚点可定义瞬态 [`DexAnchor`](../../../hook/src/main/java/u9521/mioBox/hook/dex/DexQuery.kt)（`*Anchor`），并在 `DexScanContext` 中通过 `dep(node)`（失败短路）或 `depOutcome(node)`（取 `DexScanOutcome`）组合 DAG 依赖；
    2. 将新增的非 `private` 持久化 `DexQuery` 挂入同包 `*Hook.kt` 中顶层 [`ScopeDexQuerySet`](../../../hook/src/main/java/u9521/mioBox/hook/dex/ScopeDexQuerySet.kt) 的 `queries` 列表（瞬态 `*Anchor` 由 DAG 自动收集，不加入 `queries`）；
    3. 递增同包 `*Hook.kt` 中 `ScopeDexQuerySet` 的 `schemaVersion`；
    4. **仅当新增全新目标包时**，才在对应 `*Hook.kt` 声明独立 **顶层** `object <Scope>DexQueries : ScopeDexQuerySet(...)`（严禁嵌套在 `AppHook` 内，`*Hook.kt` 仍禁导 `org.luckypray.dexkit.*`）并注册到 [`DexQueryRegistry`](../../../hook/src/main/java/u9521/mioBox/hook/dex/DexQueryRegistry.kt)；
    5. `*DexQueries.kt` 严禁导入 `io.github.libxposed.*` 及 `:hook` 运行时包，严禁调用 `DexKitBridge.create` 或 `System.loadLibrary("dexkit")`。
- **在 `hook/src/main/java/u9521/mioBox/hook/components/<target>/` 编写 `FeaturePlugin`**：
    - `configSpec = KeyedConfigSpec(...)` 订阅所需 `PrefKey`，经 `snapshot[key]` 强类型读取；
    - `dexQueries: Set<DexQuery<*>>` 直接引用 `*DexQueries.kt` 中的持久化 `DexQuery` 属性（须属于当前包 `ScopeDexQuerySet.queries`，`DexAnchor` 编译期不可传入）；
    - 在 `apply` 中通过 `DexExt.kt` 的 `ctx.resolve(query)` / `ctx.resolveClassName(query)` / `ctx.query(query)` / `ctx.queryOk(query)` 强类型读取与反射重建，严禁使用 `DexKitBridge` 或加载 `libdexkit.so`；
    - `reloadPolicy` 默认 `HOT`，仅启动期不可逆 Hook 设为 `RESTART_HOST`，优先在 `onUpdate` 原地响应参数变化；
    - 日志统一走 `HookLog.d/i/w/e(scope, msg)` 全英文输出，面向用户的宿主 Toast 放 `HookStrings`。
- 在对应 `XxxHook` 聚合器注册插件；若涉及新目标包，同步确认 `META-INF/xposed/scope.list` 与 `ScopeRegistry.kt`。

## 4. 校验

按 `.agents/skills/pre-push-checks/SKILL.md` 执行闸门与构建。
