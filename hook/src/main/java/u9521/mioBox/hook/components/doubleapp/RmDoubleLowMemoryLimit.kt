package u9521.mioBox.hook.components.doubleapp

import android.content.Context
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

/** com.zte.cn.doubleapp: removes the low-memory app cloning limit. */
object RmDoubleLowMemoryLimit : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "RmDoubleLowMemoryLimit"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Other.rmDoubleLowMemoryLimit)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Other.rmDoubleLowMemoryLimit]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Other.rmDoubleLowMemoryLimit]) return
        val cl = ctx.classLoader
        val showLimited =
            HookHelpers.method(cl, "com.zte.cn.doubleapp.common.Utils", "showLimitedApps", Context::class.java)
        if (showLimited != null) {
            ctx.hook(showLimited).intercept {
                HookLog.d(id, "show_limited_apps_disabled")
                false
            }
        }
    }
}
