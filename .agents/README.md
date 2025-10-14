# 本仓库的 Agent 框架

仅记录仓库初始化时的定制取舍与框架约定。

## 豁免

<!-- repo:begin -->

初始化：2026-10-28 · 语言：zh

- **无 CI**：本地运行闸门。
- **无独立人类心智图**：`README.md` 与 `docs/` 已提供概览，`HUMAN_MAP = null`。
- **两态 Note**：仅用 `proposed` / `implemented` 记录决策。
- **不内置 `code-review` / `commit` 项目技能**：无 PR 流程，授权边界与提交规范见根 `AGENTS.md`。
- **无单元 / 仪器 / 截图测试**：不设 `test/`、`androidTest/` 与 `@Preview`；UI 实机/AVD 验证按需可选（AVD 无法验证 Xposed Hook）。

<!-- repo:end -->

## 约定

- `repo:begin` / `repo:end` 槽位内为仓库专属内容。
- 个人覆写层 `AGENTS.local.md` 已加入 `.gitignore`，不可豁免闸门、Note 契约或模块约束。
- **可剥离性**：删除 `AGENTS.md` 与 `.agents/` 后工程正常构建；项目文件不得引用受管路径（`verify-detachable` 校验）。
- **闸门入口**：`node .agents/gates/verify-all.mjs`，配置与预算集中在 `.agents/gates/config.mjs`。
