package u9521.mioBox.hook.components.launcher

import u9521.mioBox.config.deobfuscation.DexQueries
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.ext.resolveClassName
import u9521.mioBox.hook.ext.resolveMethod
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/**
 * com.zte.mifavor.launcher: re-enables the AOSP bottom-corner assistant gesture.
 *
 * The OEM flags `FeatureFlagsInternalAbroad.a()` to false and AND-s it into
 * `RecentsAnimationDeviceState#canTriggerAssistantAction`, so the assistant input consumer is
 * never created. Forcing that flag true restores the gesture while keeping all stock guards.
 */
object RestoreAssistantGesture : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "RestoreAssistantGesture"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Launcher.restoreAssistantGesture)
    override val dexQueries: Set<String> = setOf(DexQueries.LAUNCHER_ASSIST_GATE)

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Launcher.restoreAssistantGesture]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Launcher.restoreAssistantGesture]) return
        val cl = ctx.classLoader
        // The gate method is tiny and gets inlined into its caller; deopt both so the hook stays observable.
        Deopt.methods(ctx.module, cl, "com.android.quickstep.RecentsAnimationDeviceState", "canTriggerAssistantAction")
        ctx.resolveClassName(DexQueries.LAUNCHER_ASSIST_GATE)?.let { Deopt.all(ctx.module, cl, it) }
        ctx.resolveMethod(DexQueries.LAUNCHER_ASSIST_GATE)?.let { m ->
            ctx.hook(m).intercept { chain ->
                if (config.value[Keys.Launcher.restoreAssistantGesture]) true else chain.proceed()
            }
        } ?: HookLog.w(id, "target_method_miss query=${DexQueries.LAUNCHER_ASSIST_GATE}")
    }
}
