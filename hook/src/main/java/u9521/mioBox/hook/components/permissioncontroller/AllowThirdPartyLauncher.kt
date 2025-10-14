package u9521.mioBox.hook.components.permissioncontroller

import u9521.mioBox.config.deobfuscation.DexQueries
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.ext.resolveMethod
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** com.android.permissioncontroller: allows selecting third-party default launchers. */
object AllowThirdPartyLauncher : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "AllowThirdPartyLauncher"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Other.allowThirdpartyLauncher)
    override val dexQueries: Set<String> = setOf(DexQueries.PERMCTRL_THIRDPARTY_LAUNCHER)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Other.allowThirdpartyLauncher]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Other.allowThirdpartyLauncher]) return
        val m = ctx.resolveMethod(DexQueries.PERMCTRL_THIRDPARTY_LAUNCHER) ?: return
        ctx.hook(m).intercept { chain ->
            val roleChanged = Throwable().stackTrace.any {
                it.className == "com.android.permissioncontroller.role.ui.DefaultAppChildFragment" && it.methodName == "onRoleChanged"
            }
            if (roleChanged) true else chain.proceed()
        }
    }
}
