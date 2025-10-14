# Agent Note: RedMagic OS SystemUI AOSP 还原可行性评估

Status: proposed

## Problem

RedMagic OS（Android 14 / NX769J / `com.android.systemui.apk`）在 AOSP SystemUI 之上叠加了三层深度定制，若未来考虑将状态栏或下拉快捷设置（QS）进一步还原为原生 AOSP 形态，需先明确代码边界、残留组件与崩溃风险。本笔记为基于 JADX 静态分析的可行性评估记录， **近期暂不排期实施**。

## Proposal

基于 JADX 逆向结果，RedMagic SystemUI 定制分为三层：

1. **`com.zte.base.Adapt` 与 Feature 插件层**：通过 `Adapt.ZTE_STYLE` / `ClassAdaptor.enabled()` 门控布局与行为，并由 `ZteInitTrigger` 注册 66 个 `Feature` 子类（含风扇、刷新率、网速、屏下指纹等）。
2. **Dagger 绑定层**：替换通知面板与控制中心装配，使用 `MfvNotificationPanelViewController`、`super_notification_shade_mfv`、并行 `ControlCenter` 窗口，以及 `CentralSurfacesImpl.createDefaultQSFragment` → `MfvQSFragment`。
3. **AOSP 就地硬编码补丁**：`ShadeHeaderController.forceNotUseShadeHeader = true`、`QuickSettingsController.forceNotOpenQsDirectly = true`、`QSCustomizer.forceNotUseToolbar = true`、`LargeScreenUtils.* = false`、`StatusBarPipelineFlags.* = false`。

同时确认大量 AOSP 原生骨架仍保留在 APK 内：`QSFragmentStartable` 仍在 `FragmentService` 同时注册 `QSFragment` 与 `MfvQSFragment`；`QSFragmentComponent`、`qs_panel.xml`、`combined_qs_header.xml`、`QSTileViewImpl`、`FooterActionsViewBinder` 与 `status_bar_expanded_mfv.xml`（含 `qs_frame` / `qs_header_stub`）均完整存在；状态栏视图（`Clock`、`BatteryMeterView`、`StatusBarWifiView`/`MobileView`、`StatusIconContainer`）也仍挂在 `*Adapt` 门控之后。

据此将还原方案按风险分层评估（当前仅作技术储备，不安排开发）：

- **Tier 1（StatusBar AOSP 化，低-中难度）**：复用 `Deopt` 与按实例作用域覆盖 `ClassAdaptor.enabled()`（`BatteryMeterViewAdapt` / `ClockAdapt` / `StatusIconContainerAdapt` / `PhoneStatusBarViewAdapt`）；对 `StatusBarWifiViewAdapt` / `StatusBarMobileViewAdapt` 显式 hook 静态 `Adapt.ZTE_STYLE` 读取点；保持 `CoolingFansFeature` / `RefreshRateFeature` / `NetSpeedFeature` 独立可开关。
- **Tier 2（AOSP 经典 QS 与 Shade Header，中高难度，`RESTART_HOST`）**：禁用 ControlCenter（`use_control_panel = 0` 或 hook `isUseControlCenter`），将 `createDefaultQSFragment` 切回 `QSFragment`，覆写 `forceNotUseShadeHeader` / `forceNotOpenQsDirectly` / `forceNotUseToolbar`，禁用 `QSFactoryImplAdapt` / `BrightnessMirrorControllerAdapt` / `QSCustomizerAdapt`，修补 `MfvNotificationPanelViewController` 全高锁定与 `GaussBlur` 冲突，并拦截 `MultiThemeFeature.updateResourcesThemeChanged()`（避免其将 `R.id.brightness_slider` 强转为 `ToggleSliderView` 触发 `ClassCastException` 崩溃）。
- **Tier 3（替换 `super_notification_shade_mfv` 或全局置 `Adapt.ZTE_STYLE = false`，极高风险，明确否决）**：会破坏 RedMagic 锁屏、屏下指纹 UDFPS（`FingerprintUnderLcdFeature`）、AOD、`ChargingViewLayout` 与 `GaussBlur`。

## Alternatives considered

- **直接实施 Tier 3（全局禁用 `Adapt.ZTE_STYLE` 或整页替换 `super_notification_shade_mfv`）**：几乎摧毁全部专有硬件与锁屏交互（UDFPS、AOD、充电动画、模糊），维护成本等同重做系统界面；若有完整原生诉求应直接使用 AOSP/LineageOS ROM，否决。
- **近期立即立项实现 Tier 2**：涉及 Dagger 装配、系统主题回调与模糊层深层耦合，跨小版本维护压力大，而当前主线聚焦现有功能热更与稳定性，故暂不排期。

## Acceptance criteria

- 仅作后续立项参考；若未来启动 Tier 1 或 Tier 2：
    - 实施前须在目标固件（NX769J / Android 14）核验所有目标类/方法签名，混淆符号须接入 `DexQueries`。
    - Tier 1 须支持按开关独立启停且不破坏风扇、刷新率、网速等特色状态栏图标。
    - Tier 2 须在真机通过锁屏解锁、亮暗主题切换（无 `MultiThemeFeature` `ClassCastException`）与 QS 展开/折叠/自定义回归。

## Risks

- **宿主崩溃与主题耦合**：Tier 2 若遗漏 `MultiThemeFeature.updateResourcesThemeChanged()` 或 `GaussBlur` 冲突点，切换深浅色或下拉面板时会导致 SystemUI 连续崩溃。
- **静态 `ZTE_STYLE` 内联遗漏**：Tier 1 中 `StatusBarWifiViewAdapt` / `StatusBarMobileViewAdapt` 存在静态字段读取，若缺 `Deopt` 或覆写不完整，可能造成图标布局错位。
- **评估时效性**：以上结论仅基于当前 NX769J Android 14 `com.android.systemui.apk` 的 JADX 静态反编译，未经过真机挂载验证，跨版本升级需重新核验。
