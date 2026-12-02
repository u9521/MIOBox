# Agent Note: 权限控制器意图优化与还原原生应用选择器

Status: implemented

## Problem

1. **权限控制器在双开/多用户下弹出选择器**：RedMagicOS（API 34/36）中 `com.android.permissioncontroller` 默认安装于 User 0 与双开 User 999。开启 [`DoubleAnyApp`](../../../../hook/src/main/java/u9521/mioBox/hook/components/doubleapp/DoubleAnyApp.kt) 时，`UpdateUtils.getSupportApps()` 无过滤返回全部已安装包，被 `ProfileCreateUtils.putDoubleLaySettings()` 写入 `Settings.Global["doubleapp_package_name"]`，导致 `ActivityStarter$Request#resolveActivity` 调 `ActivityStarterMifavor#resolveActivity_DoubleApp` 时将权限请求改写为 `DoubleAppResolverActivity`（弹窗“请选择要使用的应用”）。此外，Work/Clone Profile 下 `CrossProfileIntentFilter` 等也可能导致 `ResolveIntentHelper#chooseBestActivity` 收到 `IntentForwarderActivity` 或跨用户候选而弹出 `ResolverActivity`。
2. **OEM 替换原生应用选择器**：`PackageManagerService.setPlatformPackage()` 通过 `PackageManagerServiceMifavor#commitPackageSettings_Chooser(String)` 将 `mResolveActivity.name` 替换为 `ResolverActivityZTE`，覆盖了系统保留的 AOSP `ResolverActivity`（`Theme.DeviceDefault.Resolver`）。

## Decision

1. **WM + PM 双防线（热重载 `ReloadPolicy.HOT`）**：新增 `Keys.Android.optimizePermissionControllerIntent` 与 [`OptimizePermissionControllerIntent`](../../../../hook/src/main/java/u9521/mioBox/hook/components/android/OptimizePermissionControllerIntent.kt)：
   - WM 主防线：按参数签名匹配 `ActivityStarterMifavor#resolveActivity_DoubleApp` 并 Deopt `ActivityStarter$Request#resolveActivity`，命中权限控制器包名或核心 Action 时直接返回原 `userId`，跳过双开选择器并保留 `resolveActivity_fallback_DoubleApp`。
   - PM 兜底：按签名匹配 `ResolveIntentHelper#chooseBestActivity`（Deopt `chooseBestActivity`、`resolveIntentInternal`、`IPackageManagerBase#resolveIntent`），候选数 > 1 时排除 `IntentForwarderActivity`、跨用户 `targetUserId`（`>= 0 && != userId`）与非当前用户 `uid / 100000` 候选，仅在筛选结果唯一时直返；否则回退 `chain.proceed()`。两侧均缺失即降级，互不阻塞。
2. **还原原生应用选择器（需重启 `ReloadPolicy.RESTART_HOST`）**：核查 [`MIOBoxModule`](../../../../hook/src/main/java/u9521/mioBox/hook/MIOBoxModule.kt) 与 [`ProcessRuntime`](../../../../hook/src/main/java/u9521/mioBox/hook/base/ProcessRuntime.kt) 确认 `onSystemServerStarting` 通过 `loadInitial()` 同步读配置并同步挂载 `boot` 插件，早于 `PackageManagerService.setPlatformPackage()`。新增 `Keys.Android.restoreNativeAppChooser` 与 [`RestoreNativeAppChooser`](../../../../hook/src/main/java/u9521/mioBox/hook/components/android/RestoreNativeAppChooser.kt)，Hook `PackageManagerServiceMifavor#commitPackageSettings_Chooser(String)` 直接返回原参（AOSP `ResolverActivity`），并同时 Deopt `PackageManagerService` 的 `setPlatformPackage` 与 `changeResolveActivityZTE`（防止开机 6 小时后 `CtsAlarm.onAlarm()` 调用后者时触发 ART 内联）。

## Alternatives considered

- **修改 `DoubleAnyApp` 过滤核心包**：实测在 `DoubleAnyApp` 中过滤权限控制器包名无效，且无法清理已写入 `doubleapp_package_name` 的残留记录或解决 Work/Clone Profile 下 `CrossProfileIntentFilter` 触发的 `ResolverActivity`；已确认不修改 `DoubleAnyApp`，仅依赖 `system_server` WM + PM 双防线即可解决。
- **把权限控制器放进 [`RestoreNativeShareSheet`](../../../../hook/src/main/java/u9521/mioBox/hook/components/android/RestoreNativeShareSheet.kt) 或复用 CTS 门控**：语义不同（分享菜单 vs 权限意图 vs 打开方式选择器），且 `RestoreNativeShareSheet` 对双开用户有副作用，拆为独立开关更清晰安全。
- **`RestoreNativeAppChooser` 运行时反射替换 `mResolveActivity`**：`setPlatformPackage()` 在开机同步挂载后才执行，直接拦截 `commitPackageSettings_Chooser` 零状态残留且无需热补丁 PMS 内部缓存。

## Consequences

- `Keys.Android` 新增两个开关，仅依赖 `system_server` WM + PM 双防线即可消除双开与多用户下的权限控制器弹窗，未改动 `DoubleAnyApp`。
- `RestoreNativeAppChooser` 还原“选择要使用的应用”（`ResolverActivity`），与拦截 `ACTION_CHOOSER` 的 `RestoreNativeShareSheet` 独立；启用或关闭前须重启设备。
- 2026-12-02 真机 NX769J（`RedMagicOS11.0.8MR6`）验证通过：权限控制器意图优化与原生应用选择器均工作正常。
