# 配置系统设计

Covers: `:config`, `app/.../config/`, `app/.../ui/config/`, `app/.../ui/screen/{help,settings,playground}/`

## 1. 单一真源：`PrefKey<T>` 与 `Keys`

配置键统一定义在 `:config` 模块，`:app` 与 `:hook` 共用键名与默认值，避免字符串拼写与默认值漂移：

| 类型 / 符号                                                                       | 职责                                                                                                                               |
|:----------------------------------------------------------------------------------|:-----------------------------------------------------------------------------------------------------------------------------------|
| [`PrefKey`](../../config/src/main/java/u9521/mioBox/config/model/PrefKey.kt)      | 强类型键基类，携带 `name` 与类型化默认值 `default`（`BoolKey` / `IntKey` / `LongKey` / `FloatKey` / `StringKey` / `StringSetKey`） |
| [`PrefKeyGroup`](../../config/src/main/java/u9521/mioBox/config/model/PrefKey.kt) | 显式声明前缀；属性委托在初始化期派生 `snake_case` 键名，避免 R8 混淆或反射前缀异常                                                 |
| [`Keys`](../../config/src/main/java/u9521/mioBox/config/model/Keys.kt)            | 全站业务配置键注册表（按作用域分组）                                                                                               |
| [`PrefsGroups`](../../config/src/main/java/u9521/mioBox/config/PrefsGroups.kt)    | 远程 SharedPreferences 组名（`CONFIG` 与 `DEX_TABLE`）                                                                             |

## 2. 响应式存储与后端热插拔

[`ConfigStore`](../../app/src/main/java/u9521/mioBox/config/store/ConfigStore.kt) 为每个被访问的键维护唯一稳定的 Compose `MutableState<T>`，底层委托给可热插拔的 [`ConfigBackend`](../../app/src/main/java/u9521/mioBox/config/store/ConfigBackend.kt)：

| 组件                                                                                               | 行为与边界                                                                                                                                                                |
|:---------------------------------------------------------------------------------------------------|:--------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| [`MemoryConfigBackend`](../../app/src/main/java/u9521/mioBox/config/store/MemoryConfigBackend.kt)  | 内存键值后端，用于服务未就绪时的临时预览与 Playground                                                                                                                     |
| [`SpConfigBackend`](../../app/src/main/java/u9521/mioBox/config/store/SpConfigBackend.kt)          | 封装 `XposedService.getRemotePreferences`；`writeAll` 采用同步 `commit = true` 保证批量恢复一致性                                                                         |
| [`LspServiceManager`](../../app/src/main/java/u9521/mioBox/foundation/system/LspServiceManager.kt) | 初始 `Binding`（5 秒超时转 `Disconnected`）；绑定就绪后调用 `swapBackend` 切至 `SpConfigBackend`，断连或失败时 `detachToMemory(preserveSnapshot = true)` 保留快照回退内存 |

- **UI 句柄稳定**：后端切换只刷新既有 `MutableState` 的值，页面持有的 `State<T>` 句柄不重建。
- **未激活预览提示**：服务非 `Ready` 时写入仍会在内存生效以便预览，[`BreezeApp`](../../app/src/main/java/u9521/mioBox/ui/BreezeApp.kt) 订阅 `ConfigStore.writeEvents`，每个断连周期仅在首次写入时弹出一次预览提示 Toast。

## 3. 节点模型、DSL 与配置树

### 节点与约束

[`ConfigNode`](../../app/src/main/java/u9521/mioBox/config/model/ConfigNode.kt) 为三分支密封类：

- `Category`：分组标题容器，不可嵌套 `Category`。
- `SubPage`：子页容器，支持可选 `switchKey: BoolKey?` 与 `SubPageDisplayStyle`（`AUTO` / `EXPAND` / `DIALOG` / `NEW_PAGE`）。
- `Field`：叶子控件，绑定 `sources: List<PrefKey<*>>`、[`WidgetTag`](../../app/src/main/java/u9521/mioBox/config/model/WidgetTags.kt) 与 [`FieldConfig`](../../app/src/main/java/u9521/mioBox/config/model/FieldConfig.kt)。

`Field` 与 `SubPage` 均可挂载两类声明式规则（通过 `NodeLookup` 跨节点读取而不直接引用其他节点）：

- [`DisplayCondition`](../../app/src/main/java/u9521/mioBox/config/model/ConfigNode.kt)：返回 `SHOW` / `DISABLED` / `HIDE`，并可通过 `describe` 生成受限原因文案。
- [`ConflictChecker`](../../app/src/main/java/u9521/mioBox/config/model/ConfigNode.kt)：返回 `SOFT`（提示）或 `HARD`（阻断）冲突，支持附带 `SuggestedValue` 自动修正。

