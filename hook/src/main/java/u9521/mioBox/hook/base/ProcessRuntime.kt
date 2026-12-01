package u9521.mioBox.hook.base

import android.widget.Toast
import io.github.libxposed.api.XposedInterface
import u9521.mioBox.config.deobfuscation.DexTable
import u9521.mioBox.config.deobfuscation.QueryResult
import u9521.mioBox.config.deobfuscation.QueryStatus
import u9521.mioBox.config.i18n.HookStrings
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.kernel.ConfigDataSource
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.DexTableDataSource
import u9521.mioBox.hook.kernel.Disposer
import u9521.mioBox.hook.kernel.EmptyConfigSnapshot
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.FeatureRuntime
import u9521.mioBox.hook.kernel.MutableSignal
import u9521.mioBox.hook.kernel.ReloadPolicy

/**
 * Per-process feature lifecycle implementing [FeatureRuntime].
 *
 * Loads initial [ConfigSnapshot] and [DexTable] snapshots, mounts enabled plugins in isolated
 * scopes, and reconciles enable / disable / hot-update / remount / pending-restart transitions on
 * config or subscribed deobfuscation-table updates.
 */
class ProcessRuntime(
    private val module: XposedInterface,
    private val onError: (String, Throwable?) -> Unit = { message, t -> HookLog.e("runtime", message, t) },
) : FeatureRuntime {
    private class ActivePlugin<C : Any>(
        val plugin: FeaturePlugin<C>,
        val scope: HookContext,
        val signal: MutableSignal<C>,
        var config: C,
        var dexSnapshot: Map<String, QueryResult?>,
    ) {
        fun dispose() = scope.dispose()
    }

    private data class BootBaseline(
        val enabled: Boolean,
        val config: Any,
        val dexSnapshot: Map<String, QueryResult?>,
    )

    private val syncLock = Any()
    private val registeredPlugins = ArrayList<FeaturePlugin<*>>()
    private val active = LinkedHashMap<String, ActivePlugin<*>>()
    private val bootBaselines = HashMap<String, BootBaseline>()
    private val pendingRestart = LinkedHashSet<String>()
    private var baseCtx: HookContext? = null
    private var currentConfig: ConfigSnapshot = EmptyConfigSnapshot
    private var currentDexTable: DexTable? = null
    private var configObserverDisposer: Disposer? = null
    private var dexObserverDisposer: Disposer? = null
    private var initialSyncDone = false

    override fun register(vararg plugins: FeaturePlugin<*>) {
        synchronized(syncLock) {
            registeredPlugins.addAll(plugins)
        }
    }

    override fun boot(
        packageName: String,
        classLoader: ClassLoader,
        dataSource: ConfigDataSource,
        dexTableSource: DexTableDataSource,
    ) {
        stop()
        val initialConfig = dataSource.loadInitial()
        val initialDex = dexTableSource.loadInitial()
        synchronized(syncLock) {
            HookLog.updateDebug(initialConfig[Keys.Android.debugLog])
            currentConfig = initialConfig
            currentDexTable = initialDex
            baseCtx = HookContext(module, classLoader, packageName, initialDex, packageName)
            syncLocked("boot")
            initialSyncDone = true
        }
        configObserverDisposer = dataSource.startObserving { snapshot ->
            synchronized(syncLock) {
                if (snapshot == currentConfig) return@synchronized
                currentConfig = snapshot
                syncLocked("config")
            }
        }
        dexObserverDisposer = dexTableSource.startObserving { nextTable ->
            synchronized(syncLock) {
                if (nextTable == currentDexTable) return@synchronized
                currentDexTable = nextTable
                syncLocked("dex")
            }
        }
    }

    override fun getPendingRestartPluginIds(): Set<String> = synchronized(syncLock) { pendingRestart.toSet() }

    fun stop() {
        configObserverDisposer?.dispose()
        configObserverDisposer = null
        dexObserverDisposer?.dispose()
        dexObserverDisposer = null
        synchronized(syncLock) {
            val pkg = baseCtx?.packageName.orEmpty()
            active.values.toList().asReversed().forEach { entry ->
                unmount(entry, "stop", pkg)
            }
            active.clear()
            bootBaselines.clear()
            pendingRestart.clear()
            currentConfig = EmptyConfigSnapshot
            currentDexTable = null
            initialSyncDone = false
        }
    }

    private fun syncLocked(trigger: String) {
        val rootCtx = baseCtx ?: return
        val snapshot = currentConfig
        val dexTable = currentDexTable
        HookLog.updateDebug(snapshot[Keys.Android.debugLog])
        var mounted = 0
        var unmounted = 0
        var reconfigured = 0
        var updated = 0
        var pendingChanged = 0

        registeredPlugins.forEach { plugin ->
            when (reconcile(plugin, snapshot, dexTable, rootCtx)) {
                Outcome.MOUNTED -> mounted++
                Outcome.UNMOUNTED -> unmounted++
                Outcome.RECONFIGURED -> reconfigured++
                Outcome.UPDATED -> updated++
                Outcome.PENDING_CHANGED -> pendingChanged++
                Outcome.NOOP -> Unit
            }
        }

        if (!initialSyncDone || mounted > 0 || unmounted > 0 || reconfigured > 0 || updated > 0 || pendingChanged > 0) {
            HookLog.i(
                "runtime",
                "sync_summary pkg=${rootCtx.packageName} trigger=$trigger mounted=$mounted unmounted=$unmounted reconfigured=$reconfigured updated=$updated pending=${pendingRestart.size} active=${active.size}",
            )
        } else {
            HookLog.d(
                "runtime",
                "sync_noop pkg=${rootCtx.packageName} trigger=$trigger active=${active.size} pending=${pendingRestart.size}",
            )
        }
    }

    private enum class Outcome { MOUNTED, UNMOUNTED, RECONFIGURED, UPDATED, PENDING_CHANGED, NOOP }

    @Suppress("UNCHECKED_CAST")
    private fun <C : Any> reconcile(
        plugin: FeaturePlugin<C>,
        snapshot: ConfigSnapshot,
        dexTable: DexTable?,
        rootCtx: HookContext,
    ): Outcome {
        val id = plugin.id
        val projected = runCatching { plugin.configSpec.project(snapshot) }.getOrElse {
            onError("feature_config_project_failed feature=$id pkg=${rootCtx.packageName}", it)
            return Outcome.NOOP
        }
        val enabled = runCatching { plugin.isEnabled(projected) }.getOrElse {
            onError("feature_enabled_eval_failed feature=$id pkg=${rootCtx.packageName}", it)
            return Outcome.NOOP
        }
        val projectedDex = projectDex(plugin, dexTable)
        val current = active[id] as ActivePlugin<C>?

        if (!initialSyncDone) {
            if (plugin.reloadPolicy == ReloadPolicy.RESTART_HOST) {
                bootBaselines[id] = BootBaseline(enabled = enabled, config = projected, dexSnapshot = projectedDex)
            }
            return if (enabled) {
                if (mount(plugin, projected, projectedDex, dexTable, rootCtx, "boot")) Outcome.MOUNTED else Outcome.NOOP
            } else {
                Outcome.NOOP
            }
        }

        if (plugin.reloadPolicy == ReloadPolicy.RESTART_HOST) {
            return reconcileRestartHost(plugin, enabled, projected, projectedDex, rootCtx)
        }

        return when {
            current == null && enabled -> {
                if (mount(
                        plugin,
                        projected,
                        projectedDex,
                        dexTable,
                        rootCtx,
                        "enabled",
                    )
                ) Outcome.MOUNTED else Outcome.NOOP
            }

            current != null && !enabled -> {
                unmount(current, "disabled", rootCtx.packageName)
                active.remove(id)
                Outcome.UNMOUNTED
            }

            current != null && enabled -> {
                val configChanged = current.config != projected
                val dexChanged = current.dexSnapshot != projectedDex
                if (!configChanged && !dexChanged) return Outcome.NOOP
                val remount = dexChanged || runCatching { plugin.configSpec.needsRemount(current.config, projected) }
                    .onFailure { onError("feature_needs_remount_failed feature=$id pkg=${rootCtx.packageName}", it) }
                    .getOrDefault(true)
                if (remount) {
                    val reason = when {
                        dexChanged && !configChanged -> "dex_updated"
                        dexChanged -> "config_and_dex_changed"
                        else -> "config_changed"
                    }
                    unmount(current, "reconfigure", rootCtx.packageName)
                    active.remove(id)
                    HookLog.i("runtime", "feature_reconfigure feature=$id reason=$reason")
                    mount(plugin, projected, projectedDex, dexTable, rootCtx, reason)
                    Outcome.RECONFIGURED
                } else {
                    current.config = projected
                    current.signal.emit(projected)
                    HookLog.i("runtime", "feature_config_updated feature=$id reason=hot_signal")
                    Outcome.UPDATED
                }
            }

            else -> Outcome.NOOP
        }
    }

    private fun projectDex(plugin: FeaturePlugin<*>, dexTable: DexTable?): Map<String, QueryResult?> {
        val queries = plugin.dexQueries
        if (queries.isEmpty()) return emptyMap()
        val map = LinkedHashMap<String, QueryResult?>(queries.size)
        for (q in queries) {
            map[q.id] = dexTable?.query(q.id)?.takeIf { it.status == QueryStatus.Ok }
        }
        return map
    }

    private fun <C : Any> reconcileRestartHost(
        plugin: FeaturePlugin<C>,
        enabled: Boolean,
        projected: C,
        projectedDex: Map<String, QueryResult?>,
        rootCtx: HookContext,
    ): Outcome {
        val id = plugin.id
        val baseline = bootBaselines[id]
            ?: BootBaseline(false, projected, projectedDex).also { bootBaselines[id] = it }
        val matchesBaseline = when {
            !baseline.enabled && !enabled -> true
            baseline.enabled == enabled && baseline.config == projected && baseline.dexSnapshot == projectedDex -> true
            else -> false
        }
        return if (matchesBaseline) {
            if (pendingRestart.remove(id)) {
                HookLog.i("runtime", "feature_pending_restart_cleared feature=$id pkg=${rootCtx.packageName}")
                Outcome.PENDING_CHANGED
            } else {
                Outcome.NOOP
            }
        } else {
            val reason = when {
                !baseline.enabled && enabled -> "enabled"
                baseline.enabled && !enabled -> "disabled"
                baseline.config != projected && baseline.dexSnapshot != projectedDex -> "config_and_dex_changed"
                baseline.dexSnapshot != projectedDex -> "dex_updated"
                else -> "config_changed"
            }
            if (pendingRestart.add(id)) {
                HookLog.w("runtime", "feature_pending_restart feature=$id pkg=${rootCtx.packageName} reason=$reason")
                maybeToastPendingRestart(rootCtx, id)
                Outcome.PENDING_CHANGED
            } else {
                Outcome.NOOP
            }
        }
    }

    private fun maybeToastPendingRestart(rootCtx: HookContext, featureId: String) {
        val pkg = rootCtx.packageName
        val hostName = HostToast.resolveHostLabel(pkg)
        val text = HookStrings.get(HookStrings.Id.RESTART_HOST_TOAST, hostName)
        HostToast.show(
            pkg = pkg,
            text = text,
            duration = Toast.LENGTH_SHORT,
            logScope = "runtime",
            failureEvent = "pending_restart_toast_failed feature=$featureId",
            classLoader = rootCtx.classLoader,
        )
    }

    private fun <C : Any> mount(
        plugin: FeaturePlugin<C>,
        config: C,
        dexSnapshot: Map<String, QueryResult?>,
        dexTable: DexTable?,
        rootCtx: HookContext,
        reason: String,
    ): Boolean {
        val id = plugin.id
        val scope = rootCtx.child(id, dexTable)
        val signal = MutableSignal(config, id)
        var ok = false
        runCatching { plugin.apply(scope, signal) }
            .onSuccess {
                active[id] = ActivePlugin(plugin, scope, signal, config, dexSnapshot)
                HookLog.i(
                    "runtime",
                    "feature_mounted feature=$id reason=$reason hooks=${scope.hookCount} effects=${scope.effectCount}",
                )
                ok = true
            }
            .onFailure {
                runCatching { scope.dispose() }.onFailure { u ->
                    HookLog.w("runtime", "feature_rollback_failed feature=$id pkg=${rootCtx.packageName}", u)
                }
                onError("feature_install_failed feature=$id pkg=${rootCtx.packageName}", it)
            }
        return ok
    }

    private fun unmount(entry: ActivePlugin<*>, reason: String, pkg: String) {
        val id = entry.plugin.id
        runCatching { entry.dispose() }
            .onSuccess {
                HookLog.i("runtime", "feature_unmounted feature=$id reason=$reason")
            }
            .onFailure {
                onError("feature_unmount_failed feature=$id pkg=$pkg", it)
            }
    }
}
