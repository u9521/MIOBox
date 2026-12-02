# device-extract

用于存放从目标真机提取的系统 APK、framework JAR 与脱敏设备属性，供离线反编译分析、Hook 适配与 DexKit 反混淆校验使用。当前仅面向 **RedMagic OS 11 / Android 16** 适配与维护（已停止支持 RedMagic OS 9 / Android 14，本地既有旧版本快照仅作历史参考）。

本目录的忽略策略位于 `.gitignore`：仅跟踪 `.gitignore`、`README.md` 与 `TARGETS.md`，所有设备快照目录与 `.active` 均留在本地， **严禁提交到 Git**。

## 目录结构

```text
device-extract/
├── .gitignore                              # 仅放行本说明与清单（入库）
├── README.md                               # 目录规范（入库）
├── TARGETS.md                              # 标准提取清单与脱敏规范（入库）
├── .active                                 # 当前默认分析的快照目录名，单行纯文本（本地）
└── <model>_<romVersion>_api<sdk>/          # 例：NX769J_RedMagicOS11.0.8MR6_api36/（本地）
    ├── DEVICE.md                           # 脱敏设备元信息与已提取文件清单
    ├── props.txt                           # 脱敏后的 getprop 输出（必须先清理敏感属性）
    ├── apps/                               # 作用域与目标系统应用 APK
    └── framework/                          # 核心 framework JAR 与 framework-res.apk
```

## 命名与切换规范

- **快照目录名**：`<model>_<romVersion>_api<sdk>`，仅保留字母、数字、点、连字符与下划线（空格与斜杠替换为 `-`）。
    - 示例：`NX769J_RedMagicOS11.0.8MR6_api36`
- **默认版本指针**：根目录 `.active` 文件写单行快照目录名（如 `NX769J_RedMagicOS11.0.8MR6_api36`）；若无 `.active`，则选用最近更新的快照目录。
- **文件命名**：
    - 核心作用域 APK 统一按包名保存为 `apps/<packageName>.apk`；
    - 其余按需参考的系统应用尽量也按包名保存为 `apps/<packageName>.apk`；
    - Framework 产物保持原文件名存于 `framework/`。

## `props.txt` 提取与强制脱敏规则

采集 `props.txt` 时 **先检查 `adb shell` 是否具有 `su` 权限**：有 root 时优先用 `su -c getprop` 获取完整系统属性；若无 `su` 权限， **先停下来提示用户向 `shell` 授予 `su` 权限**（非 root `getprop` 会缺失大量系统属性）。

提取时必须直接流式经过 [sanitize_props.py](../tools/sanitize_props.py) 脱敏，并用 `--check` 校验， **严禁在本地保留原始未脱敏文件**：

```bash
adb shell "su -c getprop" | tr -d '\r' | python3 tools/sanitize_props.py --report > <snapshot>/props.txt
python3 tools/sanitize_props.py --check <snapshot>/props.txt
```

脱敏脚本自动替换以下敏感类别为 `[REDACTED]`（含跨属性关联值二次清扫）：

- 序列号与硬件 UID：`ro.serialno`、`ro.boot.serialno`、`ro.boot.emmcid` 及其他 `*serial*` / `*chipid*` / `*ufsid*` 属性
- 通信与运营商标识：IMEI、MEID、IMSI、ICCID、EID 及 `gsm.(sim.)operator.*` / `gsm.sim.state`
- 网络与 ADB 密钥：`persist.adb.wifi.guid`、`persist.netd.stable_secret`、MAC/BSSID、DHCP、`net.hostname`、`net.bt.name`
- 账号、令牌与值模式兜底：UUID/GUID、Token/Secret/Password、邮箱、15 位数字等

## 敏感信息红线

以下文件包含用户隐私、模块激活配置或运行日志， **默认严格禁止提取**：

- LSPosed 数据库（如 `/data/adb/lspd/config/modules_config.db` 及任何 `/data/adb/**` 数据库）
- 任何运行日志（如 `/data/adb/lspd/log/**`、`recent_modules.log`、`logcat`、crash dump）

若排查故障确需临时拉取上述敏感文件，须得到明确授权、放到临时目录（如 `/tmp`）或注明为临时文件，并在 **验证完毕后立即删除**。
