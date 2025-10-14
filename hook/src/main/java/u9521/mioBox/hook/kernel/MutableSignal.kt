package u9521.mioBox.hook.kernel

import u9521.mioBox.hook.base.HookLog
import java.util.concurrent.atomic.AtomicBoolean

/** Thread-safe [ReadOnlySignal] implementation with idempotent observer disposal. */
class MutableSignal<T : Any>(
    initial: T,
    private val ownerId: String = "signal",
) : ReadOnlySignal<T> {
    private val lock = Any()
    private val observers = ArrayList<(T) -> Unit>()

    @Volatile
    private var current: T = initial

    override val value: T
        get() = current

    fun emit(next: T) {
        val snapshot = synchronized(lock) {
            if (current == next) return
            current = next
            ArrayList(observers)
        }
        snapshot.forEach { listener ->
            runCatching { listener(next) }
                .onFailure { HookLog.w("runtime", "signal_observer_failed owner=$ownerId", it) }
        }
    }

    override fun observe(listener: (T) -> Unit): Disposer {
        synchronized(lock) {
            observers.add(listener)
        }
        val disposed = AtomicBoolean(false)
        return Disposer {
            if (!disposed.compareAndSet(false, true)) return@Disposer
            synchronized(lock) {
                observers.remove(listener)
            }
        }
    }
}
