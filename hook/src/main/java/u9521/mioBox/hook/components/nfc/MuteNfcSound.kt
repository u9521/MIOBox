package u9521.mioBox.hook.components.nfc

import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** com.android.nfc: mutes NFC interaction sounds. */
object MuteNfcSound : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "MuteNfcSound"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Other.muteNfcSound)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Other.muteNfcSound]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Other.muteNfcSound]) return
        val m = HookHelpers.method(ctx.classLoader, "com.android.nfc.NfcService", "playSound", Integer.TYPE)
            ?: return HookLog.e(id, "playsound_not_found")
        ctx.hook(m).intercept {
            HookLog.d(id, "muted_playsound")
            null
        }
    }
}
