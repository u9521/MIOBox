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

/** com.zte.mifavor.launcher: forces blacklisted apps to remain visible. */
object UnhideBlacklistApps : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "UnhideBlacklistApps"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Launcher.forceShowBlacklistApps)
    override val dexQueries: Set<String> = setOf(DexQueries.LAUNCHER_UNHIDE_BLACKLIST)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Launcher.forceShowBlacklistApps]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Launcher.forceShowBlacklistApps]) return
        ctx.resolveMethod(DexQueries.LAUNCHER_UNHIDE_BLACKLIST)?.let { m ->
            ctx.hook(m).intercept { chain ->
                val args = chain.getArgs().toMutableList()
                if (args.isNotEmpty()) args[0] = true
                chain.proceed(args.toTypedArray())
            }
        }
    }
}
