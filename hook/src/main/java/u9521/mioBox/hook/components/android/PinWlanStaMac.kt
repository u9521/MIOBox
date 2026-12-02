package u9521.mioBox.hook.components.android

import android.net.MacAddress
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.ReadOnlySignal

object PinWlanStaMac : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "PinWlanStaMac"
    override val configSpec: ConfigSpec<ConfigSnapshot> = hotKeyedConfigSpec(
        Keys.Android.pinStaMac,
        Keys.Android.pinStaMacSet,
    )

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Android.pinStaMac]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        WifiServiceLoader.withClassLoader(ctx, id) { loader ->
            val setStaMac = HookHelpers.method(
                loader,
                "com.android.server.wifi.WifiNative",
                "setStaMacAddress",
                String::class.java,
                MacAddress::class.java,
            ) ?: return@withClassLoader

            ctx.hook(setStaMac).intercept { chain ->
                val mac = parseMacAddress(config.value[Keys.Android.pinStaMacSet])
                if (mac != null) chain.proceed(arrayOf(chain.getArg(0), mac)) else chain.proceed()
            }

            Deopt.methods(
                ctx.module,
                loader,
                "com.android.server.wifi.ClientModeImpl",
                "onUpChanged",
                "configureRandomizedMacAddress",
                "setCurrentMacToFactoryMac",
                "updateWifiConfigOnStartConnection",
            )
            Deopt.method(ctx.module, loader, $$"com.android.server.wifi.ClientModeImpl$ConnectableState", "enterImpl")
            Deopt.method(
                ctx.module,
                loader,
                $$"com.android.server.wifi.ClientModeImpl$ConnectingOrConnectedState",
                "exitImpl",
            )
        }
    }
}
