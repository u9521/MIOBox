package u9521.mioBox.hook.components.android

import android.annotation.SuppressLint
import android.net.MacAddress
import u9521.mioBox.config.model.PrefKey
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import java.util.concurrent.atomic.AtomicBoolean

internal object WifiServiceLoader {
    private const val WIFI_SERVICE_JAR = "/apex/com.android.wifi/javalib/service-wifi.jar"
    private const val WIFI_SERVICE_CLASS = "com.android.server.wifi.WifiService"

    fun withClassLoader(ctx: FeatureContext, id: String, onReady: (ClassLoader) -> Unit) {
        val loaded = findLoadedClassLoader(ctx.classLoader)
        if (loaded != null) {
            runCatching { onReady(loaded) }.onFailure { HookLog.w(id, "wifi_service_hook_failed", it) }
            return
        }

        val loadClassMe = HookHelpers.method(
            ctx.classLoader,
            "com.android.server.SystemServiceManager",
            "loadClassFromLoader",
            String::class.java,
            ClassLoader::class.java,
        ) ?: return
        val invoked = AtomicBoolean(false)
        ctx.hook(loadClassMe).intercept { chain ->
            val name = chain.getArg(0) as? String
            val loader = chain.getArg(1) as? ClassLoader
            if (name == WIFI_SERVICE_CLASS && loader != null && invoked.compareAndSet(false, true)) {
                runCatching { onReady(loader) }.onFailure { HookLog.w(id, "wifi_service_hook_failed", it) }
            }
            chain.proceed()
        }
    }

    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun findLoadedClassLoader(systemCl: ClassLoader): ClassLoader? {
        val fromFactory = runCatching {
            val factoryCls = Class.forName("com.android.internal.os.SystemServerClassLoaderFactory", false, systemCl)
            val field = factoryCls.getDeclaredField("sLoadedPaths").apply { isAccessible = true }
            val loadedPaths = field.get(null) as? Map<*, *>
            loadedPaths?.get(WIFI_SERVICE_JAR) as? ClassLoader
        }.getOrNull()
        if (fromFactory != null) return fromFactory

        // BinderProxy resolves to BootClassLoader; verify WIFI_SERVICE_CLASS is visible before accepting.
        return runCatching {
            val getService = HookHelpers.method(systemCl, "android.os.ServiceManager", "getService", String::class.java)
                ?: return@runCatching null
            val service = getService.invoke(null, "wifi") ?: return@runCatching null
            val cl = service.javaClass.classLoader ?: return@runCatching null
            cl.takeIf { runCatching { it.loadClass(WIFI_SERVICE_CLASS) }.isSuccess }
        }.getOrNull()
    }
}

internal fun hotKeyedConfigSpec(vararg keys: PrefKey<*>): ConfigSpec<ConfigSnapshot> {
    val base = KeyedConfigSpec(*keys)
    return object : ConfigSpec<ConfigSnapshot> {
        override fun project(snapshot: ConfigSnapshot): ConfigSnapshot = base.project(snapshot)
        override fun needsRemount(oldConfig: ConfigSnapshot, newConfig: ConfigSnapshot): Boolean = false
    }
}

internal fun parseMacAddress(raw: String): MacAddress? =
    runCatching { MacAddress.fromString(raw.trim()) }.getOrNull()
