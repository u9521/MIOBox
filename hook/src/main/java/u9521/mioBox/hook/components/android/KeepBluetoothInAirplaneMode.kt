package u9521.mioBox.hook.components.android

import android.content.ContentResolver
import android.provider.Settings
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

/** Keeps Bluetooth enabled when airplane mode turns on via the service-bluetooth APEX. */
object KeepBluetoothInAirplaneMode : FeaturePlugin<ConfigSnapshot> {
    private const val AIRPLANE_MODE_LISTENER = "com.android.server.bluetooth.airplane.AirplaneModeListener"

    override val id: String = "KeepBluetoothInAirplaneMode"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Android.airplaneModeKeepBt)

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Android.airplaneModeKeepBt]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        ApexServiceLoader.withClassLoader(ctx, id, ApexServiceLoader.BLUETOOTH) { loader ->
            val overrideMethod = HookHelpers.methodsNamed(loader, AIRPLANE_MODE_LISTENER, "airplaneModeValueOverride")
                .firstOrNull { m ->
                    val params = m.parameterTypes
                    params.size == 6 &&
                        params[0] == ContentResolver::class.java &&
                        params[1] == java.lang.Boolean.TYPE
                } ?: return@withClassLoader

            // Return false ("keep BT on") when airplane mode is on and BT is active;
            // let BT-off or persisted-off states proceed normally so bluetooth_on=2 / toasts are avoided.
            ctx.hook(overrideMethod).intercept { chain ->
                val airplaneOn = chain.getArg(1) as? Boolean ?: false
                if (!airplaneOn) return@intercept chain.proceed()
                val btOn = chain.getArg(2) as? Boolean
                val shouldKeepOn = when (btOn) {
                    true -> true
                    false -> false
                    null -> (chain.getArg(0) as? ContentResolver)?.let { cr ->
                        Settings.Global.getInt(cr, "bluetooth_on", 0) == 1
                    } ?: false
                }
                if (shouldKeepOn) false else chain.proceed()
            }

            Deopt.methods(ctx.module, loader, AIRPLANE_MODE_LISTENER, "initialize", "initialize\$lambda\$0")
        }
    }
}
