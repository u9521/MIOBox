---
name: update-compatibility-report
description: 新增或更新 MIOBox 的设备兼容性实测报告与机型索引表时使用。强制约束 docs/compatibility/<device>_<version>.md 的命名、固定四段结构（含 ro.build.sw_internal_version）、五态测试结果枚举，以及同步更新中英文 docs/guide/compatibility*.md 索引表与链接校验。
---

# 编写与维护兼容性测试报告

## 文件路径与命名

- **索引表（仅列设备与版本，不写逐项测试明细）**：
    - 中文：`docs/guide/compatibility.md`
    - 英文：`docs/guide/compatibility.en.md`
- **详细实测报告（纯中文）**：`docs/compatibility/<机型代号>_<精简系统版本>.md`
    - 示例：`docs/compatibility/NX769J_RedMagicOS11.0.8MR6.md`
    - 文件名不带地区/渠道后缀；若同版本号存在不同地区固件差异，可追加 `_CN` / `_GLOBAL` 等区分。

## 报告固定结构（四段 H2）

每份报告须按顺序包含以下 4 个二级标题章节，并在顶部保留返回索引表的相对链接：

```markdown
> 返回[兼容性与实测机型表](../guide/compatibility.md)
```

1. `## 设备与环境信息` — 表格必填字段：
    - 机型 / 代号
    - 系统（`RedMagic OS` 或 `MyOS`）
    - 系统版本（`ro.build.display.id`）
    - 内部版本（`ro.build.sw_internal_version`）
    - Android / API
    - 内部构建号（`ro.build.version.incremental`）
    - Xposed 框架（含 libxposed API 版本）
    - 最近测试日期（`YYYY-MM-DD`）
    - 总体结论
2. `## 反混淆表状态` — 对齐 [DexQueryRegistry.kt](../../../hook/src/main/java/u9521/mioBox/hook/dex/DexQueryRegistry.kt) 中 [`DexQueryRegistry`](../../../hook/src/main/java/u9521/mioBox/hook/dex/DexQueryRegistry.kt) 注册的全部目标包，列出目标作用域、查询项、状态与备注。
3. `## 分作用域功能测试结果` — 按 [ScopeRegistry.kt](../../../app/src/main/java/u9521/mioBox/config/scopes/ScopeRegistry.kt) 与 `com.zte.recommend` 分 H3 小节，逐项列出各主开关/独立功能（子参数如滑块/输入框可归入所属主功能行说明），每节用 `| 功能项 | 状态 | 备注 |` 表格记录。
4. `## 已知问题与补充说明` — 记录异常现象、生效边界或待补测说明；无异常写「暂无」。

## 状态枚举与诚实原则

仅允许使用以下 5 种状态标记：

- `✅ 正常` — 真机实测符合预期（热重载或按声明方式重启后生效）
- `⚠️ 部分异常` — 主功能可用但存在已知瑕疵或边界问题（备注写明原因）
- `❌ 失效` — 功能无效果或引起宿主异常（备注写明现象或关联 Issue）
- `⏭️ 未测` — 尚未在该机型/版本完成实测（或代码修复后待复测）
- `➖ 不适用` — 该系统版本/硬件不具备对应特性

严禁臆造未实测项目的通过结论；未验证条目一律标为 `⏭️ 未测`。

## 同步与校验步骤

1. 新增或修改详细报告后，同步更新 `docs/guide/compatibility.md` 与 `docs/guide/compatibility.en.md` 的设备索引行（含 `ro.build.display.id`、`ro.build.sw_internal_version`、总体状态及报告相对链接）。
2. 如代码新增或删除配置项，核对 `app/src/main/java/u9521/mioBox/config/scopes/Scope*Config.kt`，同步更新对应功能行及 `docs/guide/features.md` / `features.en.md`。
3. 运行 `node .agents/gates/verify-all.mjs`，确认链接、符号与技能预算全部通过。