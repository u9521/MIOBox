---
name: write-agent-note
description: 起草、更新或流转本仓库的 Agent Note（决策记录），按 proposed/implemented 两态编写章节与维护演进。当用户要求记一篇 Note、补决策记录、把提案落地或判断改动是否需写 Note 时使用。
---

# 编写与维护 Agent Note

完整规则见 `.agents/notes/README.md`，下述为高频操作要点。

## 何时必须写 Note

- 跨模块架构或共享契约改动（`:config`、`:hook` 内核、配置模型、路由/overlay）。
- 引入长期维护约束、兼容性边界或重要否决决策。
- 非显而易见缺陷的根因与防回归方案。

纯文案微调、单文件局部修补无需写 Note。

## 路径与结构

- 路径：`.agents/notes/<proposed|implemented>/<architecture|feature|bug-fix|simplification|testing>/yyyy-mm-dd-<kebab-slug>.md`
- **`proposed`**：`# Agent Note: <标题>` + `Status: proposed`，含 `## Problem`、`## Proposal`、`## Alternatives considered`、`## Acceptance criteria`、`## Risks`。
- **`implemented`**：`# Agent Note: <标题>` + `Status: implemented`，含 `## Problem`、`## Decision`、`## Alternatives considered`、`## Consequences`。

## 要点

- `## Alternatives considered` 写明被否决方案及原因；`## Consequences` 聚焦代价与后续维护约束。
- `proposed → implemented` 用 `git mv` 并更新章节名；推翻或演进旧决策直接在 `implemented/` 原地更新。
- 提交前运行 `node .agents/gates/verify-all.mjs` 校验格式与预算。
