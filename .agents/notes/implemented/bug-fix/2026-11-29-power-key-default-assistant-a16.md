# Agent Note: Android 16 长按电源键启动默认数字助理

Status: implemented

## Problem

1. MIOBox「长按电源键启动默认数字助理」（`android` 作用域，[`PowerLongPressWakeup`](../../../../hook/src/main/java/u9521/mioBox/hook/components/android/PowerLongPressWakeup.kt)）在 RedMagicOS 11.0.8MR6（Android 16）真机失效，A14 正常。本机 `ro.vendor.feature.zte_feature_gms_international=false` → `PhoneWindowManagerZteHook` 把原生 behavior 设为 4（`LONG_PRESS_POWER_GO_TO_VOICE_ASSIST`）。`PowerLongPressWakeup` 已把 4 改写为 5，请求进入 `launchAssistAction → SearchManager.launchAssist → StatusBarManagerInternal.startAssist → SystemUI AssistManager.startAssist`。但 A16 国内版 `AssistManager.startAssist` 首句无条件调用 `AssistManagerAdapt.handleStartAssist`：本机 `enabled()=true`、`mfvAbroadEnabled()=false`，它向 `com.zte.aiassistant` 广播 `event_Home_Longpressed` 并 `return true`，且 `getAssistInfoForUser` 把组件重写为 `com.zte.halo.app/.help.VoiceSettings`，AOSP 默认助理路径永不执行。手势功能正常，正因其在 SystemUI 作用域额外中和了这两个方法；而 `PowerLongPressWakeup` 运行在 system_server，够不到 SystemUI 的
   Adapt。

2. 系统设置「强制显示『快捷唤醒 Google 语音助手』入口」的开关与 OEM 长按开关脱节。A16 `PhoneWindowManagerZteHook.initVoiceAssistStatus` 在 `ZTE_POWER_TO_VOICEASSIST == 1` 时读取 `Settings.System "voice_assistant_powerkey_control_halo"`（默认 1），而设置页 `WakeupGoogleAssistantActivity` 的 `getWakeupGoogleAssistantStatus` / `onSwitchChanged` 只读写 `"voice_assistant_powerkey_control"`（国内默认 0）。更关键的是卸载 OEM 助理后 `mPkgReceiver` 只调 `setNotStartVoice()`，并不把静态 `ZTE_POWER_TO_VOICEASSIST` 清零，框架仍继续读 halo 键；因此按包存在性判断写入哪把钥匙会在卸载瞬间失效。重启后 OEM 包不存在时 `initBehavior` 又退回读 `Settings.Global "power_button_long_press"`，只改 System 键同样无效。

## Decision

1. [`GestureDefaultDigitalAssist`](../../../../hook/src/main/java/u9521/mioBox/hook/components/systemui/GestureDefaultDigitalAssist.kt)：`configSpec` / `isEnabled` 纳入 `Keys.Android.longPowerKeyWakeupAssist`（任一开关开启即挂载）；`getAssistInfoForUser` 返回原始组件；`handleStartAssist` 对电源键调用（`invocation_type == 6`）返回 `false` 放行原生流程，手势开关开启时对所有调用返回 `false`（保持原行为），否则 `chain.proceed()` 保持 OEM 行为。用 `invocation_type` 区分，使「仅开电源键」时不改变手势路径。
2. [`PowerLongPressWakeup`](../../../../hook/src/main/java/u9521/mioBox/hook/components/android/PowerLongPressWakeup.kt)：保持 behavior 4→5（默认助理已配置时）。反优化在本机无实际作用，插件内的 `Deopt.methods` 调用已全部移除，生效只依赖 `ctx.hook(getResolvedLongPressOnPowerBehavior)`。
3. [`ForceShowGaShortcutSwitch`](../../../../hook/src/main/java/u9521/mioBox/hook/components/settings/ForceShowGaShortcutSwitch.kt)：不再按 SDK / GMS / 包存在性分支，`onSwitchChanged` 在调用原方法后无条件同时写 `voice_assistant_powerkey_control`、`voice_assistant_powerkey_control_halo` 和 AOSP 回退键 `Settings.Global "power_button_long_press"`（开=5，关=1）；getter 依次读取 halo 键、非 halo 键、Global 键，保证 OEM 助理安装、热卸载、重启后无 OEM 包三种状态下列表开关与真实长按一致。
4. 跨作用域开关的通用契约见 [proposed architecture note](../../proposed/architecture/2026-11-29-cross-scope-feature-gating.md)。

## Alternatives considered

- **默认助理 key 改为 voice_interaction_service / RoleManager**：证伪。A16 `AssistUtils.getAssistComponentForUser` 仍读 Secure `"assistant"`；手势功能可用反证其可解析。用户所见的「两把 key」是 Secure `assistant` 与 OEM 电源开关 System `voice_assistant_powerkey_control(_halo)` 的预期差异。
- **原生 behavior=5 使 hook 的 ==4 不命中**：证伪。gms_international=false → 国内 halo/aiassistant 分支 → behavior=4。
- **在 system_server 直接解析助理并启动以绕过 SystemUI**：需自行复制 `AssistManager` 的 voice-interaction/activity 分支，回归面大，否决。
- **`handleStartAssist` 无条件下调所有调用**：会在只开电源键时改变手势的助理选择，故用 `invocation_type` 限定。
- **在 system_server 改 `PhoneWindowManagerZteHook.initVoiceAssistStatus` 读非 halo 键**：会改变 OEM 默认值（halo 键默认 1、非 halo 键默认 0），并让框架逻辑与 OEM 现有观察者脱节；设置侧作为写入方同步更安全，否决。
- **按 SDK / GMS / 包存在性决定只写 halo 键**：已否决。包存在性无法反映 `ZTE_POWER_TO_VOICEASSIST` 的运行时状态（卸载只调 `setNotStartVoice()` 不清零），卸载后会继续只写非 halo 键而框架仍读 halo 键；多写一把未被当前分支读取的键没有副作用，简单可靠优先。

## Consequences

- Adapt 中和发生在 SystemUI 进程；仅开电源键时只放行电源键调用，手势路径不变。`AssistManager.getAssistInfoForUser` 仅由 `getAssistInfo()` 在 `startAssist` 内调用，且非电源调用会先被 `handleStartAssist` 短路，故对非电源入口无副作用。
- 设置入口开关现在同时维护 halo 键、非 halo 键与 `power_button_long_press`：OEM 助理安装、热卸载、重启后无 OEM 包三种状态都由同一开关控制；A14 与 GMS International 构建未被条件分支排除，多写键无害。
- 边界：默认助理为空或 OEM 语音包缺失时 behavior 可能不是 4，仍需按真机 `settings get` 结果放宽门限；本次 2026-11-29 复测目标场景通过。
- 2026-11-29 真机复测通过：长按电源键、设置入口（含卸载 OEM 助理）与桌面两项均正常。
