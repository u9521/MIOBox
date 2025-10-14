package u9521.mioBox.hook.components.systemupdate

import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** com.zte.zdm: blocks UpdateEngine payload application. */
object BlockUpdate : FeaturePlugin<BlockUpdate.Config> {
    data class Config(val enabled: Boolean)

    override val id: String = "BlockUpdate"
    override val configSpec: ConfigSpec<Config> = object : ConfigSpec<Config> {
        override fun project(snapshot: ConfigSnapshot): Config =
            Config(enabled = snapshot[Keys.SystemUpdate.blockUpdate])
    }

    override fun isEnabled(config: Config): Boolean = config.enabled

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<Config>) {
        if (!config.value.enabled) return
        HookHelpers.method(
            ctx.classLoader, "android.os.UpdateEngine", "applyPayload",
            String::class.java, java.lang.Long.TYPE, java.lang.Long.TYPE, Array<String>::class.java,
        )?.let { m -> ctx.hook(m).intercept { null } }
    }
}
