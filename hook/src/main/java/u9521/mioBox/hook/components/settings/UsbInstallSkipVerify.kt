package u9521.mioBox.hook.components.settings

import android.content.ContentResolver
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

/** com.android.settings: toggles ADB install directly without confirmation. */
object UsbInstallSkipVerify : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "UsbInstallSkipVerify"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Settings.usbInstallSwitchSkipVerify)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Settings.usbInstallSwitchSkipVerify]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Settings.usbInstallSwitchSkipVerify]) return
        val cl = ctx.classLoader
        val adbCls = HookHelpers.clazz(cl, "com.zte.settings.development.EnableAdbInstallPreferenceController")
        val absCls = HookHelpers.clazz(cl, "com.android.settingslib.core.AbstractPreferenceController")
        val prefCls = HookHelpers.clazz(cl, "androidx.preference.Preference")
        val twoCls = HookHelpers.clazz(cl, "androidx.preference.TwoStatePreference")
        val sysCls = HookHelpers.clazz(cl, $$"android.provider.Settings$System")
        if (adbCls != null && absCls != null && prefCls != null && twoCls != null && sysCls != null) {
            val handle = HookHelpers.method(cl, adbCls.name, "handlePreferenceTreeClick", prefCls)
            if (handle != null) {
                val putInt = runCatching {
                    sysCls.getDeclaredMethod(
                        "putInt",
                        ContentResolver::class.java,
                        String::class.java,
                        Integer.TYPE,
                    )
                }.getOrNull()
                ctx.hook(handle).intercept { chain ->
                    val thisObj = chain.thisObject
                    val adbKey = adbCls.getDeclaredMethod("getPreferenceKey").invoke(thisObj) as String
                    val clickedKey = prefCls.getDeclaredMethod("getKey").invoke(chain.getArg(0)) as String
                    if (clickedKey != adbKey) return@intercept false
                    val swP = adbCls.getDeclaredField("mEnableAdbInstall").apply { isAccessible = true }.get(thisObj)
                    val context =
                        absCls.getDeclaredField("mContext").apply { isAccessible = true }.get(thisObj) as Context
                    val cr = context.contentResolver
                    val checked = twoCls.getDeclaredMethod("isChecked").invoke(swP) as Boolean
                    if (checked) {
                        putInt?.invoke(null, cr, "adb_install_enabled", 1)
                    } else {
                        putInt?.invoke(null, cr, "adb_install_enabled", 0)
                        twoCls.getDeclaredMethod("setChecked", java.lang.Boolean.TYPE).invoke(swP, false)
                    }
                    true
                }
            }
        }
    }
}
