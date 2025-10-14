# Agent Note: 三模块拆分与强类型配置架构

Status: implemented

## Problem

Redmagic OS 模块控制台同时承载 Compose 前端与注入宿主的 Xposed Hook，早期把配置键字符串、默认值、UI 节点模型与存储后端混在单模块内，产生三类隐患：

1. **双端默认值与类型漂移**：`:app` 与 `:hook` 各自传参声明键名、类型和默认值，已导致多处生产默认值不一致，且 `category` / `subPage` / `info` 等纯 UI 布局容器混用了持久化键。
2. **模型与控件耦合**：旧节点缺少编译期 `configType` 与源数量校验；修改配置曾用延迟回放事务队列，在 `swapBackend` 时存在写错后端的竞态风险。
3. **测试与备份边界不清**：Playground 曾直写生产存储，设置页缺少跨版本安全的 JSON 导入/导出能力。

## Decision

1. **三模块边界**：
    - `:config`（纯 library）：收敛跨进程契约，含 [`PrefKey`](../../../../config/src/main/java/u9521/mioBox/config/model/PrefKey.kt)（`BoolKey` / `IntKey` / `LongKey` / `FloatKey` / `StringKey` / `StringSetKey`）、[`Keys`](../../../../config/src/main/java/u9521/mioBox/config/model/Keys.kt)（`PropertyDelegateProvider` + `PrefKeyGroup(prefix)` 派生蛇形键名）、`PrefsGroups`、`deobfuscation` 契约与 `HookStrings`。
    - `:hook`：仅依赖 `:config` 与纯 JVM 反混淆包装类，不引入 UI 或 `libxposed:service`。
    - `:app`：承载配置前端（`config/`）、DexKit 与系统诊断（`foundation/`）及 Compose UI（`ui/`）。
2. **`PrefKey<T>` 单一真源**：`PrefKey<T>` 绑定 `name`、类型与 `default: T`。[`ConfigNode.Field`](../../../../app/src/main/java/u9521/mioBox/config/model/ConfigNode.kt) 通过 `sources: List<PrefKey<*>>` 复用 `PrefKey.default`；布局容器退回纯 `String` ID；UI `range`、步长与校验器留在 `:app`。
3. **存储热换与原子快照**：[`ConfigStore`](../../../../app/src/main/java/u9521/mioBox/config/store/ConfigStore.kt) 组合可热换 [`ConfigBackend`](../../../../app/src/main/java/u9521/mioBox/config/store/ConfigBackend.kt)（[`MemoryConfigBackend`](../../../../app/src/main/java/u9521/mioBox/config/store/MemoryConfigBackend.kt) / [`SpConfigBackend`](../../../../app/src/main/java/u9521/mioBox/config/store/SpConfigBackend.kt)），单把 `lock` 下提供 `snapshot()` 与带 `expectedPersistent` 校验的 `restore()`；[`ConfigBackupCodec`](../../../../app/src/main/java/u9521/mioBox/config/store/ConfigBackupCodec.kt) 实现 `CURRENT_VERSION = 1` 的 JSON 编解码（4 MiB 上限，未知键原样往返）。
4. **DSL、启动校验与帮助**：[`field`](../../../../app/src/main/java/u9521/mioBox/config/dsl/ConfigNodeDsl.kt) 声明配置树；`FieldConfig` 为按数据形状划分的 `open interface`，启动期 `validateFieldWidgets` 校验 `WidgetTag`、`config` 类型与 `sources.size`。节点带 `ApplyEffect`（`HotReload` / `RestartScope` / `RestartDevice` / `Custom`）与 `helpNote`，由 [`toHelpMarkdown`](../../../../app/src/main/java/u9521/mioBox/config/help/NodeHelpMarkdown.kt) 与 [`HelpSheet`](../../../../app/src/main/java/u9521/mioBox/ui/screen/help/HelpSheet.kt) 生成五段式双语说明。
5. **Playground 隔离**：[`MIOBoxApp`](../../../../app/src/main/java/u9521/mioBox/MIOBoxApp.kt) 构建独立 `playgroundHost`（`ConfigStore(MemoryConfigBackend())` + `registerPlaygroundScope` + 文件局部 `PrefKey`），设置页仅在 `BuildConfig.DEBUG` 暴露入口。

## Alternatives considered

- **保留无类型 `SpKey` + 独立默认值表**：无法在编译期阻止漏填默认值或错类型读取，且保留胶水映射，否决。
- **把 UI `range` 与校验器下沉到 `:config`**：会迫使 `:hook` 耦合前端策略，破坏共享契约极简边界，否决。
- **`FieldConfig` 改为 `sealed` 或按 `ConfigTree` 裁剪备份键**：`sealed` 阻断扩展，按树裁剪会在跨版本升降级丢失配置键，均否决。

## Consequences

- 新增配置键须在 `Keys.kt`（或 Playground 局部）显式声明 `PrefKey<T>`；新增控件须向 `ConfigWidgetRegistry` 注册 `(configType, expectedSources)`。
- 备份升级须递增 `ConfigBackupCodec.CURRENT_VERSION`；恢复遇 `swapBackend` 竞态返回 `RestoreResult.TargetChanged` 并提示重试。
- 节点帮助正文全部从声明与实时 `DexKitRepository` 状态派生，禁止在 UI 层另写重复文案。
