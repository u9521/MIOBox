package u9521.mioBox.hook.components.installer

import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** com.android.packageinstaller: spoofs the calling package name for CTS mode. */
object UseCtsActivity : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "UseCtsActivity"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Installer.ctsMode)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Installer.ctsMode]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Installer.ctsMode]) return
        val m = HookHelpers.method(
            ctx.classLoader,
            "com.android.packageinstaller.InstallStart",
            "getCallingPackageNameForUid",
            Integer.TYPE,
        )
        if (m != null) ctx.hook(m).intercept { "u9521.cts" }
    }
}
