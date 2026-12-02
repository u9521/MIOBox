# Agent Note: 共享进程中非首包 onPackageReady 挂载与 processes 过滤契约

Status: implemented

## Problem

`cn.nubia.filebrowser`（MTP 服务宿主）在清单中声明 `android:sharedUserId="android.media"` 与 `android:process="android.process.media"`。设备开机时，同属 `android.media` UID 的系统媒体组件更早启动并占用 `android.process.media` 进程；随后 `cn.nubia.filebrowser` 加载进该已存活进程时，LSPosed 回调 `onPackageReady` 的 `param.isFirstPackage` 为 `false`。

此前 [`MIOBoxModule`](../../../../hook/src/main/java/u9521/mioBox/hook/MIOBoxModule.kt) 在 `onPackageReady` 入口直接执行 `if (!param.isFirstPackage) return`，导致开机阶段仅打印 `module_loaded` 而完全跳过 `MtpHook` 挂载；仅在用户强行停止作用域后由 `cn.nubia.filebrowser` 率先拉起新进程时才偶发满足 `isFirstPackage == true` 生效。

## Decision

1. **进程级 `system_server` 守卫替代全局首包拦截**：
    - [`MIOBoxModule`](../../../../hook/src/main/java/u9521/mioBox/hook/MIOBoxModule.kt) 在 `onModuleLoaded` 中以 `@Volatile` 记录 `isSystemServer` 与 `processName`。
    - `onPackageReady` 改为仅跳过 `isSystemServer`（防止 `system_server` 通过 `createPackageContext(..., CONTEXT_INCLUDE_CODE)` 加载应用包时误挂载），并将 `isFirstPackage` 透传给 `install(...)`；同时用 `synchronized(runtimes)` 保护多包/多线程回调下的 `ProcessRuntime` 启停。
2. **收紧 [`AppHook.processes`](../../../../hook/src/main/java/u9521/mioBox/hook/base/AppHook.kt) 与 [`HookRegistry.forPackage`](../../../../hook/src/main/java/u9521/mioBox/hook/base/HookRegistry.kt) 过滤契约**：
    - 声明非空 `processes` 时，要求 `processName in hook.processes`，允许共享进程中 `isFirstPackage == false` 时挂载；
    - `processes` 为空（默认）时，仍要求 `isFirstPackage == true`，防止某个作用域进程（如 `com.android.settings`）因 `createPackageContext` 加载其他作用域包（如 `com.android.systemui`）而误挂载对方 Hook。
3. **显式声明 MTP 共享进程**：[`MtpHook`](../../../../hook/src/main/java/u9521/mioBox/hook/components/filebrowser/MtpHook.kt) 声明 `processes = listOf("android.process.media")`。

## Alternatives considered

- **直接删除 `!param.isFirstPackage` 检查且不引入 `processes` 契约**：会导致任意已激活作用域通过 `createPackageContext(..., CONTEXT_INCLUDE_CODE)` 加载另一个目标包时跨进程误挂载后者全部 Hook（如在 `system_server` 或 `settings` 中挂载 `systemui` 插件），否决。
- **修改 `scope.list` 引入媒体提供者包名**：`scope.list` 属于受保护文件且 `cn.nubia.filebrowser` 已在作用域内，LSPosed 开机时已将模块注入 `android.process.media`，根因在于模块侧丢弃了 `isFirstPackage == false` 回调，故无需改动 `scope.list`。

## Consequences

- 新增或迁移运行在跨包共享进程、或可能以 `isFirstPackage == false` 加载的 `AppHook` 时，必须显式覆写 `processes` 白名单并核对目标 APK 清单中的 `android:process`。
- 普通单进程作用域保持 `processes = emptyList()`，继续受 `isFirstPackage == true` 保护，免受跨包上下文加载误触。
