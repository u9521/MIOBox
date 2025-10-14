---
name: add-hook-feature
description: 在 MIOBox 中新增或重构 Hook 功能与对应配置项时使用，涵盖 :config 键与反混淆查询、:app 配置 DSL 与双语文案、:hook FeaturePlugin 与热重载策略。当用户要求新增模块功能、拆分 Hook 或补充配置开关时使用。
---

# 新增或重构 Hook 功能

按 `:config` → `:app` → `:hook` 顺序推进，先阅读 `.agents/architecture/hooks.md`。

## 1. `:config` 共享契约

- 在 `config/src/main/java/u9521/mioBox/config/model/Keys.kt` 对应分组中新增强类型 `PrefKey<T>`（`bool` / `int` / `string` 等），它是键名、类型与默认值的唯一真源。
- 若目标类/方法存在混淆：
    1. 在 `DexQueries.kt` 新增查询 ID；
    2. 在 `DexFeatureKeys.kt` 关联配置键与查询 ID（用于 UI 标红与 HelpSheet 告警）；
    3. 在 `DexScopes.kt` 注册查询并递增对应包的 `schemaVersion`；
    4. 在 `app/.../foundation/dexkit/DexGenerator.kt` 实现扫描逻辑。

## 2. `:app` 配置 UI 与双语文案

- 在 `app/.../config/scopes/Scope*Config.kt` 注册节点（`switch` / `intSlider` / `stringInput` / `subPage` 等）。
- **生效方式与帮助说明**：默认 `ApplyEffect.HotReload`；仅对非热生效项显式设置 `meta = NodeMeta(applyEffect = ...)`，对原理复杂或有格式/副作用约束的项补充 `helpNote`。
- **双语同步**：在 `values/strings.xml` 与 `values-zh-rCN/strings.xml` 同步新增完全一致的键名。

## 3. `:hook` 插件实现

- 在 `hook/src/main/java/u9521/mioBox/hook/components/<target>/` 按“一功能一 `FeaturePlugin`”编写：
    - `configSpec = KeyedConfigSpec(...)` 订阅所需 `PrefKey`，经 `snapshot[key]` 强类型读取；
    - `reloadPolicy` 默认 `HOT`，仅启动期不可逆 Hook 设为 `RESTART_HOST`；
    - 优先在 `onUpdate` 原地响应参数变化，减少不必要的重挂；
    - 严禁在 `:hook` 加载 `libdexkit.so`，反射重建一律走 `DexResolve`；
    - 日志统一走 `HookLog.d/i/w/e(scope, msg)` 全英文输出，面向用户的宿主 Toast 放 `HookStrings`。
- 在对应 `XxxHook` 聚合器注册插件；若涉及新目标包，同步确认 `META-INF/xposed/scope.list` 与 `ScopeRegistry.kt`。

## 4. 校验

按 `.agents/skills/pre-push-checks/SKILL.md` 执行闸门与构建。
