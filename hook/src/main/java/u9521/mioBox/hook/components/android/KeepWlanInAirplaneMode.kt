package u9521.mioBox.hook.components.android

import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

object KeepWlanInAirplaneMode : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "KeepWlanInAirplaneMode"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Android.airplaneModeKeepWlan)

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Android.airplaneModeKeepWlan]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        WifiServiceLoader.withClassLoader(ctx, id) { loader ->
            val storeCls =
                HookHelpers.clazz(loader, "com.android.server.wifi.WifiSettingsStore") ?: return@withClassLoader
            val isAirplaneSensitive = HookHelpers.method(loader, storeCls.name, "isAirplaneSensitive")
                ?: return@withClassLoader
            val airplaneModeOnField = runCatching {
                storeCls.getDeclaredField("mAirplaneModeOn").apply { isAccessible = true }
            }.getOrNull()
            val getPersistedAirplaneModeOn = HookHelpers.method(loader, storeCls.name, "getPersistedAirplaneModeOn")

            // Allow one recovery pass when exiting airplane mode after hot-enabling mid-flight.
            ctx.hook(isAirplaneSensitive).intercept { chain ->
                airplaneModeOnField != null && getPersistedAirplaneModeOn != null && runCatching {
                    val latchedOn = (airplaneModeOnField.get(chain.thisObject) as? Boolean) == true
                    val persistedOn = (getPersistedAirplaneModeOn.invoke(chain.thisObject) as? Boolean) == true
                    latchedOn && !persistedOn
                }.getOrDefault(false)
            }

            Deopt.method(ctx.module, loader, storeCls.name, "updateAirplaneModeTracker")
            Deopt.method(ctx.module, loader, "com.android.server.wifi.ActiveModeWarden\$2", "onReceive")
            Deopt.method(ctx.module, loader, "com.android.server.wifi.WifiServiceUtils", "doAirplaneModChange")
        }
    }
}
