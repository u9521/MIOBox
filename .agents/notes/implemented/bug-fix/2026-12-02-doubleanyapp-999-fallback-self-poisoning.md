# Agent Note: 修复「允许双开任意应用」999→0 回退自污染与重启清理系统应用双开

Status: implemented

## Problem

原 [`DoubleAnyApp`](../../../../hook/src/main/java/u9521/mioBox/hook/components/doubleapp/DoubleAnyApp.kt) 在 `UpdateUtils#getSupportApps()` 中直接返回 `getInstalledPackages(0)` 的全量包名，导致四类连锁缺陷：

1. **999→0 PM 回退自污染**：`com.zte.cn.doubleapp` 将含自身与核心系统包在内的 300+ 包名写入 `Settings.Global["doubleapp_package_name"]`。在 RedMagicOS 11（Android 16）上，`android.app.ApplicationPackageManagerMifavor` 新增了默认开启的 `needFallbackForDoubleLayInner(Context, String, int)` 静态判定——当 `Settings.Global["doubleapp_package_name"]` 通过 `String.contains(callingPackage)` 匹配到 `com.zte.cn.doubleapp` 时，其自身的 user 999 PM 查询（`Utils.isPackageInstalled`、`DoubleAppResolverActivity`、`AppsHelper` 等）会被静默回退到 user 0，造成双开状态误判与启动异常，并波及其他 user 0 系统进程。
2. **黑名单分支与越界漏项**：启用 `USE_DOUBLE_SUPPORT_BLACK_LIST_FEATURE_OPENED` 时会走 `getSupportAppsUsingBlackList` 分支（且原厂循环存在 `size() - 1` 漏项）。
3. **新装应用无法即时回退**：开机后新安装的三方应用未及时同步到 `Settings.Global["doubleapp_package_name"]` 与 `mDoubleAppPackageNames` 缓存。
4. **重启丢失已双开系统桌面应用**：`BootReceiver` → `UnInstallSystemAppsWorker` → `UpdateUtils.uninstallUnsupportSystemApps()` 在每次开机时卸载 user 999 中不在 `Utils.getSystemAppWhiteList()` 内的 `FLAG_SYSTEM` 应用。

## Decision

保持 [`DoubleAnyApp`](../../../../hook/src/main/java/u9521/mioBox/hook/components/doubleapp/DoubleAnyApp.kt) 在 [`DoubleAppHook`](../../../../hook/src/main/java/u9521/mioBox/hook/components/doubleapp/DoubleAppHook.kt)（`com.zte.cn.doubleapp`）单作用域、`ReloadPolicy.HOT` 与零 DexKit 架构下，实施四层修复：

1. **精准过滤可双开桌面应用**：同时 Hook `UpdateUtils#getSupportApps()` 与存在时的 `getSupportAppsUsingBlackList()` / `getSupportAppsUsingBlackList(List)`。`collectSupportedApps(context)` 改用 `MAIN`+`LAUNCHER` `queryIntentActivities` 仅收集已启用且具桌面入口的包名，严格剔除包含 `"com.zte.cn.doubleapp"` 子串及 `EXCLUDED_CORE_PACKAGES`（系统核心框架、设置、SystemUI、桌面、权限控制器、安装器、WebView、GMS/GSF 等），去重排序返回确定性列表；异常或 `mContext == null` 时记录 `HookLog.w` 并回退原逻辑。
2. **阻断进程内 999→0 回退**：探测 `ApplicationPackageManagerMifavor#needFallbackForDoubleLayInner(Context, String, int)`，挂载前执行 `Deopt.all` 防止内联进同类 15 个 `*_DoubleApp` 调用方；当 `callingPackage == "com.zte.cn.doubleapp"` 或 `Process.myUid() / 100_000 != 999` 时直接返回 `false`。
3. **脏配置自愈与即时同步**：生成确定性列表后在 `syncDoubleAppSettings` 中比对 `Settings.Global["doubleapp_package_name"]` 与 `apps.toString()`，不一致时写回并反射重置静态字段 `ApplicationPackageManagerMifavor.mDoubleAppPackageNames = ""`，立即清除历史污染并使新装应用首次双开即生效。
4. **开机清理时保护可双开系统应用**：对 `UpdateUtils#uninstallUnsupportSystemApps()` 做 `Deopt.method` 并用 `ThreadLocal`（`inUninstallSystemApps` + `protectedAppsCache`）在方法进入时缓存 `collectSupportedApps` 集合、`finally` 对称清理；Hook `ApplicationPackageManager#deletePackageAsUser`，仅在处于 `uninstallUnsupportSystemApps` 调用栈且 `userId == 999`、包名属于受保护桌面应用时跳过删除，保留无桌面入口系统杂包清理与基建包修复逻辑，且不影响用户手动关闭双开。

## Alternatives considered

- **扩展作用域到 `android` / 全局进程清理 `mForceNoFallback`**：扩大作用域并增加跨进程配置分发复杂度；在 `com.zte.cn.doubleapp` 源头净化 `doubleapp_package_name` 并在本进程拦截 `needFallbackForDoubleLayInner` 即可自愈并消除污染，无需跨作用域。
- **直接空置 `UpdateUtils#uninstallUnsupportSystemApps()`**：会连带破坏该方法后半段对 user 999 缺失基建白名单包的修复安装，且无法清理无桌面入口的系统杂包，故改为在 `deletePackageAsUser` 精确拦截受保护应用。
- **在 `needFallbackForDoubleLayInner` 中使用 `Binder.getCallingUid()`**：本地非 IPC 调用与入站 Binder 调用中语义不可靠，改用 `Process.myUid() / 100_000 != 999` 与 `callingPackage` 判定。

## Consequences

- 彻底消除 `com.zte.cn.doubleapp` 自身的 999→0 回退污染及旧版脏数据影响，新装三方应用与已双开系统桌面应用在重启后均保持可用。
- 仅拦截具启用状态 `MAIN`+`LAUNCHER` 入口的非核心包；无桌面入口的系统组件仍由原厂机制拒绝或清理。
- 若后续 ROM 重命名 `ApplicationPackageManagerMifavor#needFallbackForDoubleLayInner` 或变更 `mDoubleAppPackageNames` 字段名，需同步更新探测名称。
