---
name: build-project
description: 编译 MIOBox（:app、:config、:hook）或执行 Gradle Lint 时使用。先检测当前运行环境，若处于 WSL 且工作目录位于 9p 挂载下则通过 cmd.exe 调用 Windows 侧构建；MCP 仅作为可选加速，除非用户明确指定否则不强求。
---

# 构建与 Lint

构建前先检测运行环境，避免 WSL 跨 9p 文件系统的锁文件与增量缓存问题。

## 1. 检测运行环境

```sh
# 判断是否为 WSL
grep -qi microsoft /proc/version 2>/dev/null || [ -n "${WSL_DISTRO_NAME:-}" ]
# 判断当前工作目录文件系统类型（9p / drvfs / v9fs）
findmnt -n -o FSTYPE -T . 2>/dev/null || stat -f -c %T .
```

## 2. 按环境选择构建命令

| 环境                                 | 命令                                                       |
|:-------------------------------------|:-----------------------------------------------------------|
| **WSL + 9p 挂载**（如 `/mnt/c/...`） | `cmd.exe /c gradlew.bat :app:assembleDebug :app:lintDebug` |
| **原生 Linux / macOS / WSL ext4**    | `./gradlew :app:assembleDebug :app:lintDebug --no-daemon`  |
| **Windows 原生终端**                 | `gradlew.bat :app:assembleDebug :app:lintDebug`            |

在 WSL + 9p 目录下也可先转换路径再执行：

```sh
WIN_DIR=$(wslpath -w "$PWD")
cmd.exe /c "cd /d $WIN_DIR && gradlew.bat :app:assembleDebug :app:lintDebug"
```

仅做快速编译检查时可省略 `:app:lintDebug`；需打包 release 时改用 `:app:assembleRelease`（详见 `keystore/example-sign.properties`）。

## 3. MCP 与异常回退

- **不强求 MCP**：不同开发环境的 IDE MCP 差异较大，默认以命令行构建为准；仅当用户明确指定，或命令行受沙箱限制（如无法访问 Windows 侧或 `debug.keystore.lock` 拒写）且当前会话可用 IDE MCP 时，再改用对应构建工具。
- **不跑测试任务**：仓库无单元与仪器测试，不要运行 `connectedDebugAndroidTest`。
- **清理构建缓存**：怀疑跨平台残留旧产物时，清理 `app/build`、`hook/build`、`config/build` 后重编。
