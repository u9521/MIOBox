package u9521.mioBox.hook.components.launcher

import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hookAllConstructors
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/**
 * Forces `mIsZVOiceEnabled` on `AssistantInputConsumer` construction to hide the Zvoice uninstalled popup.
 * Hooks constructors instead of `LauncherApps#isPackageEnabled` because launcher caches that result statically, breaking hot-reload.
 */
object HideZvoiceUninstalledPopup : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "HideZvoiceUninstalledPopup"
    override val configSpec: ConfigSpec<ConfigSnapshot> =
        KeyedConfigSpec(Keys.Launcher.hideZvoiceUninstalledPopup)

    private const val ASSISTANT_CONSUMER_CLASS =
        "com.android.quickstep.inputconsumers.AssistantInputConsumer"
    private const val ZVOICE_ENABLED_FIELD = "mIsZVOiceEnabled"

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Launcher.hideZvoiceUninstalledPopup]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Launcher.hideZvoiceUninstalledPopup]) return
        val cls = HookHelpers.clazz(ctx.classLoader, ASSISTANT_CONSUMER_CLASS)
        if (cls == null) {
            HookLog.w(id, "target_class_miss target=$ASSISTANT_CONSUMER_CLASS")
            return
        }
        val enabledField = runCatching {
            cls.getDeclaredField(ZVOICE_ENABLED_FIELD).apply { isAccessible = true }
        }.onFailure {
            HookLog.w(id, "target_field_miss target=$ASSISTANT_CONSUMER_CLASS#$ZVOICE_ENABLED_FIELD", it)
        }.getOrNull() ?: return

        ctx.hookAllConstructors(cls) { chain ->
            val r = chain.proceed()
            val instance = chain.thisObject
            if (instance != null) {
                runCatching { enabledField.setBoolean(instance, true) }
                    .onFailure { HookLog.w(id, "set_zvoice_enabled_failed", it) }
            }
            r
        }
    }
}