### DSL、索引与校验

- [`buildConfig`](../../app/src/main/java/u9521/mioBox/config/dsl/ConfigDsl.kt) 提供 `category` / `subPage` 容器作用域；[ConfigNodeDsl.kt](../../app/src/main/java/u9521/mioBox/config/dsl/ConfigNodeDsl.kt) 通过 `NodeBuilderScope` 扩展暴露类型安全控件（`switch`、`intInput`、`intSlider`、`stringDropdown` 等）。
- [ScopeRegistry.kt](../../app/src/main/java/u9521/mioBox/config/scopes/ScopeRegistry.kt) 汇总作用域元数据 `ScopeInfo` 并构建不可变 [`ConfigTree`](../../app/src/main/java/u9521/mioBox/config/tree/ConfigTree.kt)（平铺索引、祖先链、作用域反查、搜索索引）。
- [`MIOBoxApp`](../../app/src/main/java/u9521/mioBox/MIOBoxApp.kt) 启动时调用 `validateFieldWidgets` 校验所有叶子节点均已绑定到 [`ConfigWidgetRegistry`](../../app/src/main/java/u9521/mioBox/ui/config/widget/ConfigWidget.kt)，页面由 [`ConfigRenderer`](../../app/src/main/java/u9521/mioBox/ui/config/ConfigRenderer.kt) 统一渲染。

## 4. 生效方式与五段式 HelpSheet

[`ApplyEffect`](../../app/src/main/java/u9521/mioBox/config/model/ConfigNode.kt) 声明节点变更的生效方式：`HotReload`（热重载）、`RestartScope`（重启宿主进程）、`RestartDevice`（重启设备）或 `Custom`。

[`toHelpMarkdown`](../../app/src/main/java/u9521/mioBox/config/help/NodeHelpMarkdown.kt) 与 [`HelpSheet`](../../app/src/main/java/u9521/mioBox/ui/screen/help/HelpSheet.kt) 生成双语帮助弹层（空段落自动省略）：

1. **标题与摘要**：节点名称与 `summary` 引文。
2. **状态表**：当前值、默认值、生效方式与子项数量。
3. **活动告警**：展示 `DisplayCondition.describe` 给出的禁用原因；同时通过 [`DexFeatureKeys`](../../config/src/main/java/u9521/mioBox/config/deobfuscation/DexFeatureKeys.kt) 查询关联 `dexQueries` 在 [`DexKitRepository`](../../app/src/main/java/u9521/mioBox/foundation/dexkit/DexKitRepository.kt) 中的状态，若有查询未就绪则自动插入告警。
4. **补充说明**：可选 `NodeMeta.helpNote` 正文。
5. **技术详情页脚**：所属 `scopeId`、存储 `PrefKey` 名、祖先路径及可一键复制的 `miobox://` URL Scheme 代码块。

## 5. Playground 隔离与 JSON 备份恢复

### Playground 隔离

[`MIOBoxApp`](../../app/src/main/java/u9521/mioBox/MIOBoxApp.kt) 为 [`PlaygroundEntry`](../../app/src/main/java/u9521/mioBox/ui/screen/playground/PlaygroundEntry.kt) 单独实例化 `playgroundHost`（[`ConfigHost`](../../app/src/main/java/u9521/mioBox/config/tree/ConfigTree.kt) 绑定专属 `MemoryConfigBackend`），与生产 `configHost` 完全隔离，绝不写入 `RemotePreferences`。

### JSON 备份与恢复

- **编解码**：[`ConfigBackupCodec`](../../app/src/main/java/u9521/mioBox/config/store/ConfigBackupCodec.kt) 实现 Schema v1（`version`、`appVersion`、`exportedAt`、`entries`）的 JSON 编解码，每条配置携带显式类型标签（`bool` / `int` / `long` / `float` / `string` / `string_set`）并在解析时严格校验（失败抛出 [`BackupFormatException`](../../app/src/main/java/u9521/mioBox/config/store/ConfigBackupCodec.kt)）。
- **并发与持久化保护**：[SettingsBackupState.kt](../../app/src/main/java/u9521/mioBox/ui/screen/settings/SettingsBackupState.kt) 在导出前通过 `ConfigStore.snapshot()` 冻结快照（处于内存回退态时弹窗二次确认）；恢复时调用 `ConfigStore.restore(expectedPersistent = ...)` 原子写入并核对当前后端持久化状态未在确认期间切换（否则返回 `RestoreResult.TargetChanged` 并中止）。
