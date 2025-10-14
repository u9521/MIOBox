package u9521.mioBox.ui.screen.home

import android.os.Build
import android.system.Os
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import u9521.mioBox.MIOBoxApp
import u9521.mioBox.R
import u9521.mioBox.foundation.dexkit.DexKitRepository
import u9521.mioBox.foundation.system.LspServiceState
import u9521.mioBox.foundation.system.RootChecker
import u9521.mioBox.foundation.system.RootInfo
import u9521.mioBox.foundation.system.getSELinuxStatusRaw
import u9521.mioBox.foundation.system.resolveDeviceName

/** Loads device, LSPosed and root facts for the home tab. */
class HomeViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(buildState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        refresh()
        viewModelScope.launch {
            MIOBoxApp.instance.lspService.state.collect { serviceState ->
                if (serviceState == LspServiceState.Ready) {
                    val info = withContext(Dispatchers.IO) {
                        DexKitRepository.refresh(MIOBoxApp.instance, DexKitRepository.store)
                        readFrameworkInfo()
                    }
                    _uiState.update { state ->
                        state.copy(
                            serviceState = serviceState,
                            frameworkInfo = info,
                            dialog = if (state.dialog == HomeDialog.Inactive) null else state.dialog,
                        )
                    }
                } else {
                    _uiState.update { state ->
                        state.copy(
                            serviceState = serviceState,
                            frameworkInfo = FrameworkInfo(),
                            dialog = if (state.dialog == HomeDialog.FrameworkDetail) null else state.dialog,
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            DexKitRepository.status.collect { map ->
                _uiState.update { it.copy(dexStatuses = map.values.toList()) }
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            val baseState = withContext(Dispatchers.IO) {
                DexKitRepository.refresh(MIOBoxApp.instance, DexKitRepository.store)
                buildState(RootChecker.cachedRootInfo ?: _uiState.value.rootInfo)
            }

            if (RootChecker.cachedRootInfo == null) {
                _uiState.update { current ->
                    baseState.copy(
                        serviceState = current.serviceState,
                        frameworkInfo = current.frameworkInfo,
                        dialog = current.dialog,
                        isLoadingRoot = true,
                        dexStatuses = current.dexStatuses,
                    )
                }
                val rootInfo = withContext(Dispatchers.IO) { RootChecker.queryRootInfo(force = false) }
                _uiState.update { it.copy(rootInfo = rootInfo, isLoadingRoot = false) }
            } else {
                _uiState.update { current ->
                    baseState.copy(
                        serviceState = current.serviceState,
                        frameworkInfo = current.frameworkInfo,
                        dialog = current.dialog,
                        rootInfo = RootChecker.cachedRootInfo ?: RootInfo(),
                        dexStatuses = current.dexStatuses,
                    )
                }
            }
        }
    }

    /** Opens the framework detail sheet and refreshes its facts once from the bound service. */
    fun openFrameworkDetail() {
        _uiState.update { it.copy(dialog = HomeDialog.FrameworkDetail) }
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) { readFrameworkInfo() }
            _uiState.update { current ->
                if (current.serviceState == LspServiceState.Ready) current.copy(frameworkInfo = info) else current
            }
        }
    }

    fun refreshRootInfo() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingRoot = true) }
            val rootInfo = withContext(Dispatchers.IO) { RootChecker.queryRootInfo(force = true) }
            _uiState.update { it.copy(rootInfo = rootInfo, isLoadingRoot = false) }
        }
    }

    /** Opens [dialog]; a second call for the same dialog is a no-op. */
    fun showDialog(dialog: HomeDialog) {
        _uiState.update { it.copy(dialog = dialog) }
    }

    fun dismissDialog() {
        _uiState.update { it.copy(dialog = null) }
    }

    /** Reads framework name/version/API/capabilities/scope/targets; empty when the service is absent. */
    private fun readFrameworkInfo(): FrameworkInfo {
        val svc = MIOBoxApp.instance.lspService.service ?: return FrameworkInfo()
        return runCatching {
            FrameworkInfo(
                active = true,
                apiVersion = svc.apiVersion,
                frameworkName = svc.frameworkName,
                frameworkVersion = svc.frameworkVersion,
                frameworkVersionCode = svc.frameworkVersionCode,
                properties = svc.frameworkProperties,
                scope = svc.scope,
                runningTargets = svc.runningTargets.size,
            )
        }.getOrDefault(FrameworkInfo())
    }

    private fun buildState(rootInfo: RootInfo = RootInfo()): HomeUiState {
        val context = MIOBoxApp.instance
        val packageInfo = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.versionName + " (" + info.longVersionCode + ")"
        }.getOrDefault("1.0")

        val kernelRelease =
            runCatching { Os.uname().release }.getOrDefault(context.getString(R.string.seccomp_status_unknown))
        val seccomp = runCatching { Os.prctl(21, 0, 0, 0, 0) }.getOrDefault(-1)
        val serviceState = context.lspService.state.value

        return HomeUiState(
            serviceState = serviceState,
            systemInfo = SystemInfo(
                deviceModel = resolveDeviceName(),
                kernelVersion = kernelRelease,
                managerVersion = packageInfo,
                fingerprint = Build.FINGERPRINT,
                selinuxStatus = getSELinuxStatusRaw(),
                seccompStatus = seccomp,
            ),
            rootInfo = rootInfo,
            frameworkInfo = if (serviceState == LspServiceState.Ready) readFrameworkInfo() else FrameworkInfo(),
        )
    }

    companion object {
        fun factory(): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = HomeViewModel() as T
        }
    }
}
