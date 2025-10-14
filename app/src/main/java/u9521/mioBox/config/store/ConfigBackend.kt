package u9521.mioBox.config.store

/**
 * Thin key-value storage backend for [ConfigStore].
 */
interface ConfigBackend {

    fun getBoolean(key: String, default: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)

    fun getInt(key: String, default: Int): Int
    fun putInt(key: String, value: Int)

    fun getLong(key: String, default: Long): Long
    fun putLong(key: String, value: Long)

    fun getFloat(key: String, default: Float): Float
    fun putFloat(key: String, value: Float)

    fun getString(key: String, default: String): String
    fun putString(key: String, value: String)

    fun getStringSet(key: String, default: Set<String>): Set<String>
    fun putStringSet(key: String, value: Set<String>)

    /** Returns a snapshot of all non-null entries; sets are returned as independent copies. */
    fun readAll(): Map<String, Any>

    /** Writes [data] into the backend, clearing existing entries first when [clearFirst] is true. */
    fun writeAll(data: Map<String, Any>, clearFirst: Boolean)

    /** Registers a callback for external key mutations, or clears it when null. */
    fun setOnChangeListener(listener: ((key: String) -> Unit)?) {}

    /** Releases any listener or external resource held by this backend. */
    fun close() {}
}
