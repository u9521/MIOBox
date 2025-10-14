package u9521.mioBox.hook.components.android

import android.net.MacAddress
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.ReadOnlySignal

object PinApBssid : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "PinApBssid"
    override val configSpec: ConfigSpec<ConfigSnapshot> = hotKeyedConfigSpec(
        Keys.Android.pinApBssid,
        Keys.Android.pinApBssidSet,
    )

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Android.pinApBssid]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        WifiServiceLoader.withClassLoader(ctx, id) { loader ->
            val wifiNativeName = "com.android.server.wifi.WifiNative"
            val setApMac = HookHelpers.method(
                loader,
                wifiNativeName,
                "setApMacAddress",
                String::class.java,
                MacAddress::class.java,
            )
            val isApSetMacSupported =
                HookHelpers.method(loader, wifiNativeName, "isApSetMacAddressSupported", String::class.java)
            val resetApMac =
                HookHelpers.method(loader, wifiNativeName, "resetApMacToFactoryMacAddress", String::class.java)

            setApMac?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val mac = parseMacAddress(config.value[Keys.Android.pinApBssidSet])
                    if (mac != null) chain.proceed(arrayOf(chain.getArg(0), mac)) else chain.proceed()
                }
            }

            // Keep pinned BSSID when SoftAp attempts to reset back to the factory MAC.
            if (resetApMac != null && setApMac != null) {
                ctx.hook(resetApMac).intercept { chain ->
                    val mac =
                        parseMacAddress(config.value[Keys.Android.pinApBssidSet]) ?: return@intercept chain.proceed()
                    val iface = chain.getArg(0) as? String ?: return@intercept chain.proceed()
                    val native = chain.thisObject ?: return@intercept chain.proceed()
                    val supported = isApSetMacSupported == null ||
                        (runCatching { isApSetMacSupported.invoke(native, iface) as? Boolean }.getOrNull() ?: true)
                    if (!supported) return@intercept chain.proceed()
                    runCatching { setApMac.invoke(native, iface, mac) as? Boolean }
                        .onFailure { HookLog.w(id, "reset_ap_mac_override_failed", it) }
                        .getOrNull()
                        ?: chain.proceed()
                }
            }

            Deopt.methods(ctx.module, loader, "com.android.server.wifi.SoftApManager", "setMacAddress", "startSoftAp")
        }
    }
}
