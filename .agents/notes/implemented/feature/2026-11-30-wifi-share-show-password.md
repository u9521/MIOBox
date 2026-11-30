# Agent Note: 系统设置 WLAN 分享界面显示密码（A16）

Status: implemented

## Problem

Android 16（RedMagic OS 11 / API 36）的 AOSP 分享页 `com.android.settings.wifi.dpp.WifiDppQrCodeGeneratorFragment#onViewCreated` 会把明文密码写入布局内的密码视图（文案沿用原生「WLAN 密码：%s」/「Wi-Fi password: %s」），随后强制把该视图设为 `GONE`，用户看不到也无法复制密码。

## Decision

新增 [`WifiShareShowPassword`](../../../../hook/src/main/java/u9521/mioBox/hook/components/settings/WifiShareShowPassword.kt)（`com.android.settings`、键 `Settings.wifiShareShowPassword`、默认 `HOT` 热重载）：hook 该 `onViewCreated(View, Bundle)`，在 `chain.proceed()` 后按运行时资源名（优先 `context.packageName`，回退 `com.android.settings`）解析 `id/password`，不硬编码 `R.id`、无需 DexKit；仅当视图文本非空时把密码视图 `VISIBLE` 并 `setTextIsSelectable(true)`。文本为空（开放网络 / OWE 不调用 `setText`）时保持 `GONE`。视图类型沿用工程既有的密码视图组件，已在 `SettingsHook` 的 `plugins` 末尾注册。

## Alternatives considered

- 改密码文本 / 加一键复制按钮 / 自实现剪贴板：超出「极简原生」目标并引入维护面，否决；保留原生文案，仅开放长按选择复制。
- 硬编码 `R.id.password`：跨 ROM 不稳，统一用运行时资源名解析。
- 单独覆盖 A16 ZTE 独立热点弹层 `HotspotQrcodeActivity`：与本页无复用、改动面更大，本次不覆盖（普通 WLAN 分享与复用该页的路径已生效）。
- 改 `StandardWifiEntry.canShare()`：源码核实 A16 已用 `WifiInfo.SECURITY_TYPE_*`，`SECURITY_TYPE_SAE=4` 已在 `{0,1,2,4,6}` 白名单内，纯 WPA3-SAE 原生即可分享，无需改。
- 改鉴权 / `FLAG_SECURE` / 截屏策略：非本功能目标，否决。

## Consequences

- 仅覆盖 AOSP `WifiDppQrCodeGeneratorFragment`；A16 ZTE 独立热点弹层 `HotspotQrcodeActivity` 不在覆盖范围。
- 复用原生布局（已含 `textIsSelectable="true"`），不改密码文本、不注入剪贴板逻辑；开关走热重载，关闭即撤 hook。
- 2026-11-30 真机验证通过：NX769J / RedMagicOS 11.0.8MR6 / Android 16，WLAN 二维码分享页正常显示明文密码，长按可选择复制。
