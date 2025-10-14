package u9521.mioBox.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation3.runtime.NavKey
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/** Navigation back stack and result bus. */
@Suppress("unused")
class BreezeNavigator(
    initialKey: NavKey,
) {
    val backStack: SnapshotStateList<NavKey> = mutableStateListOf(initialKey)

    private val resultBus = mutableMapOf<String, MutableSharedFlow<Any>>()

    /**
     * Navigates to [key]. A [BreezeRoute.TabRoute] ([isMainPage]) resets the back stack to [key];
     * every other route is pushed, including one of the same class. Two `Scope("a")` and
     * `Scope("b")` are two pages, not a replacement: use [replace] or [pushOrReplaceSameClass] to
     * swap the top entry instead.
     */
    fun push(key: NavKey) {
        if (key.isMainPage()) {
            if (backStack.size == 1 && current() == key) return
            backStack.clear()
            backStack.add(key)
            return
        }
        if (current() == key) return
        backStack.add(key)
    }

    /**
     * Pushes [key], or swaps the top entry when that entry is already the same class.
     *
     * Use this for a detail that the caller presents as "the open item": opening another one
     * replaces it instead of stacking. Unlike [push] the back stack keeps its size, so one back
     * press still leaves the detail.
     */
    fun pushOrReplaceSameClass(key: NavKey) {
        if (key.isMainPage()) {
            push(key)
            return
        }
        val top = current()
        when {
            top == null -> backStack.add(key)
            top == key -> Unit
            top.javaClass == key.javaClass -> backStack[backStack.lastIndex] = key
            else -> backStack.add(key)
        }
    }

    /** Replaces the top entry; falls back to a push when the stack is empty. */
    fun replace(key: NavKey) {
        if (backStack.isNotEmpty()) {
            backStack[backStack.lastIndex] = key
        } else {
            backStack.add(key)
        }
    }

    /** Replaces the whole stack with [keys]; a no-op on an empty list so the stack is never cleared. */
    fun replaceAll(keys: List<NavKey>) {
        if (keys.isEmpty()) return
        backStack.clear()
        backStack.addAll(keys)
    }

    /** Pops the top entry while keeping the root tab entry so `backStack` is never empty. */
    fun pop() {
        if (backStack.size > 1) {
            backStack.removeLastOrNull()
        }
    }

    /** Pops entries until [predicate] matches the top one, keeping the root tab entry. */
    fun popUntil(predicate: (NavKey) -> Boolean) {
        while (backStack.size > 1 && !predicate(backStack.last())) {
            backStack.removeAt(backStack.lastIndex)
        }
    }

    /** Pushes [route] and opens the result channel named [requestKey]. */
    fun navigateForResult(route: NavKey, requestKey: String) {
        ensureChannel(requestKey)
        push(route)
    }

    /** Publishes [value] on [requestKey] and leaves the page that was collecting it. */
    fun <T : Any> setResult(requestKey: String, value: T) {
        ensureChannel(requestKey).tryEmit(value)
        pop()
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> observeResult(requestKey: String): SharedFlow<T> {
        return ensureChannel(requestKey) as SharedFlow<T>
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun clearResult(requestKey: String) {
        ensureChannel(requestKey).resetReplayCache()
    }

    fun current(): NavKey? {
        return backStack.lastOrNull()
    }

    fun backStackSize(): Int {
        return backStack.size
    }

    private fun ensureChannel(key: String): MutableSharedFlow<Any> {
        return resultBus.getOrPut(key) { MutableSharedFlow(replay = 1, extraBufferCapacity = 0) }
    }

    companion object {
        val Saver: Saver<BreezeNavigator, Any> = listSaver(
            save = { navigator ->
                navigator.backStack.toList()
            },
            restore = { savedList ->
                val initialKey = savedList.firstOrNull() ?: BreezeRoute.TabRoute.Home
                val navigator = BreezeNavigator(initialKey)
                navigator.backStack.clear()
                navigator.backStack.addAll(savedList)
                navigator
            },
        )
    }
}

@Composable
fun rememberBreezeNavigator(startRoute: NavKey): BreezeNavigator {
    return rememberSaveable(startRoute, saver = BreezeNavigator.Saver) {
        BreezeNavigator(startRoute)
    }
}

val LocalBreezeNavigator = staticCompositionLocalOf<BreezeNavigator> {
    error("LocalBreezeNavigator not provided")
}
