---
name: verify-ui-on-device
description: 在真机或模拟器（AVD）上安装、冷启动并按需验证 MIOBox 的 UI 改动（布局、主题、overlay、深链）。AVD 无法验证 Xposed Hook，且 UI 框架已较稳定，本验证为可选项，仅在用户要求或重大 UI 改动时使用。
---

# 按需验证 UI（真机 / AVD）

AVD 无法验证 LSPosed Hook，且项目 UI 骨架已稳定； **仅在用户明确要求，或大幅调整布局、主题、overlay、导航时执行**，日常小改不强制。

APK 获取方式见 `.agents/skills/build-project/SKILL.md`。

## 步骤

1. **确认设备**：`adb devices`（须有 `device` 状态；WSL 下确保 `adb` 与宿主机版本匹配）。
2. **安装并冷启动**：
   ```sh
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   adb shell am force-stop u9521.miobox
   adb shell monkey -p u9521.miobox -c android.intent.category.LAUNCHER 1
   ```
3. **深链直达目标页**（可选，见下表）或手动切换 tab。
4. **截图或层级确认**：
   ```sh
   adb exec-out screencap -p > /tmp/miobox-ui.png
   adb shell uiautomator dump /sdcard/window_dump.xml && adb pull /sdcard/window_dump.xml /tmp/
   ```
   若当前会话已配置自动化设备 MCP 且用户允许，也可用其截图/查树，但不作强制要求。

## 深链路由（`miobox://`）

由 `BreezeIntentRouter` 解析（无 `BROWSABLE`；非 `miobox://` Intent 静默忽略，无效或缺失目标的 `miobox://` 深链弹 Toast 且不改栈；含 `&` 须加引号）：

| 链接                                                                             | 落点                                         |
|:---------------------------------------------------------------------------------|:---------------------------------------------|
| `miobox://home` / `miobox://scopes` / `miobox://settings`                        | 三个主 Tab                                   |
| `miobox://about` / `miobox://theme` / `miobox://palette` / `miobox://playground` | 设置二级页与演示页                           |
| `miobox://scope?id=<scopeId>`                                                    | 指定作用域配置页（如 `systemui`、`android`） |
| `miobox://subpage?node=<subPageKey>`                                             | 指定二级配置子页                             |
| `miobox://node?node=<nodeKey>`                                                   | 搜索定位并高亮指定配置项                     |
| `miobox://playground/node?node=<nodeKey>`                                        | Playground 隔离配置树节点                    |

## 检查重点

- **骨架与安全区**：内容滚入顶栏下方、末行不被底栏/系统栏遮挡。
- **Overlay 与弹层**：背景模糊/遮罩、外部点击与返回键退出动画正常、无触摸穿透。
- **HelpSheet 与双语**：说明、生效方式与技术信息区块排版完整，无截断或英文硬编码泄漏。
