# 设备二进制提取清单

离线逆向与 Hook 适配的标准提取目标清单。所有路径均按设备实际安装路径动态查询（`pm path <package>`），不硬编码厂商分区路径。

## 一、核心作用域 APK（默认提取，对应 [scope.list](../hook/src/main/resources/META-INF/xposed/scope.list)）

提取后统一保存至 `<snapshot>/apps/<packageName>.apk`。

| 包名                               | 对应作用域   | 说明                                   |
|:-----------------------------------|:-------------|:---------------------------------------|
| `com.android.systemui`             | SystemUI     | 状态栏、控制中心、通知栏、锁屏         |
| `com.android.settings`             | 设置         | 电池、WLAN、隐私与系统设置             |
| `com.android.packageinstaller`     | 应用安装程序 | 纯净模式、APK 扫描、CTS 模式           |
| `com.android.permissioncontroller` | 权限控制器   | 权限弹窗与安全提示                     |
| `com.android.nfc`                  | NFC          | NFC 相关行为                           |
| `cn.nubia.filebrowser`             | 文件管理     | 文件管理器界面与行为                   |
| `com.zte.cn.doubleapp`             | 应用分身     | 应用双开限制与列表                     |
| `com.zte.mifavor.launcher`         | 桌面         | 桌面布局、手势与交互                   |
| `com.zte.zdm`                      | 系统更新     | 系统更新与 MO 身份相关逻辑             |
| `com.zte.recommend`                | 情景智能推荐 | 推荐/拦截与跳转分析                    |

## 二、核心 Framework（默认提取）

提取后保存至 `<snapshot>/framework/`。

| 设备路径                                            | 本地文件名           | 说明                                       |
|:----------------------------------------------------|:---------------------|:-------------------------------------------|
| `/system/framework/framework.jar`                   | `framework.jar`      | Android 框架核心类（`system` 作用域）      |
| `/system/framework/services.jar`                    | `services.jar`       | `system_server` 核心服务                   |
| `/system/framework/framework-res.apk`               | `framework-res.apk`  | 系统框架资源 ID 与配置                     |
| `/apex/com.android.wifi/javalib/framework-wifi.jar` | `framework-wifi.jar`      | Wi-Fi 框架类（路径按设备实际 `find` 定位）       |
| `/apex/com.android.wifi/javalib/service-wifi.jar`   | `service-wifi.jar`        | Wi-Fi 服务类（热点 BSSID、国家码等）             |
| `/apex/com.android.bt/javalib/framework-bluetooth.jar` | `framework-bluetooth.jar` | 蓝牙框架类（Android 16+ 位于 `com.android.bt`） |
| `/apex/com.android.bt/javalib/service-bluetooth.jar` | `service-bluetooth.jar`   | 蓝牙服务类（飞行模式保持等；路径按实际 `find`） |

## 三、按需附加系统应用（可选提取）

仅在分析蓝牙服务、遥测拦截、埋点或厂商外围服务时按需补充，建议统一按包名命名保存至 `<snapshot>/apps/<packageName>.apk`：

| 包名                   | 用途                     |
|:-----------------------|:-------------------------|
| `com.android.bluetooth` | 蓝牙协议栈应用（位于 APEX） |
| `com.zte.analytics`    | 埋点/遥测服务分析        |
| `com.zte.device.state` | 设备状态上报服务分析     |
| `cn.nubia.healthy`     | 系统健康检测常驻服务分析 |

## 四、设备元信息与 `props.txt`（写入 `<snapshot>/DEVICE.md` 与 `<snapshot>/props.txt`）

- **`DEVICE.md`**：提取并记录以下基础非敏感属性：
    - `ro.product.manufacturer` / `ro.product.brand`
    - `ro.product.model` / `ro.product.device`
    - `ro.build.display.id`
    - `ro.build.version.release` / `ro.build.version.sdk`
    - `ro.build.version.incremental`
- **`props.txt`（优先 `su` 提取，必须经脚本脱敏）**：提取前先检查 `adb shell "su -c id"`；具备 `uid=0` 时通过 `adb shell "su -c getprop" | tr -d '\r' | python3 tools/sanitize_props.py --report > <snapshot>/props.txt` 采集，并用 `python3 tools/sanitize_props.py --check <snapshot>/props.txt` 复核。若 `shell` 未获 `su` 权限，须 **暂停提取并建议用户授予 `shell` `su` 权限**。脚本会自动将序列号（`ro.serialno` / `ro.boot.serialno`）、硬件 UID（`ro.boot.emmcid` 等）、通信/运营商标识（IMEI/MEID/IMSI/ICCID/`gsm.*operator*`）、网络与 ADB 密钥（`persist.adb.wifi.guid`、`persist.netd.stable_secret`、MAC、`net.hostname`、`net.bt.name`）及跨属性残留敏感值替换为 `[REDACTED]`。

## 五、严禁默认提取的敏感项

下列文件含敏感信息， **默认绝不提取**；仅在明确要求排查故障时临时拉取，验证完成后 **立即删除**：

- `/data/adb/lspd/config/modules_config.db`（及任何 `/data/adb/**` 数据库）
- `/data/adb/lspd/log/**`、`recent_modules.log`、任何 `logcat` 或异常转储
