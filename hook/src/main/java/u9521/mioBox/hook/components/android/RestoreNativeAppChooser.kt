package u9521.mioBox.hook.components.android

import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal
import u9521.mioBox.hook.kernel.ReloadPolicy

/**
 * Keeps AOSP ResolverActivity instead of ResolverActivityZTE during PMS platform package setup.
 *
 * Mounted synchronously inside onSystemServerStarting before PackageManagerService.setPlatformPackage().
 */
object RestoreNativeAppChooser : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "RestoreNativeAppChooser"
    override val reloadPolicy: ReloadPolicy = ReloadPolicy.RESTART_HOST
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Android.restoreNativeAppChooser)

    private const val PMS = "com.android.server.pm.PackageManagerService"
    private const val PMS_MIFAVOR = "com.android.server.pm.PackageManagerServiceMifavor"

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Android.restoreNativeAppChooser]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Android.restoreNativeAppChooser]) return
        val cl = ctx.classLoader
        val method = HookHelpers.method(cl, PMS_MIFAVOR, "commitPackageSettings_Chooser", String::class.java)
        if (method == null) {
            HookLog.w(id, "target_method_miss target=$PMS_MIFAVOR#commitPackageSettings_Chooser")
            return
        }

        Deopt.methods(ctx.module, cl, PMS, "setPlatformPackage", "changeResolveActivityZTE")

        ctx.hook(method).intercept { chain ->
            val original = chain.args.getOrNull(0) as? String
            if (original != null) {
                HookLog.d(id, "resolver_restored class=$original")
                original
            } else {
                chain.proceed()
            }
        }
    }
}
