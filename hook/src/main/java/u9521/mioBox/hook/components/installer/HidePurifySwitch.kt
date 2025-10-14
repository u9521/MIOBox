package u9521.mioBox.hook.components.installer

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

/** com.android.packageinstaller: hides the pure-mode toggle and warning layout. */
object HidePurifySwitch : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "HidePurifySwitch"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Installer.hidePurifySwitch)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Installer.hidePurifySwitch]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Installer.hidePurifySwitch]) return
        val cl = ctx.classLoader
        val cookTool = HookHelpers.clazz(cl, "com.android.packageinstaller.PackageInstallerActivity\$UICookTool")
        val m = HookHelpers.method(
            cl, "com.android.packageinstaller.PackageInstallerActivity", "getCookUI",
            Integer.TYPE, Integer.TYPE, Integer.TYPE, java.lang.Boolean.TYPE, String::class.java,
        )
        if (cookTool != null && m != null) {
            ctx.hook(m).intercept { chain ->
                val r = chain.proceed()
                if (r != null) runCatching {
                    fun setB(n: String, v: Boolean) {
                        cookTool.getDeclaredField(n).apply { isAccessible = true }.setBoolean(r, v)
                    }

                    fun setO(n: String, v: Any?) {
                        cookTool.getDeclaredField(n).apply { isAccessible = true }.set(r, v)
                    }
                    setB("cleanBgColor", true); setB("hidePureModeSwitchLayout", true); setB("hideWarningLayout", true)
                    setB("needIsolate", false); setB("showRiskCheckbox", false); setB("showSwlimitLearnMore", false)
                    setO("warningTitle", "彩蛋"); setO("warningUnknownText", "这是一条提醒")
                }.onFailure { t -> HookLog.w(id, "cook_ui_failed", t) }
                r
            }
        }
    }
}
