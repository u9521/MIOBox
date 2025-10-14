package u9521.mioBox.hook.components.recommend

import u9521.mioBox.config.deobfuscation.DexQueries
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.ext.resolveMethod
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

object RemoveWindowReplyIconLimit : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "RemoveWindowReplyIconLimit"
    override val configSpec: ConfigSpec<ConfigSnapshot> =
        KeyedConfigSpec(Keys.Android.removeWindowReplyCountRestriction)
    override val dexQueries: Set<String> = setOf(DexQueries.RECOMMEND_WR_ICON_LIMIT)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Android.removeWindowReplyCountRestriction]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val method = ctx.resolveMethod(DexQueries.RECOMMEND_WR_ICON_LIMIT) ?: return
        ctx.hook(method).intercept { chain ->
            // Run original first so duplicate-task cleanup still happens, then bypass the count cap.
            chain.proceed()
            false
        }
        Deopt.all(ctx.module, method.declaringClass.classLoader ?: ctx.classLoader, method.declaringClass.name)
    }
}
