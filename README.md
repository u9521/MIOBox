# MIOBox

> [English](README.en.md)

面向 **RedMagic OS** 与 **MyOS** 的开源 LSPosed 模块，基于 libxposed API 102 与 Jetpack Compose 构建，提供系统框架、系统界面、桌面、安装程序、系统设置及系统更新等作用域的功能增强、离线 DexKit 反混淆与设备诊断。

## 兼容性与使用须知

- **目标系统**：RedMagic OS 11 / MyOS（**Android 16**）；**已停止支持 RedMagic OS 9（Android 14）**。已实测机型、历史归档与逐项测试结果请参阅[兼容性与实测机型表](docs/guide/compatibility.md)。
- **最低环境要求**：Hook 功能仅支持 **Android 16**（APK 可在 Android 12L+ / `minSdk = 32` 安装以预览界面），并需支持 libxposed API 101+ / 102 的框架（如 LSPosed）。
- **Root 权限（可选）**：仅用于应用内一键重启作用域进程；未授予 Root 仍可正常修改配置并通过手动重启宿主进程生效。

使用前请注意：

1. 修改系统框架与系统应用存在兼容性风险，启用不熟悉的功能前请留意应用内说明并备份重要数据。
2. 各功能在非已测系统版本上的可用性以本机反混淆扫描结果与实测为准；系统大版本升级后请在 MIOBox 首页查看反混淆表状态，必要时在设置中强制重建。
3. 本项目仅供学习交流与个人定制使用，请勿用于任何违法或商业用途。

## 功能与作用域

下表列出模块默认声明的作用域，点击「详细功能」可查看各作用域完整配置项与生效方式：

| 作用域       | 包名 / 进程                                | 概要                                                                                        | 详细功能                                        |
|:-------------|:-------------------------------------------|:--------------------------------------------------------------------------------------------|:------------------------------------------------|
| 系统框架     | `android`（`system`）                      | 截屏限制解除、电源键助理、安装器与权限/分享/选择器还原、遥测拦截、通知、小窗、音量阶数、飞行模式与 WLAN | [查看详情](docs/guide/features.md#系统框架)     |
| 系统界面     | `com.android.systemui`                     | 自定义时钟、AOSP 通知/手势导航与 PiP2、双排网速、状态栏与电池图标、快捷设置、锁屏禁指纹与充电波纹       | [查看详情](docs/guide/features.md#系统界面)     |
| 应用安装程序 | `com.android.packageinstaller`             | 隐藏纯净模式、跳过安全检测、原生 CTS 安装界面                                                           | [查看详情](docs/guide/features.md#应用安装程序) |
| 桌面         | `com.zte.mifavor.launcher`                 | 伪装可调大小、显示黑名单、移除未成年人图标、底部角落助理、预测返回缩放修复、抽屉 AOSP 背景蒙层、修复最近任务壁纸黑屏与最近任务隐藏默认桌面 | [查看详情](docs/guide/features.md#桌面)         |
| 系统设置     | `com.android.settings`                     | USB 安装跳过验证、显示语音助手与滑动呼出开关、WLAN 分享显示密码、时间最大年份覆盖                       | [查看详情](docs/guide/features.md#系统设置)     |
| 系统更新     | `com.zte.zdm`                              | 拦截系统更新、记录更新信息、逐项伪装设备与 MO 上报信息                                      | [查看详情](docs/guide/features.md#系统更新)     |
| 情景智能推荐 | `com.zte.recommend`                        | 协同解除第 4 个及以上小窗挂起浮窗图标数量上限                                               | [查看详情](docs/guide/features.md#情景智能推荐) |
| 其他系统组件 | `com.android.permissioncontroller` 等 4 项 | 允许第三方默认桌面、NFC 静音、应用双开限制解除、MTP 浏览与根名定制                          | [查看详情](docs/guide/features.md#其他系统组件) |

## 下载与安装

- **正式版**：前往 [GitHub Releases](https://github.com/u9521/MIOBox/releases) 下载 `arm64-v8a` APK（`x86_64` 构建可从 GitHub Actions CI 产物获取）。
- **开发构建**：可从 [GitHub Actions](https://github.com/u9521/MIOBox/actions/workflows/build.yml) 获取最新 CI 构建产物。

安装与启用步骤：

1. 安装 MIOBox APK，并在 LSPosed 管理器中启用模块、勾选所需作用域。
2. 首次启动 MIOBox 时会自动执行离线 DexKit 反混淆扫描，等待首页「反混淆表」状态就绪即可。
3. 在对应作用域页面开启所需功能；大部分功能支持即时热重载，需重启宿主或重启设备的选项会在应用内标明（在配置页顶栏开启 **帮助模式**点击任意项可查看详细生效方式与反混淆依赖）。
4. 可在 **设置** 中通过 JSON 备份与恢复全部配置，或在首页点击运行状态与 SU 权限卡片查看框架与 Root 诊断。

## 排错与反馈

提交问题前请先排查并准备以下信息：

1. 确认目标作用域已在 LSPosed 中勾选，并已按选项提示重启宿主进程或设备。
2. 若涉及功能失效或新版本适配，请在 MIOBox 首页检查「反混淆表」状态—— **长按「反混淆表」** 可直接复制完整 JSON， **长按「模块版本」** 可直接复制版本号。
3. 按[抓日志指南](docs/guide/logging.md)开启 `logcat` 与模块调试日志，在问题复现成功后从 LSPosed 管理器导出日志，并前往 [GitHub Issues](https://github.com/u9521/MIOBox/issues) 按模板提交反馈。

## 开发与构建

完整文档请参阅[开发与构建指南](docs/dev/README.md)。

## 致谢

- [WooBoxForRedmagicOS](https://github.com/u9521/WooBoxForRedmagicOS)
- [DisableFlagSecure](https://github.com/LSPosed/DisableFlagSecure)
- [DexKit](https://github.com/LuckyPray/DexKit)

## 开源协议

本项目基于 [GPL-3.0-or-later](LICENSE) 协议开源。
