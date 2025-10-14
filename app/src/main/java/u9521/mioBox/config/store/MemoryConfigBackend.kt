package u9521.mioBox.config.store

/**
 * Ephemeral in-memory [ConfigBackend] used before remote preferences bind and in Playground.
 */
class MemoryConfigBackend(initialValues: Map<String, Any> = emptyMap()) : ConfigBackend {

    private val store = mutableMapOf<String, Any>()

    init {
        writeAll(initialValues, clearFirst = false)
    }

    override fun getBoolean(key: String, default: Boolean): Boolean =
        store[key] as? Boolean ?: default

    override fun putBoolean(key: String, value: Boolean) {
        store[key] = value
    }

    override fun getInt(key: String, default: Int): Int =
        store[key] as? Int ?: default

    override fun putInt(key: String, value: Int) {
        store[key] = value
    }

    override fun getLong(key: String, default: Long): Long =
        store[key] as? Long ?: default

    override fun putLong(key: String, value: Long) {
        store[key] = value
    }

    override fun getFloat(key: String, default: Float): Float =
        store[key] as? Float ?: default

    override fun putFloat(key: String, value: Float) {
        store[key] = value
    }

    override fun getString(key: String, default: String): String =
        store[key] as? String ?: default

    override fun putString(key: String, value: String) {
        store[key] = value
    }

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, default: Set<String>): Set<String> =
        (store[key] as? Set<String>)?.toSet() ?: default

    override fun putStringSet(key: String, value: Set<String>) {
        store[key] = value.toSet()
    }

    override fun readAll(): Map<String, Any> = buildMap(store.size) {
        for ((k, v) in store) {
            put(k, if (v is Set<*>) v.toSet() else v)
        }
    }

    override fun writeAll(data: Map<String, Any>, clearFirst: Boolean) {
        if (clearFirst) store.clear()
        for ((k, v) in data) {
            when (v) {
                is Boolean, is Int, is Long, is Float, is String -> store[k] = v
                is Set<*> -> @Suppress("UNCHECKED_CAST") {
                    store[k] = (v as Set<String>).toSet()
                }
            }
        }
    }
}
