package u9521.mioBox.ui.screen.settings

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import u9521.mioBox.BuildConfig
import u9521.mioBox.R
import u9521.mioBox.config.store.BackupDocument
import u9521.mioBox.foundation.system.LspServiceState
import u9521.mioBox.ui.component.breeze.bar.BreezeTopAppBar
import u9521.mioBox.ui.component.breeze.dialog.ConfirmBody
import u9521.mioBox.ui.component.breeze.dialog.ConfirmDialogBreeze
import u9521.mioBox.ui.component.breeze.list.SegmentedListGroup
import u9521.mioBox.ui.component.breeze.list.SegmentedNavItem
import u9521.mioBox.ui.component.breeze.list.SegmentedSwitchItem
import u9521.mioBox.ui.component.breeze.scaffold.BreezeScaffold
import u9521.mioBox.ui.component.breeze.scaffold.BreezeScrollColumn
import u9521.mioBox.ui.icons.MaterialSymbols
import u9521.mioBox.ui.screen.common.ServiceStatusBanner
import u9521.mioBox.ui.util.UiMessage

/** Settings tab: theme and about sub screens, module backup entries, and the DSL playground. */
@Composable
fun SettingsBreeze(
    serviceState: LspServiceState,
    backup: SettingsBackupState,
    message: UiMessage? = null,
    onMessageShown: (Long) -> Unit = {},
    actions: SettingsActions,
) {
    BreezeScaffold(
        topBar = {
            BreezeTopAppBar(title = { Text(stringResource(R.string.tab_settings)) })
        },
        message = message,
        onMessageShown = onMessageShown,
    ) { innerPadding ->
        BreezeScrollColumn(innerPadding) {
            ServiceStatusBanner(serviceState = serviceState)

            SegmentedListGroup {
                item(key = "theme") {
                    SegmentedNavItem(
                        title = stringResource(R.string.settings_theme),
                        summary = stringResource(R.string.settings_theme_summary),
                        leadingIcon = MaterialSymbols.Filled.Rounded.Palette,
                        onClick = actions.onOpenTheme,
                    )
                }
                item(key = "about") {
                    SegmentedNavItem(
                        title = stringResource(R.string.settings_about),
                        leadingIcon = MaterialSymbols.Filled.Rounded.Info,
                        onClick = actions.onOpenAbout,
                    )
                }
            }

            SegmentedListGroup(title = stringResource(R.string.backup_restore)) {
                item(key = "backup") {
                    SegmentedNavItem(
                        title = stringResource(R.string.settings_backup_module),
                        summary = stringResource(R.string.settings_backup_module_summary),
                        leadingIcon = MaterialSymbols.Filled.Rounded.Save,
                        onClick = actions.onBackup,
                    )
                }
                item(key = "restore") {
                    SegmentedNavItem(
                        title = stringResource(R.string.settings_restore_module),
                        summary = stringResource(R.string.settings_restore_module_summary),
                        leadingIcon = MaterialSymbols.Filled.Rounded.History,
                        onClick = actions.onRestore,
                    )
                }
            }

            SegmentedListGroup(title = stringResource(R.string.settings_debug_group)) {
                item(key = "forceDex") {
                    SegmentedNavItem(
                        title = stringResource(R.string.settings_force_dex),
                        summary = stringResource(R.string.settings_force_dex_summary),
                        leadingIcon = MaterialSymbols.Filled.Rounded.CallSplit,
                        enabled = serviceState == LspServiceState.Ready,
                        onClick = actions.onForceDex,
                    )
                }
                item(key = "debugLog") {
                    SegmentedSwitchItem(
                        title = stringResource(R.string.debug_log),
                        summary = stringResource(R.string.debug_log_tips),
                        leadingIcon = MaterialSymbols.Filled.Rounded.BugReport,
                        checked = actions.debugLogEnabled,
                        onCheckedChange = actions.onToggleDebugLog,
                    )
                }
                if (BuildConfig.DEBUG) {
                    item(key = "debug") {
                        SegmentedNavItem(
                            title = stringResource(R.string.debug_entry),
                            leadingIcon = MaterialSymbols.Filled.Rounded.DeveloperMode,
                            onClick = actions.onOpenDebugTools,
                        )
                    }
                }
            }
        }
    }

    SettingsBackupDialogs(
        serviceState = serviceState,
        backup = backup,
        actions = actions,
    )
}

@Composable
private fun SettingsBackupDialogs(
    serviceState: LspServiceState,
    backup: SettingsBackupState,
    actions: SettingsActions,
) {
    val memoryBackupBody = backup.memoryBackupConfirmCount?.let { count ->
        ConfirmBody(
            title = stringResource(R.string.backup_memory_title),
            body = ConfirmBody.Body.Text(stringResource(R.string.backup_memory_body, count)),
            confirm = stringResource(R.string.backup_memory_confirm),
            onDismiss = actions.onDismissMemoryBackup,
        )
    }
    ConfirmDialogBreeze(
        body = memoryBackupBody,
        onConfirm = actions.onConfirmMemoryBackup,
        onDismiss = actions.onDismissMemoryBackup,
    )

    val restoreBody = backup.pendingRestore?.let { doc ->
        ConfirmBody(
            title = stringResource(R.string.restore_confirm_title),
            body = ConfirmBody.Body.Text(restoreConfirmBodyText(doc, serviceState)),
            confirm = stringResource(R.string.restore_confirm_action),
            onDismiss = actions.onDismissRestore,
        )
    }
    ConfirmDialogBreeze(
        body = restoreBody,
        onConfirm = actions.onConfirmRestore,
        onDismiss = actions.onDismissRestore,
    )

    val errorBody = backup.errorDialog?.let { error ->
        ConfirmBody(
            title = error.title,
            body = ConfirmBody.Body.Text(error.message),
            confirm = stringResource(android.R.string.ok),
            onDismiss = null,
        )
    }
    ConfirmDialogBreeze(
        body = errorBody,
        onConfirm = actions.onDismissBackupError,
        onDismiss = actions.onDismissBackupError,
    )
}

@Composable
private fun restoreConfirmBodyText(
    doc: BackupDocument,
    serviceState: LspServiceState,
): String = buildString {
    if (doc.appVersion.isNotBlank()) {
        append(stringResource(R.string.restore_confirm_app_version, doc.appVersion))
        append('\n')
    }
    if (doc.exportedAt.isNotBlank()) {
        append(stringResource(R.string.restore_confirm_exported_at, formatBackupTimestamp(doc.exportedAt)))
        append('\n')
    }
    append(stringResource(R.string.restore_confirm_entries, doc.entries.size))
    append("\n\n")
    append(
        if (doc.entries.isEmpty()) {
            stringResource(R.string.restore_confirm_clear_all)
        } else {
            stringResource(R.string.restore_confirm_overwrite)
        },
    )
    if (serviceState != LspServiceState.Ready) {
        append("\n\n")
        append(stringResource(R.string.restore_confirm_memory_warning))
    }
}
