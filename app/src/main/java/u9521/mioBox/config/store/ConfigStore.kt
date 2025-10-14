package u9521.mioBox.config.store

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import u9521.mioBox.config.model.BoolKey
import u9521.mioBox.config.model.FloatKey
import u9521.mioBox.config.model.IntKey
import u9521.mioBox.config.model.LongKey
import u9521.mioBox.config.model.PrefKey
import u9521.mioBox.config.model.StringKey
import u9521.mioBox.config.model.StringSetKey

/**
 * Reactive configuration store backed by a hot-swappable [ConfigBackend].
 *
 * Holds one lazy [MutableState] per accessed key so Compose UI keeps stable state handles
 * across backend swaps ([swapBackend] / [detachToMemory]) while [snapshot] and [restore]
 * run atomically under [lock].
 */
class ConfigStore(initialBackend: ConfigBackend = MemoryConfigBackend()) {

    private val lock = Any()
    private var backend: ConfigBackend = initialBackend

    private val boolStates = mutableMapOf<String, MutableState<Boolean>>()
    private val intStates = mutableMapOf<String, MutableState<Int>>()
    private val longStates = mutableMapOf<String, MutableState<Long>>()
    private val floatStates = mutableMapOf<String, MutableState<Float>>()
    private val stringStates = mutableMapOf<String, MutableState<String>>()
    private val stringSetStates = mutableMapOf<String, MutableState<Set<String>>>()

    private val boolDefaults = mutableMapOf<String, Boolean>()
    private val intDefaults = mutableMapOf<String, Int>()
    private val longDefaults = mutableMapOf<String, Long>()
    private val floatDefaults = mutableMapOf<String, Float>()
    private val stringDefaults = mutableMapOf<String, String>()
    private val stringSetDefaults = mutableMapOf<String, Set<String>>()

    private val _writeEvents = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** Emits after each completed write via [put] or [restore] (when `emitWriteEvent` is true). */
    val writeEvents: SharedFlow<Unit> = _writeEvents.asSharedFlow()

    init {
        attachListener(initialBackend)
    }

    private fun attachListener(target: ConfigBackend) {
        target.setOnChangeListener { key -> onBackendKeyChanged(target, key) }
    }

    /** Closes the current backend, binds [newBackend], and refreshes all cached states in place. */
    fun swapBackend(newBackend: ConfigBackend) {
        synchronized(lock) {
            swapBackendLocked(newBackend)
        }
    }

    /**
     * Switches to a [MemoryConfigBackend], optionally seeded from the current backend's snapshot
     * to avoid UI flicker when remote preferences disconnect.
     */
    fun detachToMemory(preserveSnapshot: Boolean = true) {
        synchronized(lock) {
            if (backend is MemoryConfigBackend && preserveSnapshot) return
            val snapshot = if (preserveSnapshot) {
                runCatching { backend.readAll() }.getOrDefault(emptyMap())
            } else {
                emptyMap()
            }
            swapBackendLocked(MemoryConfigBackend(snapshot))
        }
    }

    private fun swapBackendLocked(newBackend: ConfigBackend) {
        val old = backend
        old.setOnChangeListener(null)
        old.close()
        backend = newBackend
        attachListener(newBackend)
        refreshCachedStates(newBackend.readAll())
    }

    private fun onBackendKeyChanged(source: ConfigBackend, key: String) {
        synchronized(lock) {
            if (backend !== source) return
            when {
                boolStates.containsKey(key) -> updateIfChanged(
                    boolStates.getValue(key),
                    backend.getBoolean(key, boolDefaults[key] ?: false),
                )

                intStates.containsKey(key) -> updateIfChanged(
                    intStates.getValue(key),
                    backend.getInt(key, intDefaults[key] ?: 0),
                )

                longStates.containsKey(key) -> updateIfChanged(
                    longStates.getValue(key),
                    backend.getLong(key, longDefaults[key] ?: 0L),
                )

                floatStates.containsKey(key) -> updateIfChanged(
                    floatStates.getValue(key),
                    backend.getFloat(key, floatDefaults[key] ?: 0f),
                )

                stringStates.containsKey(key) -> updateIfChanged(
                    stringStates.getValue(key),
                    backend.getString(key, stringDefaults[key] ?: ""),
                )

                stringSetStates.containsKey(key) -> updateIfChanged(
                    stringSetStates.getValue(key),
                    backend.getStringSet(key, stringSetDefaults[key] ?: emptySet()),
                )
            }
        }
    }

    private fun <T> updateIfChanged(state: MutableState<T>, next: T) {
        if (state.value != next) state.value = next
    }

    // ── Read (reactive) ──────────────────────────────────────────

    private inline fun <T : Any> getOrCreateState(
        key: PrefKey<T>,
        states: MutableMap<String, MutableState<T>>,
        defaults: MutableMap<String, T>,
        crossinline create: (T) -> MutableState<T>,
    ): State<T> = synchronized(lock) {
        states.getOrPut(key.name) {
            defaults[key.name] = key.default
            create(key.default)
        }
    }

    fun state(key: BoolKey): State<Boolean> =
        getOrCreateState(key, boolStates, boolDefaults) { mutableStateOf(backend.getBoolean(key.name, it)) }

