package u9521.mioBox.hook.components.doubleapp

import android.content.Context
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** com.zte.cn.doubleapp: allows cloning any installed app. */
object DoubleAnyApp : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "DoubleAnyApp"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Other.doubleAnyApp)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Other.doubleAnyApp]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Other.doubleAnyApp]) return
        val cl = ctx.classLoader
        val getSupportApps = HookHelpers.method(cl, "com.zte.cn.doubleapp.common.UpdateUtils", "getSupportApps")
        if (getSupportApps != null) {
            ctx.hook(getSupportApps).intercept { chain ->
                val context = HookHelpers.getField(chain.thisObject, "mContext") as? Context
                if (context != null) {
                    @Suppress("QueryPermissionsNeeded", "DEPRECATION")
                    val pkgs = context.packageManager.getInstalledPackages(0).map { it.packageName }
                    pkgs
                } else chain.proceed()
            }
        }
    }
}
