package u9521.mioBox.ui.screen.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import u9521.mioBox.MIOBoxApp
import u9521.mioBox.config.model.Keys
import u9521.mioBox.foundation.dexkit.DexKitRepository
import u9521.mioBox.ui.nav.BreezeRoute
import u9521.mioBox.ui.nav.LocalBreezeNavigator

class SettingsActions(
    val onOpenTheme: () -> Unit,
    val onOpenAbout: () -> Unit,
    val onBackup: () -> Unit,
    val onConfirmMemoryBackup: () -> Unit,
    val onDismissMemoryBackup: () -> Unit,
    val onRestore: () -> Unit,
    val onConfirmRestore: () -> Unit,
    val onDismissRestore: () -> Unit,
    val onDismissBackupError: () -> Unit,
    val onForceDex: () -> Unit,
    val debugLogEnabled: Boolean,
    val onToggleDebugLog: (Boolean) -> Unit,
    val onOpenDebugTools: () -> Unit,
)

/** Connects [SettingsBreeze] to [LocalBreezeNavigator] and the config backup controller. */
@Composable
fun SettingsEntry() {
    val navigator = LocalBreezeNavigator.current
    val scope = rememberCoroutineScope()
    val app = MIOBoxApp.instance
    val serviceState by app.lspService.state.collectAsStateWithLifecycle()
    val store = app.configStore
    val debugLogEnabled by store.state(Keys.Android.debugLog)

    val backup = rememberSettingsBackupState()
    val backupController = rememberSettingsBackupController(
        state = backup,
        store = store,
        serviceState = serviceState,
    )

    val actions = SettingsActions(
        onOpenTheme = { navigator.push(BreezeRoute.ColorPalette) },
        onOpenAbout = { navigator.push(BreezeRoute.About) },
        onBackup = backupController.requestBackup,
        onConfirmMemoryBackup = backupController.confirmMemoryBackup,
        onDismissMemoryBackup = backupController.dismissMemoryBackup,
        onRestore = backupController.requestRestore,
        onConfirmRestore = backupController.confirmRestore,
        onDismissRestore = backupController.dismissRestore,
        onDismissBackupError = backupController.dismissError,
        onForceDex = {
            scope.launch(Dispatchers.IO) { DexKitRepository.regenerateAll(app, DexKitRepository.store) }
        },
        debugLogEnabled = debugLogEnabled,
        onToggleDebugLog = { store.put(Keys.Android.debugLog, it) },
        onOpenDebugTools = { navigator.push(BreezeRoute.Playground()) },
    )

    SettingsBreeze(
        serviceState = serviceState,
        backup = backup,
        message = backup.message,
        onMessageShown = backup::consumeMessage,
        actions = actions,
    )
}
