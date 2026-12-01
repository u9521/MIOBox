# 兼容性与实测机型表

> [English](compatibility.en.md)

MIOBox 最低运行要求为 **Android 14+** 与支持 libxposed API 101+ / 102 的框架（如 LSPosed），主要面向 **RedMagic OS** 与 **MyOS**（ **Android 14**）适配与维护。APK 仅可在 Android 12L+（`minSdk = 32`）上安装以预览界面，Hook 功能需 Android 14+；其他系统的功能可用性以本机反混淆扫描结果与实际测试为准。

本页仅列出已记录的设备与系统版本，各项功能的详细实测结果请点击对应测试报告查看。

## 已实测设备列表

| 机型（代号）           | 系统        | 系统版本                     | 内部版本                    | Android             | 总体状态                                       | 详细报告                                                                        |
|:-----------------------|:------------|:-----------------------------|:----------------------------|:--------------------|:-----------------------------------------------|:--------------------------------------------------------------------------------|
| 红魔 9 Pro（`NX769J`） | RedMagic OS | `RedMagicOS11.0.8MR6`        | `GEN_CN_NX769SV3.0.0B08MR6` | Android 16 (API 36) | 74/75 项实测正常（1 项部分异常） | [NX769J_RedMagicOS11.0.8MR6.md](../compatibility/NX769J_RedMagicOS11.0.8MR6.md) |
| 红魔 9 Pro（`NX769J`） | RedMagic OS | `RedMagicOS9.5.25_NX769J_NY` | `GEN_CN_NX769SV1.5.0B25`    | Android 14 (API 34) | 73/73 项全部实测通过                           | [NX769J_RedMagicOS9.5.25.md](../compatibility/NX769J_RedMagicOS9.5.25.md)       |
