# Agent Note: LSPosed 服务三态生命周期与设备诊断提取

Status: implemented

## Problem

1. **未激活与断连体验割裂**：模块未在 LSPosed 启用或框架服务重启时，应用需要区分“正在绑定”“已就绪”与“未连接”；早期回退到底层本地 `SharedPreferences` 会造成“界面显示已保存、Hook 进程实际读不到”的错觉，且断连时 UI 数值容易归零。
2. **设备诊断与离线样本管理风险**：排障依赖 Root、SELinux、进程重启与目标 ROM APK/JAR 反编译分析，若缺乏标准清单与脱敏红线，容易把设备序列号、IMEI、MAC、LSPosed 数据库或运行日志误提取或提交进仓库。

## Decision

1. **推式三态绑定与内存预览模式**：
    - [`LspServiceManager`](../../../../app/src/main/java/u9521/mioBox/foundation/system/LspServiceManager.kt) 维护 `LspServiceState`（`Binding` / `Ready` / `Disconnected`）。应用冷启动时 [`ConfigStore`](../../../../app/src/main/java/u9521/mioBox/config/store/ConfigStore.kt) 以 `MemoryConfigBackend` 起步；收到 `onServiceBind` 时切换至 `SpConfigBackend(remote)` 并初始化 `DexTableStore`（[`DexKitRepository`](../../../../app/src/main/java/u9521/mioBox/foundation/dexkit/DexKitRepository.kt)）。
    - 若 5 秒内未绑定或发生 `onServiceDied`，回落至 `Disconnected` 并调用 `detachToMemory(preserveSnapshot = true)` 保留内存快照避免页面跳回默认值。
    - 非 `Ready` 状态下的写入仅驻留内存预览：[`BreezeApp`](../../../../app/src/main/java/u9521/mioBox/ui/BreezeApp.kt) 监听 `writeEvents` 在每个断连周期至多弹一次 `preview_write_toast`；[`ServiceStatusBanner`](../../../../app/src/main/java/u9521/mioBox/ui/screen/common/ServiceStatusBanner.kt) 在作用域列表、作用域、子页与设置页（Playground 除外）统一提示当前状态；设置页在非 `Ready` 时禁用强制重建 DexKit，但保留 JSON 备份/恢复并附带内存模式提示。
2. **宿主诊断与作用域重启**：[`RootChecker`](../../../../app/src/main/java/u9521/mioBox/foundation/system/RootChecker.kt)、[`getSELinuxStatusRaw`](../../../../app/src/main/java/u9521/mioBox/foundation/system/SELinuxChecker.kt) 与 [`ScopeRestarter`](../../../../app/src/main/java/u9521/mioBox/foundation/system/ScopeRestarter.kt) 提供只读状态探测与作用域重启（`android` 走 `reboot`、`systemui` 走 `pkill`、其余应用走 `am force-stop`）。
3. **本地版本化设备样本提取与脱敏**：
    - 离线 ROM 逆向与 DexKit 校验统一按 `device-extract/TARGETS.md` 提取到 `device-extract/<model>_<romVersion>_api<sdk>/`（`apps/`、`framework/`、`DEVICE.md` 及可选脱敏 `props.txt`），以 `.active` 指向当前分析快照，整体由 `device-extract/.gitignore` 忽略，永不入库。
    - `props.txt` 落盘后必须立即执行脱敏过滤（移除序列号、IMEI/MEID、MAC/BT 地址、IMSI/ICCID、设备/广告/账号 ID）；`modules_config.db` 与 `recent_modules.log` / `logcat` / crash dump 默认严禁提取（仅明确排障时临时拉取并在验证后立即删除）。

## Alternatives considered

- **断连时写入应用私有 `localSp`**：持久化在本地却无法被 `XposedModule.getRemotePreferences` 读取，极易误导用户认为配置已生效，否决。
- **非 `Ready` 时彻底只读锁定所有配置行与备份入口**：阻断了用户在未激活状态下浏览控件、试用冲突逻辑或导入/导出 JSON 配置，改为易失内存预览 + 明确提示。
- **允许保存原始全量 `getprop` 与框架数据库到快照目录**：存在敏感设备标识与隐私泄露风险，改为强制脱敏与默认禁提。

## Consequences

- 冷启动无框架响应时 5 秒内平滑降级为可交互的内存预览态，后续框架服务恢复时可随时无缝绑定为 `Ready`。
- `ConfigRenderer` 在配置页顶部嵌入 `ServiceStatusBanner` 时须同步计算 `headerOffset`，避免搜索高亮滚动索引错位。
- 每次适配新 Redmagic OS 版本或排查 Hook 失效，先检查 `device-extract/.active` 对应快照并执行提取与 `props.txt` 脱敏。
