package u9521.mioBox.ui.screen.home

import android.content.ClipData
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import u9521.mioBox.R
import u9521.mioBox.foundation.dexkit.DexKitRepository
import u9521.mioBox.foundation.system.LspServiceState
import u9521.mioBox.ui.util.UiMessage

class HomeActions(
    val onStatusCardClick: () -> Unit,
    val onOpenRootDetail: () -> Unit,
    val onDexStatusClick: () -> Unit,
    val onCopyManagerVersion: () -> Unit,
    val onCopyDexDebugInfo: () -> Unit,
    val onDismissDialog: () -> Unit,
    val onRefreshRootInfo: () -> Unit,
)

/** Connects [HomeBreeze] to [HomeViewModel]. */
@Composable
fun HomeEntry() {
    val viewModel: HomeViewModel = viewModel(factory = HomeViewModel.factory())
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<UiMessage?>(null) }
    val managerVersionLabel = stringResource(R.string.home_manager_version)
    val copiedVersionMsg = stringResource(R.string.home_copied_manager_version)
    val dexCardLabel = stringResource(R.string.home_dex_card_title)
    val copiedDexMsg = stringResource(R.string.home_copied_dex_debug_info)

    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    val actions = HomeActions(
        onStatusCardClick = {
            when (state.serviceState) {
                LspServiceState.Ready -> viewModel.openFrameworkDetail()
                LspServiceState.Disconnected -> viewModel.showDialog(HomeDialog.Inactive)
                LspServiceState.Binding -> Unit
            }
        },
        onOpenRootDetail = { viewModel.showDialog(HomeDialog.RootDetail) },
        onDexStatusClick = { viewModel.showDialog(HomeDialog.DexDetail) },
        onCopyManagerVersion = {
            val version = state.systemInfo.managerVersion
            if (version.isNotBlank()) {
                scope.launch {
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(managerVersionLabel, version)))
                    message = UiMessage(text = copiedVersionMsg)
                }
            }
        },
        onCopyDexDebugInfo = {
            val statuses = state.dexStatuses
            scope.launch {
                val debugInfo = withContext(Dispatchers.IO) {
                    buildDexDebugInfo(statuses, DexKitRepository.store)
                }
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(dexCardLabel, debugInfo)))
                message = UiMessage(text = copiedDexMsg)
            }
        },
        onDismissDialog = viewModel::dismissDialog,
        onRefreshRootInfo = viewModel::refreshRootInfo,
    )

    HomeBreeze(
        state = state,
        actions = actions,
        message = message,
        onMessageShown = { id -> if (message?.id == id) message = null },
    )
}
