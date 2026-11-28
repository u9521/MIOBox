package u9521.mioBox.hook.components.systemui

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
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

/** Neutralizes OEM `AssistManagerAdapt` redirection for gesture and power-button assistant launches. */
object GestureDefaultDigitalAssist : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "GestureDefaultDigitalAssist"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(
        Keys.SystemUI.gestureUseDefaultDigitalAssist,
        Keys.Android.longPowerKeyWakeupAssist,
    )

    private const val ASSIST_MANAGER_ADAPT = "com.zte.adapt.mifavor.navbar.AssistManagerAdapt"

    private const val INVOCATION_POWER_BUTTON_LONG_PRESS = 6

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.SystemUI.gestureUseDefaultDigitalAssist] ||
            config[Keys.Android.longPowerKeyWakeupAssist]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val cl = ctx.classLoader
        val cls = HookHelpers.clazz(cl, ASSIST_MANAGER_ADAPT)
        if (cls == null) {
            HookLog.w(id, "target_class_miss target=$ASSIST_MANAGER_ADAPT")
            return
        }

        val getAssistInfo = HookHelpers.method(cl, cls.name, "getAssistInfoForUser", ComponentName::class.java)
        if (getAssistInfo == null) {
            HookLog.w(id, "target_method_miss target=$ASSIST_MANAGER_ADAPT#getAssistInfoForUser")
        } else {
            ctx.hook(getAssistInfo).intercept { chain ->
                if (usesDefaultAssistant(config)) chain.getArg(0) else chain.proceed()
            }
        }

        val handleStartAssist = HookHelpers.method(
            cl,
            cls.name,
            "handleStartAssist",
            Bundle::class.java,
            Context::class.java,
        )
        if (handleStartAssist == null) {
            HookLog.w(id, "target_method_miss target=$ASSIST_MANAGER_ADAPT#handleStartAssist")
        } else {
            ctx.hook(handleStartAssist).intercept { chain ->
                val gesture = config.value[Keys.SystemUI.gestureUseDefaultDigitalAssist]
                val power = config.value[Keys.Android.longPowerKeyWakeupAssist]
                val invocationType = (chain.getArg(0) as? Bundle)?.getInt("invocation_type", -1) ?: -1
                if (gesture || (power && invocationType == INVOCATION_POWER_BUTTON_LONG_PRESS)) {
                    false
                } else {
                    chain.proceed()
                }
            }
        }
    }

    private fun usesDefaultAssistant(config: ReadOnlySignal<ConfigSnapshot>): Boolean =
        config.value[Keys.SystemUI.gestureUseDefaultDigitalAssist] ||
            config.value[Keys.Android.longPowerKeyWakeupAssist]
}
