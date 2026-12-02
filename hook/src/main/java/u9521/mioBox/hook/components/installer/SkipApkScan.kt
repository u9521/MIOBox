package u9521.mioBox.hook.components.installer

import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.FieldRestorer
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** com.android.packageinstaller: skips APK security scanning. */
object SkipApkScan : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "SkipApkScan"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Installer.skipApkScan)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Installer.skipApkScan]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Installer.skipApkScan]) return
        val cl = ctx.classLoader
        val sessionInfo = HookHelpers.clazz(cl, $$"android.content.pm.PackageInstaller$SessionInfo")
        val staging = HookHelpers.clazz(cl, $$"com.android.packageinstaller.InstallStaging$StagingAsyncTask")
        val m = if (sessionInfo != null && staging != null) HookHelpers.method(
            cl,
            staging.name,
            "onPostExecute",
            sessionInfo,
        ) else null
        val vertu = runCatching {
            HookHelpers.clazz(cl, "com.android.packageinstaller.PackageUtil")!!
                .getDeclaredField("ZTE_FEATURE_ODM_VERTU").apply { isAccessible = true }
        }.getOrNull()
        if (m != null && vertu != null) {
            val restorer = FieldRestorer(null, vertu)
            ctx.onDispose { restorer.restore() }
            ctx.hook(m).intercept { chain ->
                runCatching { restorer.set(true) }
                    .onFailure { t -> HookLog.w(id, "set_vertu_flag_failed", t) }
                chain.proceed()
            }
        }
    }
}
