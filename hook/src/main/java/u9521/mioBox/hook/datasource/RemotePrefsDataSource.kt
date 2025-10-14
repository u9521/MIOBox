package u9521.mioBox.hook.datasource

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.kernel.ConfigDataSource
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.Disposer
import u9521.mioBox.hook.kernel.EmptyConfigSnapshot
import u9521.mioBox.hook.kernel.MapConfigSnapshot
import java.util.concurrent.atomic.AtomicBoolean

/** [ConfigDataSource] backed by libxposed remote [SharedPreferences] with debounced change notifications. */
class RemotePrefsDataSource(
    private val prefs: SharedPreferences?,
    private val packageName: String,
    private val debounceMs: Long = DEBOUNCE_MS,
) : ConfigDataSource {
    override fun loadInitial(): ConfigSnapshot {
        val sp = prefs ?: return EmptyConfigSnapshot
        return runCatching { MapConfigSnapshot(sp.all) }
            .onFailure { HookLog.w("config", "prefs_snapshot_failed pkg=$packageName", it) }
            .getOrDefault(EmptyConfigSnapshot)
    }

    override fun startObserving(onChange: (ConfigSnapshot) -> Unit): Disposer {
        val sp = prefs ?: return Disposer {}
        val looper = Looper.getMainLooper() ?: Looper.myLooper()
        if (looper == null) {
            HookLog.w("config", "prefs_looper_unavailable pkg=$packageName")
            return Disposer {}
        }
        val handler = Handler(looper)
        val emitTask = Runnable { onChange(loadInitial()) }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            handler.removeCallbacks(emitTask)
            handler.postDelayed(emitTask, debounceMs)
        }
        val registered = runCatching {
            sp.registerOnSharedPreferenceChangeListener(listener)
            true
        }.onFailure {
            HookLog.e("config", "prefs_listener_register_failed pkg=$packageName", it)
        }.getOrDefault(false)
        if (!registered) return Disposer {}

        val disposed = AtomicBoolean(false)
        return Disposer {
            if (!disposed.compareAndSet(false, true)) return@Disposer
            handler.removeCallbacks(emitTask)
            runCatching { sp.unregisterOnSharedPreferenceChangeListener(listener) }
                .onFailure { HookLog.w("config", "prefs_unregister_failed pkg=$packageName", it) }
        }
    }

    private companion object {
        const val DEBOUNCE_MS = 250L
    }
}
