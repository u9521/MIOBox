# Agent Note: 跨作用域功能的激活契约与联动

Status: proposed

## Problem

`FeaturePlugin` 运行在各自宿主进程，但共享全量 `ConfigSnapshot`。仓库已有两类跨作用域模式，均缺乏公共契约：

- **多键聚一宿主（fan-in）**：`GestureDefaultDigitalAssist` 由 `Keys.SystemUI.gestureUseDefaultDigitalAssist` 或 `Keys.Android.longPowerKeyWakeupAssist` 在 SystemUI 触发挂载，回调内再按具体键分支。
- **单键驱多宿主（fan-out）**：`Keys.Android.removeWindowReplyCountRestriction` 同时驱动 `android` 与 `com.zte.recommend`（`RemoveWindowReplyIconLimit`）。

散写跨作用域键导致：联动与目标宿主不可见（LSPosed 漏勾 SystemUI 或 `com.zte.recommend` 只能靠手写文案提醒）；OR/AND 重复且易漂移；`ProcessRuntime` 日志看不出触发键；缺少静态防散落校验。

> 当前仅此两处实例，暂缓落地；待后续跨作用域场景复杂化后再实施。

## Proposal

1. **`:config` 的 `FeatureGate` 与 `FeatureGates`**：
    - `FeatureGate(id, hostPackage, mode: ANY | ALL, keys: List<BoolKey>)` 校验字段非空且键无重复（防 `emptyList().all` 空真）；仅支持 `true` 激活（反向键为非目标）；提供 `isActive(read)` 与 `activeKeys(read)`。
    - `FeatureGates` 仿 `DexScopes`/`DexFeatureKeys` 用静态 `register(...)` 汇入 `all` 并提供 `gatesFor(key)` 反向索引，登记 `defaultDigitalAssist`（`com.android.systemui`，`ANY`）与 `windowReplyIconLimit`（`com.zte.recommend`，`ANY`）。
2. **`:hook` 正交拆分 `gate` 与 `configSpec`**：
    - `FeaturePlugin<C>` 增加可选 `gate: FeatureGate? = null`（保持 `isEnabled` 抽象防漏写）；新增 `GatedFeaturePlugin<C>`（默认 `isEnabled = true`）与 `EmptyConfigSpec`；`KeyedConfigSpec` 增加 `remountOnChange: Boolean = true`。
    - **不自动将 gate keys 并入 `configSpec`**：`ProcessRuntime.reconcile()` 直接基于全量 `snapshot` 评估 `gate`，兼容泛型 `ConfigSpec<C>` 与 `RESTART_HOST`，避免无谓重挂或误报 `pendingRestart`。需按具体键分支的插件显式声明 `KeyedConfigSpec(gate.keys, remountOnChange = false)` 原地推 `ReadOnlySignal`。
    - `boot()` 校验 `gate.hostPackage == packageName`，不符即告警。
3. **排障日志**：`ProcessRuntime` 保留 `prevConfig`，在生命周期日志追加 `gate=<id> active=[...] changed=[...]`。
4. **`:app` 零 DSL 样板接入 `HelpSheet`**：
    - `ConfigTree.build()` 增建 `PrefKey` 反查索引（覆盖 `Field.sources` 与 `SubPage.switchKey`，`PlaygroundConfig` 缺失静默降级），不改 `NodeLookup` 与 `Scope*Config.kt`。
    - 不塞入 2 行截断的 `summary` 或 `DisplayCondition`，由 `NodeHelpMarkdown` 按 `FeatureGates.gatesFor(key)` 派生：
        - **LSPosed 漏勾告警**：复用 `failedDexQueries` 告警块，比对 `XposedService.scope`（`android` ↔ `system`），未勾 `hostPackage` 即高亮提示；
        - **语义区分文案**：`ALL` 为前置依赖；`ANY` 为共享 `<hostPackage>` 联动（任一开启生效）；单键跨宿主为「同时作用于 `<hostPackage>`」。
5. **静态闸门**：在 `verify-arch-layers.mjs` 校验 `hostPackage ∈ scope.list`，且 `hook/components/` 跨分组引用 `Keys`（除 `other` 子包用 `Keys.Other`）必须经 `FeatureGates` 声明。

## Alternatives considered

- **维持现状**：当前仅两处故暂缓；规模扩大后依赖不可见且无法提示漏勾宿主。
- **自动将 gate keys 并入 `configSpec`**：破坏泛型 `ConfigSpec<C>`，引发默认 `needsRemount = true` 无谓重挂与 `RESTART_HOST` 误报；否决。
- **把 `ANY`/`ALL` 统一写入 `summary` 或 `DisplayCondition`**：`ANY` 非互相依赖会误导用户；`summary` 限 2 行易截断，`DisplayCondition` 与联动正交；否决。
- **App 侧 master key 同步写本地 key**：易被备份恢复破坏且宿主早启动读过期值；否决。
- **跨进程 IPC 广播配置变化**：各宿主已有全量 `RemotePrefsDataSource`，冗余；否决。

## Acceptance criteria

- `GestureDefaultDigitalAssist` 迁至 `FeatureGates.defaultDigitalAssist`：任一开关开启即挂载，双关卸载；手势已开时切电源键走 `hot_signal` 不重挂。
- `RemoveWindowReplyIconLimit` 迁至 `GatedFeaturePlugin<Unit>` + `EmptyConfigSpec` + `FeatureGates.windowReplyIconLimit`。
- gate key 变更后在防抖窗口内同步，日志含 `gate=<id>`、`active=[...]` 与 `changed=[...]`。
- `HelpSheet` 区分 `ALL`/`ANY`/单键跨宿主，并在 `XposedService.scope` 未勾 `hostPackage` 时告警。
- `verify-all.mjs` 与编译/Lint 全绿；同步 `docs/dev/{hooks,config}.md` 并将本 Note 移至 `implemented/`。

## Risks

- **过早抽象**：当前仅 2 处跨作用域插件，保持 `proposed` 待复杂度上升再落地。
- **跨重启策略的 `ApplyEffect`**：若 gate 同时关联 `HOT` 与 `RESTART_HOST` 宿主，单节点单一 `NodeMeta.applyEffect` 无法提示重启另一宿主，届时需扩展提示。
- **双语与隔离树**：`HelpSheet` 新模板须保持中英 `strings.xml` 对等，`PlaygroundConfig` 反查缺失须安全降级。