    fun state(key: IntKey): State<Int> =
        getOrCreateState(key, intStates, intDefaults) { mutableIntStateOf(backend.getInt(key.name, it)) }

    fun state(key: LongKey): State<Long> =
        getOrCreateState(key, longStates, longDefaults) { mutableLongStateOf(backend.getLong(key.name, it)) }

    fun state(key: FloatKey): State<Float> =
        getOrCreateState(key, floatStates, floatDefaults) { mutableFloatStateOf(backend.getFloat(key.name, it)) }

    fun state(key: StringKey): State<String> =
        getOrCreateState(key, stringStates, stringDefaults) { mutableStateOf(backend.getString(key.name, it)) }

    fun state(key: StringSetKey): State<Set<String>> =
        getOrCreateState(key, stringSetStates, stringSetDefaults) {
            mutableStateOf(backend.getStringSet(key.name, it))
        }

    // ── Read (snapshot) ──────────────────────────────────────────

    fun get(key: BoolKey): Boolean = state(key).value

    fun get(key: IntKey): Int = state(key).value

    fun get(key: LongKey): Long = state(key).value

    fun get(key: FloatKey): Float = state(key).value

    fun get(key: StringKey): String = state(key).value

    fun get(key: StringSetKey): Set<String> = state(key).value

    // ── Write ────────────────────────────────────────────────────

    private inline fun <T : Any> writeKey(
        name: String,
        value: T,
        states: MutableMap<String, MutableState<T>>,
        crossinline backendWrite: ConfigBackend.() -> Unit,
    ) {
        synchronized(lock) {
            states[name]?.let { updateIfChanged(it, value) }
            backend.backendWrite()
        }
        _writeEvents.tryEmit(Unit)
    }

    fun put(key: BoolKey, value: Boolean) =
        writeKey(key.name, value, boolStates) { putBoolean(key.name, value) }

    fun put(key: IntKey, value: Int) =
        writeKey(key.name, value, intStates) { putInt(key.name, value) }

    fun put(key: LongKey, value: Long) =
        writeKey(key.name, value, longStates) { putLong(key.name, value) }

    fun put(key: FloatKey, value: Float) =
        writeKey(key.name, value, floatStates) { putFloat(key.name, value) }

    fun put(key: StringKey, value: String) =
        writeKey(key.name, value, stringStates) { putString(key.name, value) }

    fun put(key: StringSetKey, value: Set<String>) =
        writeKey(key.name, value.toSet(), stringSetStates) { putStringSet(key.name, value) }

    // ── Snapshot & Restore ───────────────────────────────────────

    /** Captures an atomic point-in-time snapshot of all entries and backend persistence. */
    fun snapshot(): ConfigSnapshot = synchronized(lock) {
        ConfigSnapshot(
            entries = backend.readAll(),
            isPersistent = backend !is MemoryConfigBackend,
        )
    }

    /**
     * Atomically writes [data] to the active backend and refreshes cached Compose states.
     * Aborts without modifying the backend if [expectedPersistent] no longer matches.
     */
    fun restore(
        data: Map<String, Any>,
        clearFirst: Boolean = true,
        expectedPersistent: Boolean? = null,
        emitWriteEvent: Boolean = true,
    ): RestoreResult {
        val actualPersistent = synchronized(lock) {
            val persistent = backend !is MemoryConfigBackend
            if (expectedPersistent != null && persistent != expectedPersistent) {
                return RestoreResult.TargetChanged(persistent)
            }
            backend.writeAll(data, clearFirst)
            refreshCachedStates(backend.readAll())
            persistent
        }
        if (emitWriteEvent) _writeEvents.tryEmit(Unit)
        return RestoreResult.Applied(data.size, actualPersistent)
    }

    private fun refreshCachedStates(data: Map<String, Any>) {
        for ((k, state) in boolStates)
            updateIfChanged(state, data[k] as? Boolean ?: boolDefaults[k] ?: false)
        for ((k, state) in intStates)
            updateIfChanged(state, data[k] as? Int ?: intDefaults[k] ?: 0)
        for ((k, state) in longStates)
            updateIfChanged(state, data[k] as? Long ?: longDefaults[k] ?: 0L)
        for ((k, state) in floatStates)
            updateIfChanged(state, data[k] as? Float ?: floatDefaults[k] ?: 0f)
        for ((k, state) in stringStates)
            updateIfChanged(state, data[k] as? String ?: stringDefaults[k] ?: "")
        for ((k, state) in stringSetStates)
            @Suppress("UNCHECKED_CAST")
            updateIfChanged(state, (data[k] as? Set<String>)?.toSet() ?: stringSetDefaults[k] ?: emptySet())
    }
}

/** Point-in-time export captured from [ConfigStore.snapshot]. */
data class ConfigSnapshot(
    val entries: Map<String, Any>,
    val isPersistent: Boolean,
)

/** Outcome of [ConfigStore.restore] after comparing `expectedPersistent` against the live backend. */
sealed interface RestoreResult {
    data class Applied(val count: Int, val isPersistent: Boolean) : RestoreResult
    data class TargetChanged(val actualPersistent: Boolean) : RestoreResult
}
