package u9521.mioBox.foundation.system

import android.content.Context
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import u9521.mioBox.config.PrefsGroups
import u9521.mioBox.config.store.ConfigStore
import u9521.mioBox.config.store.SpConfigBackend
import u9521.mioBox.foundation.dexkit.DexKitRepository
import u9521.mioBox.foundation.dexkit.DexTableStore
import kotlin.time.Duration.Companion.seconds

/** Binding lifecycle state of the libxposed framework service. */
enum class LspServiceState {
    Binding,
    Ready,
    Disconnected,
}

/**
 * Push-driven libxposed service lifecycle manager.
 *
 * Starts in [LspServiceState.Binding], falls back to [LspServiceState.Disconnected] after 5s
 * without a bind callback, and switches [ConfigStore] / [DexKitRepository.store] on bind or death.
 */
class LspServiceManager : XposedServiceHelper.OnServiceListener {

    private val lock = Any()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var started = false
    private var bindTimeoutJob: Job? = null
    private lateinit var appContext: Context
    private lateinit var targetStore: ConfigStore

    private val _state = MutableStateFlow(LspServiceState.Binding)
    val state: StateFlow<LspServiceState> = _state.asStateFlow()

    @Volatile
    var service: XposedService? = null
        private set

    fun start(context: Context, configStore: ConfigStore) {
        synchronized(lock) {
            if (started) return
            started = true
            appContext = context.applicationContext
            targetStore = configStore
        }
        // Register outside lock; appContext/targetStore are already set if a cached binder replays inline.
        XposedServiceHelper.registerListener(this)
        synchronized(lock) {
            if (service == null && _state.value == LspServiceState.Binding) {
                startBindTimeoutLocked()
            }
        }
    }

    override fun onServiceBind(service: XposedService) {
        synchronized(lock) {
            bindTimeoutJob?.cancel()
            bindTimeoutJob = null
            this.service = service
        }
        adoptRemote(service)
    }

    override fun onServiceDied(service: XposedService) {
        synchronized(lock) {
            if (this.service != null && this.service !== service) return
            bindTimeoutJob?.cancel()
            bindTimeoutJob = null
            this.service = null
            DexKitRepository.store = null
            if (::targetStore.isInitialized) {
                targetStore.detachToMemory(preserveSnapshot = true)
            }
            _state.value = LspServiceState.Disconnected
        }
    }

    private fun startBindTimeoutLocked() {
        bindTimeoutJob?.cancel()
        bindTimeoutJob = ioScope.launch {
            delay(SERVICE_BIND_TIMEOUT)
            synchronized(lock) {
                if (service == null) {
                    _state.compareAndSet(LspServiceState.Binding, LspServiceState.Disconnected)
                }
            }
        }
    }

    private fun adoptRemote(service: XposedService) {
        val remoteResult = runCatching {
            service.getRemotePreferences(PrefsGroups.CONFIG)
        }
        val storeToRefresh = synchronized(lock) {
            // Service died or was superseded during blocking IPC; discard stale preferences.
            if (this.service !== service) return
            bindTimeoutJob?.cancel()
            bindTimeoutJob = null
            val remote = remoteResult.getOrNull()
            val dexStore = if (remote != null) runCatching { DexTableStore(service) }.getOrNull() else null
            if (remote == null || dexStore == null) {
                this.service = null
                DexKitRepository.store = null
                targetStore.detachToMemory(preserveSnapshot = true)
                _state.value = LspServiceState.Disconnected
                return
            }
            targetStore.swapBackend(SpConfigBackend(remote))
            DexKitRepository.store = dexStore
            _state.value = LspServiceState.Ready
            dexStore
        }
        ioScope.launch {
            DexKitRepository.refresh(appContext, storeToRefresh)
            DexKitRepository.regenerateNeeded(appContext, storeToRefresh)
        }
    }

    companion object {
        private val SERVICE_BIND_TIMEOUT = 5.seconds
    }
}
