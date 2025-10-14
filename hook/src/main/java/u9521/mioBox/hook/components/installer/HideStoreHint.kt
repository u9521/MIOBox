package u9521.mioBox.hook.components.installer

import android.view.View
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

/** com.android.packageinstaller: hides app store recommendation views. */
object HideStoreHint : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "HideStoreHint"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Installer.hideStoreHint)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Installer.hideStoreHint]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Installer.hideStoreHint]) return
        val cl = ctx.classLoader
        val piCls = HookHelpers.clazz(cl, "com.android.packageinstaller.PackageInstallerActivity")
        if (piCls != null) {
            val fMarket =
                runCatching { piCls.getDeclaredField("mMarketContainer").apply { isAccessible = true } }.getOrNull()
            val fWarn =
                runCatching { piCls.getDeclaredField("mWarningUnknown").apply { isAccessible = true } }.getOrNull()
            val fDiv = runCatching { piCls.getDeclaredField("mDivider").apply { isAccessible = true } }.getOrNull()
            fun hide(inst: Any?) {
                listOfNotNull(fMarket, fWarn, fDiv).forEach { f ->
                    runCatching { (f.get(inst) as? View)?.visibility = View.GONE }
                        .onFailure { t -> HookLog.w(id, "hide_store_hint_failed", t) }
                }
            }

            val m1 = HookHelpers.method(
                cl,
                "com.android.packageinstaller.PackageInstallerActivity",
                "bindUi",
                Integer.TYPE,
                java.lang.Boolean.TYPE,
            )
            val m2 = HookHelpers.method(
                cl,
                "com.android.packageinstaller.PackageInstallerActivity",
                "bindUiPerm",
                Integer.TYPE,
                java.lang.Boolean.TYPE,
            )
            listOfNotNull(m1, m2).forEach { m ->
                ctx.hook(m).intercept { chain -> val r = chain.proceed(); hide(chain.thisObject); r }
            }
        }
    }
}
