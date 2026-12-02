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
import java.lang.reflect.Field

/** com.android.packageinstaller: hides the pure-mode toggle and warning layout. */
object HidePurifySwitch : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "HidePurifySwitch"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Installer.hidePurifySwitch)

    private const val ACTIVITY_CLASS = "com.android.packageinstaller.PackageInstallerActivity"
    private const val COOK_TOOL_CLASS = $$"com.android.packageinstaller.PackageInstallerActivity$UICookTool"

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Installer.hidePurifySwitch]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Installer.hidePurifySwitch]) return
        val cl = ctx.classLoader
        val activityCls = HookHelpers.clazz(cl, ACTIVITY_CLASS)
        val cookTool = HookHelpers.clazz(cl, COOK_TOOL_CLASS)
        val m = HookHelpers.method(
            cl,
            ACTIVITY_CLASS,
            "getCookUI",
            Integer.TYPE,
            Integer.TYPE,
            Integer.TYPE,
            Integer.TYPE,
            java.lang.Boolean.TYPE,
            String::class.java,
            String::class.java,
        )
        if (cookTool == null || m == null) {
            HookLog.w(id, "target_miss cls=$ACTIVITY_CLASS method=getCookUI cookTool=${cookTool != null}")
            return
        }
        val fNotSetSpan = activityCls?.fieldOrNull("notSetSpan")
        val fCleanBg = cookTool.fieldOrNull("cleanBgColor")
        val fHideSwitch = cookTool.fieldOrNull("hidePureModeSwitchLayout")
        val fHideWarning = cookTool.fieldOrNull("hideWarningLayout")
        val fNeedIsolate = cookTool.fieldOrNull("needIsolate")
        val fShowRisk = cookTool.fieldOrNull("showRiskCheckbox")
        val fShowSwlimit = cookTool.fieldOrNull("showSwlimitLearnMore")
        val fWarningTitle = cookTool.fieldOrNull("warningTitle")
        val fWarningUnknown = cookTool.fieldOrNull("warningUnknownText")

        ctx.hook(m).intercept { chain ->
            val r = chain.proceed()
            if (r != null) {
                runCatching {
                    chain.thisObject?.let { fNotSetSpan?.setBoolean(it, true) }
                    fCleanBg?.setBoolean(r, true)
                    fHideSwitch?.setBoolean(r, true)
                    fHideWarning?.setBoolean(r, true)
                    fNeedIsolate?.setBoolean(r, false)
                    fShowRisk?.setBoolean(r, false)
                    fShowSwlimit?.setBoolean(r, false)
                    fWarningTitle?.set(r, "彩蛋")
                    fWarningUnknown?.set(r, "这是一条提醒")
                }.onFailure { t -> HookLog.w(id, "cook_ui_failed", t) }
            }
            r
        }
    }

    private fun Class<*>.fieldOrNull(name: String): Field? = runCatching {
        getDeclaredField(name).apply { isAccessible = true }
    }.onFailure { t ->
        HookLog.w(id, "field_miss cls=${this.name} field=$name", t)
    }.getOrNull()
}
