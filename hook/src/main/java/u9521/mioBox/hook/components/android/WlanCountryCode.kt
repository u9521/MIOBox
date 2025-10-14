package u9521.mioBox.hook.components.android

import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.ext.hookAllConstructors
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.ReadOnlySignal
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

object WlanCountryCode : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "WlanCountryCode"
    override val configSpec: ConfigSpec<ConfigSnapshot> = hotKeyedConfigSpec(
        Keys.Android.telecomWlanCc,
        Keys.Android.telecomWlanCcSet,
    )

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Android.telecomWlanCc]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        WifiServiceLoader.withClassLoader(ctx, id) { loader ->
            val ccCls = HookHelpers.clazz(loader, "com.android.server.wifi.WifiCountryCode") ?: return@withClassLoader
            val setOverride = HookHelpers.method(loader, ccCls.name, "setOverrideCountryCode", String::class.java)
                ?: return@withClassLoader
            val clearOverride = HookHelpers.method(loader, ccCls.name, "clearOverrideCountryCode")
                ?: return@withClassLoader
            val injectorCls =
                HookHelpers.clazz(loader, "com.android.server.wifi.WifiInjector") ?: return@withClassLoader
            val getInjector = HookHelpers.method(loader, injectorCls.name, "getInstance") ?: return@withClassLoader
            val getCountryCode =
                HookHelpers.method(loader, injectorCls.name, "getWifiCountryCode") ?: return@withClassLoader
            val getThreadRunner =
                HookHelpers.method(loader, injectorCls.name, "getWifiThreadRunner") ?: return@withClassLoader
            val runnerCls =
                HookHelpers.clazz(loader, "com.android.server.wifi.WifiThreadRunner") ?: return@withClassLoader
            val postRunnable = HookHelpers.method(loader, runnerCls.name, "post", Runnable::class.java)
                ?: return@withClassLoader

            val allowClear = AtomicBoolean(false)
            val disposed = AtomicBoolean(false)

            fun postOverrideUpdate(cc: String?, disposing: Boolean = false) {
                val injector = runCatching { getInjector.invoke(null) }.getOrNull() ?: return
                val runner = runCatching { getThreadRunner.invoke(injector) }.getOrNull() ?: return
                val task = Runnable {
                    val target = runCatching { getCountryCode.invoke(injector) }.getOrNull() ?: return@Runnable
                    if (cc != null) {
                        if (disposed.get()) return@Runnable
                        runCatching { setOverride.invoke(target, cc) }
                            .onFailure { HookLog.w(id, "set_override_cc_failed", it) }
                    } else {
                        allowClear.set(true)
                        try {
                            runCatching { clearOverride.invoke(target) }
                                .onFailure { HookLog.w(id, "clear_override_cc_failed", it) }
                        } finally {
                            if (!disposing) allowClear.set(false)
                        }
                    }
                }
                runCatching { postRunnable.invoke(runner, task) }
                    .onFailure { HookLog.w(id, "post_cc_task_failed", it) }
            }

            // Register before hooking clearOverrideCountryCode so LIFO disposal unhooks before cleanup posts.
            ctx.onDispose {
                disposed.set(true)
                allowClear.set(true)
                postOverrideUpdate(null, disposing = true)
            }

            ctx.hook(clearOverride).intercept { chain ->
                if (!allowClear.get() && normalizeCc(config.value[Keys.Android.telecomWlanCcSet]) != null) {
                    null
                } else {
                    chain.proceed()
                }
            }

            val readyInjector = runCatching { getInjector.invoke(null) }.getOrNull()
            if (readyInjector != null) {
                normalizeCc(config.value[Keys.Android.telecomWlanCcSet])?.let { cc ->
                    postOverrideUpdate(cc)
                }
            } else {
                ctx.hookAllConstructors(ccCls) { chain ->
                    val res = chain.proceed()
                    normalizeCc(config.value[Keys.Android.telecomWlanCcSet])?.let { cc ->
                        runCatching { setOverride.invoke(chain.thisObject, cc) }
                            .onFailure { HookLog.w(id, "init_override_cc_failed", it) }
                    }
                    res
                }
            }

            val sub = config.observe { next ->
                postOverrideUpdate(normalizeCc(next[Keys.Android.telecomWlanCcSet]))
            }
            ctx.onDispose { sub.dispose() }
        }
    }

    private fun normalizeCc(raw: String): String? =
        raw.trim().takeIf { it.length == 2 && it.all(Char::isLetterOrDigit) }?.uppercase(Locale.US)
}
