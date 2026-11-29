package u9521.mioBox.hook.components.launcher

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

/** com.zte.mifavor.launcher: drops the delete/drag/long-press protection on the "Minor Mode" icon. */
object AllowRemoveMinorsIcon : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "AllowRemoveMinorsIcon"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Launcher.allowRemoveMinorsIcon)
    override val dexQueries: Set<String> = setOf(DexQueries.LAUNCHER_ALLOW_REMOVE_MINORS)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Launcher.allowRemoveMinorsIcon]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Launcher.allowRemoveMinorsIcon]) return
        ctx.resolveMethod(DexQueries.LAUNCHER_ALLOW_REMOVE_MINORS)?.let { m ->
            ctx.hook(m).intercept { false }
        }
    }
}
