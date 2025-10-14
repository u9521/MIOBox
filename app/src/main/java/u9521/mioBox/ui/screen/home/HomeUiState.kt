package u9521.mioBox.ui.screen.home

import androidx.compose.runtime.Immutable
import u9521.mioBox.foundation.dexkit.DexStatus
import u9521.mioBox.foundation.system.LspServiceState
import u9521.mioBox.foundation.system.RootInfo

/** Device and process facts rendered on the home tab. */
@Immutable
data class SystemInfo(
    val deviceModel: String = "",
    val kernelVersion: String = "",
    val managerVersion: String = "",
    val fingerprint: String = "",
    val selinuxStatus: String = "",
    val seccompStatus: Int = -1,
)

/** LSPosed framework facts surfaced by the Working card and its detail dialog. */
@Immutable
data class FrameworkInfo(
    val active: Boolean = false,
    val apiVersion: Int = -1,
    val frameworkName: String = "",
    val frameworkVersion: String = "",
    val frameworkVersionCode: Long = 0L,
    val properties: Long = 0L,
    val scope: List<String> = emptyList(),
    val runningTargets: Int = 0,
)

/** Which home dialog is open, if any. */
enum class HomeDialog {
    Inactive,
    RootDetail,
    DexDetail,
    FrameworkDetail,
}

@Immutable
data class HomeUiState(
    val serviceState: LspServiceState = LspServiceState.Binding,
    val systemInfo: SystemInfo = SystemInfo(),
    val rootInfo: RootInfo = RootInfo(),
    val isLoadingRoot: Boolean = false,
    val dexStatuses: List<DexStatus> = emptyList(),
    val frameworkInfo: FrameworkInfo = FrameworkInfo(),
    val dialog: HomeDialog? = null,
)
