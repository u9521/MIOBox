package u9521.mioBox.hook.components.nfc

import u9521.mioBox.hook.base.AppHook
import u9521.mioBox.hook.kernel.FeaturePlugin

/** com.android.nfc: mute NFC sound. */
object NfcHook : AppHook {
    override val packages: List<String> = listOf("com.android.nfc")

    override val plugins: List<FeaturePlugin<*>> = listOf(MuteNfcSound)
}
