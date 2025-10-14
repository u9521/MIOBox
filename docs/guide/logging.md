# 如何抓取并上传日志

> [English](logging.en.md)

MIOBox 的 Hook 模块通过 [`HookLog`](../../hook/src/main/java/u9521/mioBox/hook/base/HookLog.kt)（Tag 前缀 `MIOBox/<scope>`）输出运行日志，LSPosed 管理器在导出日志时会自动一并采集模块日志与系统 `logcat`。因此提交 Bug 反馈时 **只需要在问题复现成功后，从 LSPosed 管理器导出日志文件并上传**即可，无需单独使用第三方工具抓取 `logcat`。

## 1. 开启红魔 / MyOS 的 logcat 输出

红魔（RedMagic OS / MyOS）默认将系统属性 `log.tag` 设为 `S`（静默），这会导致 LSPosed 与 `adb logcat` 默认抓不到有效日志。

> [!NOTE]
> 不推荐在系统「用户帮助 → 用户反馈 → 日志常开」中直接开启全部日志：该方式会持续向 `/data/local/vendor_logs` 写入日志文件，且关闭开关后不会自动清理磁盘残留。

请任选以下两种方式之一开启 `logcat` 输出：

### 方式一：安装日志启用模块（推荐，重启后持久生效）

1. 前往 [MagiskModule_ztephone_enable_logd Releases](https://github.com/u9521/MagiskModule_ztephone_enable_logd/releases) 下载最新模块压缩包。
2. 在 Magisk / KernelSU / APatch 中安装该模块并重启设备。
3. 模块会在开机阶段恢复 `logd` 日志输出，且不会触发系统后台向 `/data/local/vendor_logs` 写盘。

### 方式二：临时 `setprop` 开启（仅本次开机有效）

如不想安装模块，可通过 ADB 或设备上的 Root 终端临时清除 `log.tag` 静默等级（设备重启后会失效，需重新执行）：

```bash
# 通过电脑 ADB 执行
adb shell 'su -c "setprop log.tag \"\""'

# 或在设备 Root 终端（如 Termux）中直接执行
su -c 'setprop log.tag ""'
```

部分系统环境下也可直接尝试 `adb shell setprop log.tag ""`。

## 2. 开启模块调试日志并复现问题

1. 打开 MIOBox，进入 **设置 → 启用模块调试日志** 并打开开关（对应配置键 [`Keys`](../../config/src/main/java/u9521/mioBox/config/model/Keys.kt) 中的 `debugLog`，实时生效）。
2. （可选）先打开 **LSPosed 管理器 → 日志** 清空历史旧日志，避免无关记录干扰排查。
3. 确认对应作用域已在 LSPosed 中勾选；若反馈的功能需要重启宿主进程生效，先重启对应宿主进程或设备。
4. 按实际使用路径完整操作一次， **触发并复现问题**。

## 3. 问题复现成功后，从 LSPosed 导出并上传日志

1. **问题复现成功后**，打开 **LSPosed 管理器 → 日志**。
2. 确认日志列表中已有日志输出（若日志为空，请回到[第 1 步](#1-开启红魔--myos-的-logcat-输出)确认 `logcat` 已成功开启）。
3. 点击右上角菜单中的 **保存 / 导出日志**，保存导出的日志文件（通常为 `.zip` 压缩包或 `.log` 文件）。
4. 将导出的日志文件直接拖入 GitHub Issue 表单的 **LSPosed 日志** 输入框中上传。
5. 若反馈 **DexKit 反混淆失败或异常**，请直接在 MIOBox 首页 **长按「反混淆表」** 复制完整的 `DexTable` JSON 调试信息并粘贴到 Issue 中（短按可查看预览；填写版本号时也可直接 **长按首页「模块版本」** 复制）。

## 4. 收尾与隐私提醒

- 抓取完成后，建议回到 MIOBox **设置** 中关闭 **启用模块调试日志**，减少日常运行时的日志输出开销。
- LSPosed 导出的日志会包含部分设备信息、包名与系统 `logcat` 记录；上传前如有顾虑可先解压查看，剔除个人隐私内容（如账号、手机号、IMEI、剪贴板正文等）。
