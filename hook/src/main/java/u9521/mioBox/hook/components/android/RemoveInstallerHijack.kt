package u9521.mioBox.hook.components.android

import android.content.Intent
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** Bypasses OEM installer hijacking for APK intents while preserving chooser shares. */
object RemoveInstallerHijack : FeaturePlugin<ConfigSnapshot> {
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    override val id: String = "RemoveInstallerHijack"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Android.removeInstallerHijack)

    private val bypassCts = ThreadLocal<Boolean>()

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Android.removeInstallerHijack]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        installResolveIntentCtsGate(
            ctx = ctx,
            bypassCts = bypassCts,
            ctsClassName = "com.android.server.pm.ResolveIntentHelperHook",
            ctsMethodName = "isCtsTesting",
            extraDeopts = listOf("com.android.server.pm.ResolveIntentHelperHook" to "getPackageInstaller"),
        ) { intent, resolvedType ->
            config.value[Keys.Android.removeInstallerHijack] &&
                APK_MIME_TYPE == resolvedType &&
                Intent.ACTION_CHOOSER != intent?.action
        }
    }
}
