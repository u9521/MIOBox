package u9521.mioBox.hook.datasource

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import u9521.mioBox.config.deobfuscation.DexCrc
import u9521.mioBox.config.deobfuscation.DexEntryCrc
import u9521.mioBox.config.deobfuscation.DexTable
import u9521.mioBox.config.deobfuscation.TableValidation
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.dex.DexQueryRegistry
import u9521.mioBox.hook.kernel.DexTableDataSource
import u9521.mioBox.hook.kernel.Disposer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Fail-closed [DexTableDataSource] backed by libxposed remote [SharedPreferences].
 *
 * Reads the package's precomputed [DexTable], validates its format version, per-package schema
 * version, query ID set, and APK DEX CRCs, and observes live updates published by the manager app.
 */
class RemoteDexTableDataSource(
    private val prefs: SharedPreferences?,
    private val packageName: String,
    private val sourceDir: String?,
    private val debounceMs: Long = DEBOUNCE_MS,
    private val onRejected: (TableValidation) -> Unit = {},
) : DexTableDataSource {
    private val spec = DexQueryRegistry.specOf(packageName)

    private val currentCrc: List<DexEntryCrc>? by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val dir = sourceDir ?: return@lazy null
        DexCrc.read(dir).also { crc ->
            if (crc == null) HookLog.w("dex", "dex_crc_read_failed pkg=$packageName")
        }
    }

    override fun loadInitial(): DexTable? {
        val pkgSpec = spec ?: return null
        val sp = prefs ?: return null
        val raw = runCatching { sp.getString(packageName, null) }
            .onFailure { HookLog.w("dex", "dex_table_load_failed pkg=$packageName", it) }
            .getOrNull()
        if (raw.isNullOrBlank()) {
            HookLog.w("dex", "dex_table_missing pkg=$packageName")
            return null
        }
        val table = DexTable.fromJson(raw)
        if (table == null) {
            HookLog.w(
                "dex",
                "dex_table_rejected pkg=$packageName reason=${TableValidation.FormatMismatch} detail=invalid_json",
            )
            onRejected(TableValidation.FormatMismatch)
            return null
        }
        val crc = currentCrc ?: return null
        val validation = table.validate(pkgSpec, crc)
        if (validation != TableValidation.Valid) {
            HookLog.w(
                "dex",
                "dex_table_rejected pkg=$packageName reason=$validation format=${table.formatVersion} schema=${table.schemaVersion}",
            )
            onRejected(validation)
            return null
        }
        HookLog.d(
            "dex",
            "dex_table_loaded pkg=$packageName format=${table.formatVersion} schema=${table.schemaVersion} queries=${table.queries.size}",
        )
        return table
    }

    override fun startObserving(onChange: (DexTable?) -> Unit): Disposer {
        if (spec == null) return Disposer {}
        val sp = prefs ?: return Disposer {}
        val looper = Looper.getMainLooper() ?: Looper.myLooper()
        if (looper == null) {
            HookLog.w("dex", "dex_looper_unavailable pkg=$packageName")
            return Disposer {}
        }
        val handler = Handler(looper)
        val emitTask = Runnable { onChange(loadInitial()) }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key != null && key != packageName) return@OnSharedPreferenceChangeListener
            handler.removeCallbacks(emitTask)
            handler.postDelayed(emitTask, debounceMs)
        }
        val registered = runCatching {
            sp.registerOnSharedPreferenceChangeListener(listener)
            true
        }.onFailure {
            HookLog.e("dex", "dex_listener_register_failed pkg=$packageName", it)
        }.getOrDefault(false)
        if (!registered) return Disposer {}

        val disposed = AtomicBoolean(false)
        return Disposer {
            if (!disposed.compareAndSet(false, true)) return@Disposer
            handler.removeCallbacks(emitTask)
            runCatching { sp.unregisterOnSharedPreferenceChangeListener(listener) }
                .onFailure { HookLog.w("dex", "dex_unregister_failed pkg=$packageName", it) }
        }
    }

    private companion object {
        const val DEBOUNCE_MS = 250L
    }
}
