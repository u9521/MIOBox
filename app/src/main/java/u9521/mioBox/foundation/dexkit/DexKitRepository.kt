package u9521.mioBox.foundation.dexkit

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import u9521.mioBox.R
import u9521.mioBox.config.deobfuscation.DexCrc
import u9521.mioBox.config.deobfuscation.DexTable
import u9521.mioBox.config.deobfuscation.QueryStatus
import u9521.mioBox.config.deobfuscation.TableValidation
import u9521.mioBox.config.model.PrefKey
import u9521.mioBox.hook.dex.DexQueryRegistry
import java.util.concurrent.ConcurrentHashMap

/** Computes per-scope deobfuscation-table status and rebuilds tables. */
object DexKitRepository {
    private val _status = MutableStateFlow<Map<String, DexStatus>>(emptyMap())
    val status: StateFlow<Map<String, DexStatus>> = _status

    private val tableCache = ConcurrentHashMap<String, DexTable>()

    /** Store bound to the framework service; updated when the service binds or dies. */
    @Volatile
    var store: DexTableStore? = null
        set(value) {
            field = value
            tableCache.clear()
        }

    val requiringPackages: List<String>
        get() = DexQueryRegistry.REQUIRING

    fun hasFailedQuery(key: PrefKey<*>): Boolean = hasFailedQuery(key.name)

    fun hasFailedQuery(keyName: String): Boolean =
        DexQueryRegistry.queriesFor(keyName).any { !isQueryOk(it.packageName, it.queryId) }

    fun failedQueriesFor(key: PrefKey<*>): List<String> = failedQueriesFor(key.name)

    fun failedQueriesFor(keyName: String): List<String> =
        DexQueryRegistry.queriesFor(keyName)
            .filter { !isQueryOk(it.packageName, it.queryId) }
            .map { it.queryId }
            .distinct()

    fun cachedTable(pkg: String): DexTable? =
        tableCache[pkg] ?: store?.get(pkg)?.also { tableCache[pkg] = it }

    /** True when [queryId] resolved ok for [pkg]; not-installed / in-progress count as ok (no error tint). */
    fun isQueryOk(pkg: String, queryId: String): Boolean {
        val st = _status.value[pkg]?.state
        if (st == null || st == DexState.NotInstalled || st == DexState.Generating) return true
        val table = cachedTable(pkg) ?: return false
        return table.query(queryId)?.status == QueryStatus.Ok
    }

    fun refresh(context: Context, store: DexTableStore?) {
        val map = LinkedHashMap<String, DexStatus>()
        for (pkg in DexQueryRegistry.REQUIRING) map[pkg] = compute(context, pkg, store)
        _status.value = map
    }

    @Suppress("UNUSED_PARAMETER")
    fun mark(context: Context, pkg: String, state: DexState, message: String = "") {
        _status.value += (pkg to DexStatus(pkg, state, message))
    }

    /** Rebuilds a package's table (DexKit) on the current thread; updates status. */
    fun regenerate(context: Context, store: DexTableStore?, pkg: String) {
        mark(context, pkg, DexState.Generating)
        when (val result = DexGenerator.generate(context, pkg)) {
            is DexGenerator.GenerateResult.Success -> {
                store?.put(result.table)
                tableCache[pkg] = result.table
                _status.value += (pkg to DexStatus(pkg, DexState.Ready))
            }

            is DexGenerator.GenerateResult.Failure -> {
                _status.value += (pkg to DexStatus(pkg, DexState.Failed, result.reason))
            }
        }
    }

    /** Regenerates every installed scope whose table is missing or stale. */
    fun regenerateNeeded(context: Context, store: DexTableStore?) {
        for (pkg in DexQueryRegistry.REQUIRING) {
            when (compute(context, pkg, store).state) {
                DexState.NotGenerated, DexState.Stale, DexState.Failed -> regenerate(context, store, pkg)
                else -> {}
            }
        }
    }

    /** Force-rebuilds every installed scope's table regardless of its current state. */
    fun regenerateAll(context: Context, store: DexTableStore?) {
        for (pkg in DexQueryRegistry.REQUIRING) {
            if (compute(context, pkg, store).state == DexState.NotInstalled) continue
            regenerate(context, store, pkg)
        }
    }

    private fun compute(context: Context, pkg: String, store: DexTableStore?): DexStatus {
        val spec = DexQueryRegistry.specOf(pkg) ?: return DexStatus(
            pkg,
            DexState.Failed,
            context.getString(R.string.dex_err_unknown_scope),
        )
        val ai = runCatching { context.packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
            ?: return DexStatus(pkg, DexState.NotInstalled)
        val current = DexCrc.read(ai.sourceDir) ?: return DexStatus(
            pkg,
            DexState.Failed,
            context.getString(R.string.dex_err_read_apk),
        )
        val stored = store?.get(pkg)
        if (stored == null) {
            tableCache.remove(pkg)
            return DexStatus(pkg, DexState.NotGenerated)
        }
        tableCache[pkg] = stored
        return when (stored.validate(spec, current)) {
            TableValidation.Valid -> DexStatus(pkg, DexState.Ready)
            TableValidation.FormatMismatch -> DexStatus(
                pkg,
                DexState.Stale,
                context.getString(R.string.dex_err_format_changed),
            )

            TableValidation.SchemaMismatch -> DexStatus(
                pkg,
                DexState.Stale,
                context.getString(R.string.dex_err_schema_updated),
            )

            TableValidation.QueriesMismatch -> DexStatus(
                pkg,
                DexState.Stale,
                context.getString(R.string.dex_err_queries_changed),
            )

            TableValidation.CrcMismatch -> DexStatus(
                pkg,
                DexState.Stale,
                context.getString(R.string.dex_err_apk_updated),
            )
        }
    }
}
