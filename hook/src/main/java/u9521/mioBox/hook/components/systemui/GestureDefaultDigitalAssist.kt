package u9521.mioBox.hook.components.systemui

import android.content.ComponentName
import android.os.Bundle
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** Uses the default digital assistant for navigation gesture triggers. */
object GestureDefaultDigitalAssist : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "GestureDefaultDigitalAssist"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.SystemUI.gestureUseDefaultDigitalAssist)

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.SystemUI.gestureUseDefaultDigitalAssist]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        gestureStartDefaultDigitalAssist(ctx, config)
    }

    private fun gestureStartDefaultDigitalAssist(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.SystemUI.gestureUseDefaultDigitalAssist]) return
        val cl = ctx.classLoader
        val cls = HookHelpers.clazz(cl, "com.zte.adapt.mifavor.navbar.AssistManagerAdapt") ?: return
        HookHelpers.method(cl, cls.name, "getAssistInfoForUser", ComponentName::class.java)?.let { m ->
            ctx.hook(m).intercept { chain -> chain.getArg(0) }
        }
        HookHelpers.method(cl, cls.name, "handleStartAssist", Bundle::class.java)?.let { m ->
            ctx.hook(m).intercept { false }
        }
    }
}
