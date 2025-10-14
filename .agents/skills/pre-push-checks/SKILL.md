---
name: pre-push-checks
description: 在提交改动前按改动面确定并执行最小校验集合（框架闸门、跨模块边界与双语键检查、构建与 Lint、可选 UI 冒烟）。当用户提到提交、pre-push、校验改动安全性或询问还需跑什么检查时使用。
---

# 提交前校验

按实际 diff 执行必要校验并如实汇报。

## 步骤

1. 查看改动面：`git status --short && git diff --stat && git diff --cached --stat`
2. 确认无敏感文件或本地提取快照进入暂存区（`device-extract/` 仅允许 `.gitignore`、`README.md`、`TARGETS.md`）。
3. 按下表顺序执行检查；遇错即停，修复后重跑。
4. 汇报运行的命令与结果，跳过项说明原因。

## 校验矩阵

| 层               | 命令 / 技能                                      | 触发条件                                                             |
|:-----------------|:-------------------------------------------------|:---------------------------------------------------------------------|
| 框架与规范闸门   | `node .agents/gates/verify-all.mjs`              | 每次改动必跑（含分层、跨模块边界、双语字符串键对齐、文档链接与预算） |
| 构建与 Lint      | 见 `.agents/skills/build-project/SKILL.md`       | 改动 `app/`、`config/`、`hook/`、`gradle/`、`*.gradle.kts`           |
| UI 真机/AVD 冒烟 | 见 `.agents/skills/verify-ui-on-device/SKILL.md` | **可选**：仅用户要求或重大 UI/overlay/导航重构时执行                 |

## 提交规范

- 不强求使用特定 MCP；构建与检查默认按环境选择命令行，用户明确指定 MCP 时再走对应工具。
- 不要运行无测试用例的 `connectedDebugAndroidTest`。
- 提交说明首行使用 **英文祈使句**直接写结果，不加 `feat:` / `fix:` 前缀；重构与行为改动尽量分次提交。
