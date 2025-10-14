package u9521.mioBox.hook.kernel

import io.github.libxposed.api.XposedInterface.HookHandle
import u9521.mioBox.config.deobfuscation.DexTable
import u9521.mioBox.hook.base.HookLog
import java.util.concurrent.atomic.AtomicBoolean

/** Internal capability allowing extension layers to track hook handles inside [EffectScope]. */
internal interface HookTrackable {
    fun trackHook(handle: HookHandle): Disposer
}

/** Internal capability exposing a package's precomputed [DexTable] to extension layers. */
internal interface DexTableHolder {
    val dexTable: DexTable?
}

/**
 * Per-feature LIFO disposer container.
 *
 * Every registered action is wrapped in an idempotent [Disposer] so repeated or out-of-order
 * disposal runs each cleanup action at most once.
 */
class EffectScope(
    private val ownerId: String = "scope",
    private val packageName: String = "",
) : Disposer {
    private val lock = Any()
    private val disposers = ArrayDeque<Entry>()
    private var disposed = false

    @Volatile
    var effectCount: Int = 0
        private set

    @Volatile
    var hookCount: Int = 0
        private set

    val isDisposed: Boolean
        get() = synchronized(lock) { disposed }

    fun onDispose(action: () -> Unit): Disposer = register(isHook = false, action = action)

    internal fun onHookDispose(action: () -> Unit): Disposer = register(isHook = true, action = action)

    private fun register(isHook: Boolean, action: () -> Unit): Disposer {
        val entry = Entry(action)
        val runImmediately = synchronized(lock) {
            if (disposed) {
                true
            } else {
                if (isHook) hookCount++ else effectCount++
                disposers.addLast(entry)
                false
            }
        }
        if (runImmediately) {
            entry.invoke(ownerId, packageName)
            return NoOpDisposer
        }
        return Disposer {
            synchronized(lock) {
                disposers.remove(entry)
            }
            entry.invoke(ownerId, packageName)
        }
    }

    override fun dispose() {
        val snapshot = synchronized(lock) {
            if (disposed) return
            disposed = true
            val items = ArrayList<Entry>(disposers.size)
            while (disposers.isNotEmpty()) {
                items.add(disposers.removeLast())
            }
            items
        }
        snapshot.forEach { it.invoke(ownerId, packageName) }
    }

    private class Entry(private val action: () -> Unit) {
        private val ran = AtomicBoolean(false)

        fun invoke(ownerId: String, packageName: String) {
            if (!ran.compareAndSet(false, true)) return
            runCatching { action() }
                .onFailure { HookLog.w("runtime", "effect_dispose_failed owner=$ownerId pkg=$packageName", it) }
        }
    }

    private object NoOpDisposer : Disposer {
        override fun dispose() = Unit
    }
}
