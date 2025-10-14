# Agent Notes 治理契约

每个非平凡改动须在同一变更中新增或更新一篇 Note，记录问题、决策、被否决方案与代价。

## 路径编码

```
.agents/notes/<status>/<kind>/yyyy-mm-dd-<slug>.md
```

- `<status>`：`proposed`（待定提案）或 `implemented`（已落地且与当前代码一致）。
- `<kind>`：`architecture` | `feature` | `bug-fix` | `simplification` | `process` | `testing`。
- 不保留空分类目录。

## 文件头与必需章节

```markdown
# Agent Note: <标题>

Status: <status>
```

- **proposed**：`## Problem`、`## Proposal`、`## Alternatives considered`、`## Acceptance criteria`、`## Risks`。
- **implemented**：`## Problem`、`## Decision`、`## Alternatives considered`、`## Consequences`（不得残留 `Proposal` 或 `Acceptance criteria`）。

## 状态流转与编写准则

- `proposed → implemented`：用 `git mv` 移至 `implemented/`，更新 `Status:` 与章节名。
- 被推翻或代码演进导致失真的决策，直接在 `implemented/` 原地更新。
- **必写**：横向边界决策、跨模块契约、共享状态生命周期、根因非显然的缺陷修复。
- **不写**：文案/拼写修改、升版号、格式化、简单重命名。`docs/` 已有设计只引用不复述，不写流水账。

## 校验

```sh
node .agents/gates/verify-agent-note-format.mjs
```
