package u9521.mioBox.hook.components.android

import android.content.Intent
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** Restores the native AOSP chooser for `Intent.ACTION_CHOOSER` share intents. */
object RestoreNativeShareSheet : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "RestoreNativeShareSheet"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Android.restoreNativeShareSheet)

    private val bypassCts = ThreadLocal<Boolean>()

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Android.restoreNativeShareSheet]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        installResolveIntentCtsGate(
            ctx = ctx,
            bypassCts = bypassCts,
            ctsClassName = "com.zte.feature.Feature",
            ctsMethodName = "getCtsRunningStatus",
            extraDeopts = listOf("android.mifavor.MFVUtils" to "checkChooserForCTS"),
        ) { intent, _ ->
            config.value[Keys.Android.restoreNativeShareSheet] &&
                Intent.ACTION_CHOOSER == intent?.action
        }
    }
}
