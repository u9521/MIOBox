---
name: device-extract
description: 按 device-extract/TARGETS.md 清单从目标真机提取系统 APK、framework JAR 与脱敏 props.txt，整理到按版本命名的本地快照目录并生成 DEVICE.md。当用户要求提取设备文件、适配新 ROM 版本或更新离线逆向样本时使用。
---

# 提取设备二进制样本

读取 `device-extract/TARGETS.md` 与 `device-extract/README.md`，将目标系统二进制与脱敏属性提取到本地版本化快照目录，供离线逆向与 DexKit 校验使用。所有提取产物由 `device-extract/.gitignore` 忽略， **永不入库**。

## 敏感信息红线

- **默认严禁提取**：`/data/adb/lspd/config/modules_config.db`、任何运行日志（`recent_modules.log`、`logcat`、crash dump）以及未脱敏的原始 `getprop` 输出。仅在用户明确要求排障时才可临时拉取上述日志/数据库，且须在 **验证完毕后立即删除**。
- **`props.txt` 必须流式脱敏**：统一经 `tools/sanitize_props.py` 处理并用 `--check` 校验，严禁在磁盘留存未脱敏原件。

## 步骤

1. **确认设备与 `shell` 的 `su` 权限**：
   ```sh
   adb devices
   adb shell "su -c id" 2>/dev/null | grep -q "uid=0"
   ```
    - **有 `su` 权限**：后续采集 `props.txt` 优先使用 `su -c getprop`。
    - **无 `su` 权限**：采集 `props.txt` 前 **立即停下来，建议用户授予 `shell` `su` 权限**（非 root `getprop` 会缺失大量系统属性），待用户授权或明确确认后再继续。
2. **读取白名单基础属性并建版本目录**（命名格式 `<model>_<romVersion>_api<sdk>`，仅保留 `[A-Za-z0-9._-]`）：
   ```sh
   for k in ro.product.manufacturer ro.product.brand ro.product.model ro.product.device \
            ro.build.display.id ro.build.version.release ro.build.version.sdk ro.build.version.incremental; do
     printf '%s=%s\n' "$k" "$(adb shell getprop "$k" | tr -d '\r')"
   done
   SNAP="device-extract/<model>_<romVersion>_api<sdk>"
   mkdir -p "$SNAP/apps" "$SNAP/framework"
   ```
3. **采集并脱敏 `props.txt`**（已确认 `su` 可用后执行）：
   ```sh
   adb shell "su -c getprop" | tr -d '\r' | python3 tools/sanitize_props.py --report > "$SNAP/props.txt"
   python3 tools/sanitize_props.py --check "$SNAP/props.txt"
   ```
   若对已有原始 `prop.txt` 离线脱敏，用 `python3 tools/sanitize_props.py <raw> -o "$SNAP/props.txt" --report`，验收通过后 **立即删除原件**。
4. **按 `TARGETS.md` 提取二进制目标**：
    - 作用域 APK：`adb shell pm path <pkg>` 取实际路径（分包取 `base.apk`）拉至 `$SNAP/apps/<pkg>.apk`；受限路径借 `su -c cp` 临时中转并清理副本。
    - 核心 Framework：拉取 `framework.jar`、`services.jar`、`framework-res.apk` 与 Wi-Fi JAR 至 `$SNAP/framework/`。
    - 附加系统应用仅在分析对应服务时按需提取。
5. **生成 `$SNAP/DEVICE.md` 并更新指针**：统计各 APK/JAR 大小与 DEX 数、记录已脱敏 `props.txt`，写入 `DEVICE.md`；将快照目录名单行写入 `device-extract/.active`。
6. **最终自检**：运行 `git status -s -uall device-extract` 确认无快照文件、`props.txt` 或 `.active` 暴露；确认 `tools/sanitize_props.py --check "$SNAP/props.txt"` 返回 `0`。
