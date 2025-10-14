package u9521.mioBox.hook.kernel

import u9521.mioBox.config.deobfuscation.DexTable
import u9521.mioBox.config.model.BoolKey
import u9521.mioBox.config.model.FloatKey
import u9521.mioBox.config.model.IntKey
import u9521.mioBox.config.model.LongKey
import u9521.mioBox.config.model.PrefKey
import u9521.mioBox.config.model.StringKey
import u9521.mioBox.config.model.StringSetKey

/** Immutable snapshot of module configuration values. */
interface ConfigSnapshot {
    operator fun get(key: BoolKey): Boolean
    operator fun get(key: IntKey): Int
    operator fun get(key: LongKey): Long
    operator fun get(key: FloatKey): Float
    operator fun get(key: StringKey): String
    operator fun get(key: StringSetKey): Set<String>

    /** All stored key-value pairs for projection and diagnostic logging. */
    fun getAll(): Map<String, Any?>
}

/** Immutable map-backed [ConfigSnapshot] with value-based equality. */
class MapConfigSnapshot(values: Map<String, Any?>) : ConfigSnapshot {
    private val data: Map<String, Any?> = LinkedHashMap<String, Any?>(values.size).apply {
        values.forEach { (k, v) ->
            put(
                k,
                if (v is Set<*>) v.mapNotNull { it as? String }.toSet() else v,
            )
        }
    }

    override fun get(key: BoolKey): Boolean =
        (data[key.name] as? Boolean) ?: key.default

    override fun get(key: IntKey): Int =
        (data[key.name] as? Int) ?: key.default

    override fun get(key: LongKey): Long =
        (data[key.name] as? Long) ?: key.default

    override fun get(key: FloatKey): Float =
        (data[key.name] as? Float) ?: key.default

    override fun get(key: StringKey): String =
        (data[key.name] as? String) ?: key.default

    @Suppress("UNCHECKED_CAST")
    override fun get(key: StringSetKey): Set<String> =
        (data[key.name] as? Set<String>) ?: key.default

    override fun getAll(): Map<String, Any?> = data

    override fun equals(other: Any?): Boolean =
        other is MapConfigSnapshot && data == other.data

    override fun hashCode(): Int = data.hashCode()

    override fun toString(): String = "MapConfigSnapshot(keys=${data.keys})"
}

val EmptyConfigSnapshot: ConfigSnapshot = MapConfigSnapshot(emptyMap())

/** Projects a global [ConfigSnapshot] into a plugin-scoped configuration model [C]. */
interface ConfigSpec<C : Any> {
    fun project(snapshot: ConfigSnapshot): C

    /** Whether a change from [oldConfig] to [newConfig] requires unmounting and remounting. */
    fun needsRemount(oldConfig: C, newConfig: C): Boolean = true
}

/** Projects only the declared [keys] from the global snapshot into an immutable sub-snapshot. */
class KeyedConfigSpec(keys: Collection<PrefKey<*>>) : ConfigSpec<ConfigSnapshot> {
    constructor(vararg keys: PrefKey<*>) : this(keys.asList())

    private val keyNames: Set<String> = keys.mapTo(LinkedHashSet(keys.size)) { it.name }

    override fun project(snapshot: ConfigSnapshot): ConfigSnapshot {
        if (keyNames.isEmpty()) return EmptyConfigSnapshot
        val all = snapshot.getAll()
        val subset = LinkedHashMap<String, Any?>(keyNames.size)
        for (keyName in keyNames) {
            if (all.containsKey(keyName)) {
                subset[keyName] = all[keyName]
            }
        }
        return MapConfigSnapshot(subset)
    }
}

/** Observable read-only reactive holder for a plugin configuration value. */
interface ReadOnlySignal<T : Any> {
    val value: T
    fun observe(listener: (T) -> Unit): Disposer
}

/** Process-level configuration source supplying initial snapshots and live change updates. */
interface ConfigDataSource {
    /** Synchronously reads the initial configuration snapshot during cold boot. */
    fun loadInitial(): ConfigSnapshot

    /** Starts observing live changes and returns an idempotent unsubscribe handle. */
    fun startObserving(onChange: (ConfigSnapshot) -> Unit): Disposer
}

/** Process-level deobfuscation table source supplying validated snapshots and live updates. */
interface DexTableDataSource {
    /** Synchronously loads and validates the current table; returns null when missing or invalid. */
    fun loadInitial(): DexTable?

    /** Starts observing live table updates and returns an idempotent unsubscribe handle. */
    fun startObserving(onChange: (DexTable?) -> Unit): Disposer
}

/** No-op [DexTableDataSource] for packages that do not require a deobfuscation table. */
object EmptyDexTableDataSource : DexTableDataSource {
    override fun loadInitial(): DexTable? = null
    override fun startObserving(onChange: (DexTable?) -> Unit): Disposer = Disposer {}
}
