package u9521.mioBox.config.store

import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * [SharedPreferences]-backed [ConfigBackend] for local or Xposed remote preferences.
 */
class SpConfigBackend(private val sp: SharedPreferences) : ConfigBackend {

    @Volatile
    private var changeListener: ((key: String) -> Unit)? = null

    private val spListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null) changeListener?.invoke(key)
    }

    override fun getBoolean(key: String, default: Boolean): Boolean = sp.getBoolean(key, default)

    override fun putBoolean(key: String, value: Boolean) {
        sp.edit { putBoolean(key, value) }
    }

    override fun getInt(key: String, default: Int): Int = sp.getInt(key, default)

    override fun putInt(key: String, value: Int) {
        sp.edit { putInt(key, value) }
    }

    override fun getLong(key: String, default: Long): Long = sp.getLong(key, default)

    override fun putLong(key: String, value: Long) {
        sp.edit { putLong(key, value) }
    }

    override fun getFloat(key: String, default: Float): Float = sp.getFloat(key, default)

    override fun putFloat(key: String, value: Float) {
        sp.edit { putFloat(key, value) }
    }

    override fun getString(key: String, default: String): String =
        sp.getString(key, default) ?: default

    override fun putString(key: String, value: String) {
        sp.edit { putString(key, value) }
    }

    override fun getStringSet(key: String, default: Set<String>): Set<String> =
        sp.getStringSet(key, default)?.toSet() ?: default

    override fun putStringSet(key: String, value: Set<String>) {
        sp.edit { putStringSet(key, value.toSet()) }
    }

    override fun readAll(): Map<String, Any> = buildMap {
        for ((k, v) in sp.all) {
            when (v) {
                null -> Unit
                is Set<*> -> put(k, v.toSet())
                else -> put(k, v)
            }
        }
    }

    override fun writeAll(data: Map<String, Any>, clearFirst: Boolean) {
        // Synchronous commit keeps RCU transactions immediately consistent for subsequent reads.
        sp.edit(commit = true) {
            if (clearFirst) clear()
            for ((k, v) in data) {
                when (v) {
                    is Boolean -> putBoolean(k, v)
                    is Int -> putInt(k, v)
                    is Long -> putLong(k, v)
                    is Float -> putFloat(k, v)
                    is String -> putString(k, v)
                    is Set<*> -> @Suppress("UNCHECKED_CAST") {
                        putStringSet(k, (v as Set<String>).toSet())
                    }
                }
            }
        }
    }

    override fun setOnChangeListener(listener: ((key: String) -> Unit)?) {
        sp.unregisterOnSharedPreferenceChangeListener(spListener)
        changeListener = listener
        if (listener != null) {
            sp.registerOnSharedPreferenceChangeListener(spListener)
        }
    }

    override fun close() {
        sp.unregisterOnSharedPreferenceChangeListener(spListener)
        changeListener = null
    }
}
