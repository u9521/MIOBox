package u9521.mioBox.hook

import android.widget.Toast
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import u9521.mioBox.config.PrefsGroups
import u9521.mioBox.hook.dex.DexQueryRegistry
import u9521.mioBox.config.deobfuscation.TableValidation
import u9521.mioBox.config.i18n.HookStrings
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.base.HookRegistry
import u9521.mioBox.hook.base.HostToast
import u9521.mioBox.hook.base.ProcessRuntime
import u9521.mioBox.hook.datasource.RemoteDexTableDataSource
import u9521.mioBox.hook.datasource.RemotePrefsDataSource
import u9521.mioBox.hook.kernel.EmptyDexTableDataSource
import java.util.concurrent.atomic.AtomicBoolean

/** libxposed API 102 module entry. Instantiated once per process. */
class MIOBoxModule : XposedModule() {
    @Volatile
    private var isSystemServer: Boolean = false

    @Volatile
    private var processName: String = ""

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        isSystemServer = param.isSystemServer
        processName = param.processName
        HookLog.bind(this)
        HookLog.updateDebug(false)
        HookLog.i("core", "module_loaded process=$processName api=$apiVersion debug=${HookLog.debug}")
    }

    override fun onPackageReady(param: PackageReadyParam) {
        HookLog.d("core", "package_ready pkg=${param.packageName} process=$processName first=${param.isFirstPackage}")
        if (isSystemServer) return
        install(param.packageName, param.classLoader, param.applicationInfo.sourceDir, param.isFirstPackage)
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        HookLog.i("core", "system_server_starting")
        install("android", param.classLoader, sourceDir = null, isFirstPackage = true)
    }

    private fun install(
        pkg: String,
        cl: ClassLoader,
        sourceDir: String?,
        isFirstPackage: Boolean,
    ) {
        val hooks = HookRegistry.forPackage(pkg, processName, isFirstPackage)
        if (hooks.isEmpty()) {
            HookLog.d("core", "target_skipped pkg=$pkg")
            return
        }
        HookLog.i("core", "target_matched pkg=$pkg hooks=${hooks.size}")
        val configPrefs = runCatching { getRemotePreferences(PrefsGroups.CONFIG) }
            .onFailure { HookLog.w("core", "prefs_unavailable pkg=$pkg", it) }
            .getOrNull()
        val dataSource = RemotePrefsDataSource(configPrefs, pkg)
        HookLog.updateDebug(dataSource.loadInitial()[Keys.Android.debugLog])

        val dexTableSource = if (DexQueryRegistry.specOf(pkg) != null) {
            val dexPrefs = runCatching { getRemotePreferences(PrefsGroups.DEX_TABLE) }
                .onFailure { HookLog.w("dex", "dex_prefs_unavailable pkg=$pkg", it) }
                .getOrNull()
            RemoteDexTableDataSource(dexPrefs, pkg, sourceDir) { reason ->
                notifyStaleOnce(pkg, cl, reason)
            }
        } else {
            EmptyDexTableDataSource
        }

        synchronized(runtimes) {
            runtimes.remove(pkg)?.stop()
            val runtime = ProcessRuntime(this) { message, t -> HookLog.e("runtime", message, t) }
            hooks.forEach { hook -> runtime.register(*hook.plugins.toTypedArray()) }
            runtimes[pkg] = runtime
            runtime.boot(pkg, cl, dataSource, dexTableSource)
        }
    }

    private fun notifyStaleOnce(pkg: String, cl: ClassLoader, reason: TableValidation) {
        if (!staleNotified.compareAndSet(false, true)) return
        HookLog.w("dex", "dex_table_stale_toast pkg=$pkg reason=$reason")
        HostToast.show(
            pkg = pkg,
            text = HookStrings.get(HookStrings.Id.STALE_TABLE_TOAST),
            duration = Toast.LENGTH_LONG,
            logScope = "core",
            failureEvent = "stale_toast_failed",
            classLoader = cl,
        )
    }

    /** One feature runtime per loaded package (a process may load several packages). */
    private val runtimes = HashMap<String, ProcessRuntime>()

    private companion object {
        val staleNotified = AtomicBoolean(false)
    }
}
