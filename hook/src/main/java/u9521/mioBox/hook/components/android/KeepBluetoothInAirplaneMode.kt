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

object KeepBluetoothInAirplaneMode : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "KeepBluetoothInAirplaneMode"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Android.airplaneModeKeepBt)

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Android.airplaneModeKeepBt]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val listenerCls =
            HookHelpers.clazz(ctx.classLoader, "com.android.server.bluetooth.BluetoothAirplaneModeListener")
                ?: return
        val shouldSkip = HookHelpers.method(ctx.classLoader, listenerCls.name, "shouldSkipAirplaneModeChange")
            ?: return
        val helperField = runCatching {
            listenerCls.getDeclaredField("mAirplaneHelper").apply { isAccessible = true }
        }.getOrNull()
        val isBluetoothOn = helperField?.type?.let { type ->
            runCatching { type.getMethod("isBluetoothOn") }.getOrNull()
                ?: runCatching { type.getDeclaredMethod("isBluetoothOn") }.getOrNull()
        }?.apply { isAccessible = true }

        // Only skip when BT is on; unconditional true when BT is off writes bluetooth_on=2 and shows a bogus toast.
        ctx.hook(shouldSkip).intercept { chain ->
            val btOn = helperField != null && isBluetoothOn != null && runCatching {
                val helper = helperField.get(chain.thisObject) ?: return@runCatching false
                isBluetoothOn.invoke(helper) as? Boolean ?: false
            }.getOrDefault(false)
            if (btOn) true else chain.proceed()
        }
        Deopt.method(ctx.module, ctx.classLoader, listenerCls.name, "handleAirplaneModeChange")
    }
}
