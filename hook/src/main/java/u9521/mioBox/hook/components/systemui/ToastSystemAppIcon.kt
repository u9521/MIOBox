package u9521.mioBox.hook.components.systemui

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** Forces system app icons to appear in SystemUI toasts. */
object ToastSystemAppIcon : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "ToastSystemAppIcon"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.SystemUI.toastForceShowSystemAppIcon)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.SystemUI.toastForceShowSystemAppIcon]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        toastSysAppIconHooker(ctx, config)
    }

    private fun toastSysAppIconHooker(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.SystemUI.toastForceShowSystemAppIcon]) return
        val m = HookHelpers.method(
            ctx.classLoader, "com.android.systemui.toast.SystemUIToast", "showApplicationIcon",
            ApplicationInfo::class.java, PackageManager::class.java,
        ) ?: return
        ctx.hook(m).intercept { true }
    }
}
