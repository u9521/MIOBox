package u9521.mioBox.ui.screen.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.libxposed.service.XposedService
import u9521.mioBox.R
import u9521.mioBox.foundation.dexkit.DexKitRepository
import u9521.mioBox.foundation.dexkit.DexState
import u9521.mioBox.foundation.dexkit.DexStatus
import u9521.mioBox.foundation.system.LspServiceState
import u9521.mioBox.foundation.system.RootInfo
import u9521.mioBox.ui.component.breeze.bar.BreezeTopAppBar
import u9521.mioBox.ui.component.breeze.list.LocalSegmentedItemShapes
import u9521.mioBox.ui.component.breeze.list.SegmentedListGroup
import u9521.mioBox.ui.component.breeze.markdown.LazyMarkdownContent
import u9521.mioBox.ui.component.breeze.markdown.rememberLazyMarkdownState
import u9521.mioBox.ui.component.breeze.markdown.style.BreezeMarkdownStyle
import u9521.mioBox.ui.component.breeze.markdown.style.Default
import u9521.mioBox.ui.component.breeze.overlay.BreezeAlertDialog
import u9521.mioBox.ui.component.breeze.overlay.BreezeOverlaySheet
import u9521.mioBox.ui.component.breeze.overlay.rememberBreezeDialogState
import u9521.mioBox.ui.component.breeze.scaffold.BreezeScaffold
import u9521.mioBox.ui.component.breeze.scaffold.BreezeScrollColumn
import u9521.mioBox.ui.icons.MaterialSymbols
import u9521.mioBox.ui.util.UiMessage

/**
 * Home tab: the LSPosed status card, device facts and root diagnostics.
 *
 * Shows a full-width module status card, device/deobfuscation info rows (tapping deobfuscation
 * opens its Markdown detail sheet), and the SU capability card. Overlays are driven by [HomeUiState.dialog].
 */
@Composable
fun HomeBreeze(
    state: HomeUiState,
    actions: HomeActions,
    message: UiMessage? = null,
    onMessageShown: (Long) -> Unit = {},
) {
    BreezeScaffold(
        topBar = { BreezeTopAppBar(title = { Text(stringResource(R.string.app_name)) }) },
        message = message,
        onMessageShown = onMessageShown,
    ) { innerPadding ->
        BreezeScrollColumn(innerPadding) {
            StatusCard(state = state, onClick = actions.onStatusCardClick)

            InfoCard(
                systemInfo = state.systemInfo,
                dexStatuses = state.dexStatuses,
                onCopyManagerVersion = actions.onCopyManagerVersion,
                onDexStatusClick = actions.onDexStatusClick,
                onDexStatusLongClick = actions.onCopyDexDebugInfo,
            )

            RootInfoCard(
                rootInfo = state.rootInfo,
                onOpenDetails = actions.onOpenRootDetail,
            )
        }
    }

    InactiveDialog(
        visible = state.dialog == HomeDialog.Inactive,
        onDismiss = actions.onDismissDialog,
    )

    RootDetailDialog(
        visible = state.dialog == HomeDialog.RootDetail,
        rootInfo = state.rootInfo,
        isLoadingRoot = state.isLoadingRoot,
        onRefreshRoot = actions.onRefreshRootInfo,
        onDismiss = actions.onDismissDialog,
    )

    DexStatusSheet(
        visible = state.dialog == HomeDialog.DexDetail,
        statuses = state.dexStatuses,
        onDismiss = actions.onDismissDialog,
    )

    FrameworkDetailSheet(
        visible = state.dialog == HomeDialog.FrameworkDetail,
        info = state.frameworkInfo,
        onDismiss = actions.onDismissDialog,
    )
}

@Composable
private fun StatusCard(
    state: HomeUiState,
    onClick: () -> Unit,
) {
    val targetContainerColor = when (state.serviceState) {
        LspServiceState.Binding -> MaterialTheme.colorScheme.surfaceContainerHigh
        LspServiceState.Ready -> MaterialTheme.colorScheme.secondaryContainer
        LspServiceState.Disconnected -> MaterialTheme.colorScheme.errorContainer
    }
    val targetContentColor = MaterialTheme.colorScheme.contentColorFor(targetContainerColor)
    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = tween(durationMillis = 350),
        label = "statusCardContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = targetContentColor,
        animationSpec = tween(durationMillis = 350),
        label = "statusCardContent",
    )

    val frameworkInfo = state.frameworkInfo
    val statusTitle = when (state.serviceState) {
        LspServiceState.Binding -> stringResource(R.string.home_binding)
        LspServiceState.Ready -> stringResource(R.string.home_working)
        LspServiceState.Disconnected -> stringResource(R.string.home_not_installed)
    }
    val statusSummary = when (state.serviceState) {
        LspServiceState.Binding -> stringResource(R.string.home_binding_summary)
        LspServiceState.Ready -> if (frameworkInfo.apiVersion >= 0) {
            stringResource(
                R.string.home_framework_line,
                frameworkInfo.apiVersion,
                frameworkInfo.frameworkName,
                frameworkInfo.frameworkVersion,
            )
        } else {
            frameworkInfo.frameworkName
        }

        LspServiceState.Disconnected -> stringResource(R.string.home_not_installed_summary)
    }
    val cardColors = ListItemDefaults.segmentedColors(
        containerColor = containerColor,
        contentColor = contentColor,
        leadingContentColor = contentColor,
        trailingContentColor = contentColor,
        supportingContentColor = contentColor.copy(alpha = 0.7f),
    )

    SegmentedListGroup {
        item(key = "status") {
            SegmentedListItem(
                onClick = onClick,
                shapes = LocalSegmentedItemShapes.current ?: ListItemDefaults.segmentedShapes(0, 1),
                colors = cardColors,
                modifier = Modifier.heightIn(min = 88.dp),
                verticalAlignment = Alignment.CenterVertically,
                leadingContent = {
                    AnimatedContent(
                        targetState = state.serviceState,
                        transitionSpec = {
                            fadeIn(tween(220)) togetherWith fadeOut(tween(150))
                        },
                        label = "statusLeading",
                    ) { serviceState ->
                        when (serviceState) {
                            LspServiceState.Binding -> LoadingIndicator(
                                modifier = Modifier.size(24.dp),
                                color = contentColor,
                            )

                            LspServiceState.Ready -> Icon(
                                MaterialSymbols.Rounded.CheckCircle,
                                contentDescription = statusTitle,
                            )

                            LspServiceState.Disconnected -> Icon(
                                MaterialSymbols.Rounded.Block,
                                contentDescription = statusTitle,
                            )
                        }
                    }
                },
                supportingContent = {
                    if (statusSummary.isNotEmpty()) {
                        Text(
                            text = statusSummary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                },
            ) {
                Text(text = statusTitle, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun InfoCard(
    systemInfo: SystemInfo,
    dexStatuses: List<DexStatus>,
    onCopyManagerVersion: () -> Unit,
    onDexStatusClick: () -> Unit,
    onDexStatusLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SegmentedListGroup(modifier = Modifier.fillMaxWidth()) {
            item(key = "managerVersion") {
                SegmentedInfoRow(
                    icon = MaterialSymbols.Filled.Rounded.Tag,
                    label = stringResource(R.string.home_manager_version),
                    value = systemInfo.managerVersion,
                    onLongClick = onCopyManagerVersion,
                    onLongClickLabel = stringResource(R.string.home_copy_manager_version_action),
                )
            }
            item(key = "dexStatus") {
                DexInfoRow(
                    statuses = dexStatuses,
                    onClick = onDexStatusClick,
                    onLongClick = onDexStatusLongClick,
                    onLongClickLabel = stringResource(R.string.home_copy_dex_debug_info_action),
                )
            }
            item(key = "kernel") {
                SegmentedInfoRow(
                    icon = MaterialSymbols.Rounded.DeveloperBoard,
                    label = stringResource(R.string.home_kernel),
                    value = systemInfo.kernelVersion,
                )
            }
            item(key = "deviceModel") {
                SegmentedInfoRow(
                    icon = MaterialSymbols.Rounded.Smartphone,
                    label = stringResource(R.string.home_device_model),
                    value = systemInfo.deviceModel,
                )
            }
            item(key = "fingerprint") {
                SegmentedInfoRow(
                    icon = MaterialSymbols.Filled.Rounded.Fingerprint,
                    label = stringResource(R.string.home_fingerprint),
                    value = systemInfo.fingerprint,
                )
            }
        }
        SegmentedListGroup(modifier = Modifier.fillMaxWidth()) {
            item(key = "selinux") {
                SegmentedInfoRow(
                    icon = MaterialSymbols.Rounded.Security,
                    label = stringResource(R.string.home_selinux_status),
                    value = when (systemInfo.selinuxStatus) {
                        "Enforcing" -> stringResource(R.string.selinux_status_enforcing)
                        "Permissive" -> stringResource(R.string.selinux_status_permissive)
                        "Disabled" -> stringResource(R.string.selinux_status_disabled)
                        else -> stringResource(R.string.selinux_status_unknown)
                    },
                )
            }
            item(key = "seccomp") {
                SegmentedInfoRow(
                    icon = MaterialSymbols.Rounded.FilterList,
                    label = stringResource(R.string.home_seccomp_status),
                    value = when (systemInfo.seccompStatus) {
                        -1 -> stringResource(R.string.seccomp_status_not_supported)
                        0 -> stringResource(R.string.seccomp_status_disabled)
                        1 -> stringResource(R.string.seccomp_status_strict)
                        2 -> stringResource(R.string.seccomp_status_filter)
                        else -> stringResource(R.string.seccomp_status_unknown)
                    },
                )
            }
        }
    }
}

@Composable
private fun RootInfoCard(
    rootInfo: RootInfo,
    onOpenDetails: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val unknownText = stringResource(R.string.selinux_status_unknown)
    val nonePermissionText = stringResource(R.string.root_permission_none)
    val completeStatusText = stringResource(R.string.home_root_status_complete)
    val incompleteStatusText = stringResource(R.string.home_root_status_incomplete)
    val fullCapsText = stringResource(R.string.home_root_caps_full)
    val noneCapsText = stringResource(R.string.home_root_caps_none)

    val suPermissionDisplay = if (rootInfo.hasSu) {
        when {
            rootInfo.suUser.isNotEmpty() && rootInfo.suUid >= 0 -> "${rootInfo.suUser} (${rootInfo.suUid})"
            rootInfo.suUid >= 0 -> "UID ${rootInfo.suUid}"
            else -> unknownText
        }
    } else {
        nonePermissionText
    }

    val suSimpleStatusText = when {
        !rootInfo.hasSu -> null
        rootInfo.isComplete -> completeStatusText
        else -> incompleteStatusText
    }
    val suStatusColor = if (!rootInfo.isComplete) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }

    val groupDisplay = if (rootInfo.hasSu) {
        when {
            rootInfo.suGroup.isNotEmpty() && rootInfo.suGid >= 0 -> "${rootInfo.suGroup} (${rootInfo.suGid})"
            rootInfo.suGid >= 0 -> "GID ${rootInfo.suGid}"
            else -> unknownText
        }
    } else {
        nonePermissionText
    }

    val supplementaryGroups = rootInfo.formatSupplementaryGroups()
    val groupSupportingText = if (rootInfo.hasSu && supplementaryGroups.isNotEmpty()) {
        stringResource(R.string.home_root_subgroup_prefix, supplementaryGroups)
    } else {
        null
    }

    val selinuxDisplay = if (rootInfo.hasSu) {
        rootInfo.selinuxContext.ifEmpty { unknownText }
    } else {
        nonePermissionText
    }

    val capabilitiesDisplay = if (rootInfo.hasSu) {
        rootInfo.capabilities.formatDisplay(fullText = fullCapsText, noneText = noneCapsText)
    } else {
        nonePermissionText
    }

    val seccompDisplay = if (rootInfo.hasSu) {
        when (rootInfo.seccompStatus) {
            -1 -> stringResource(R.string.seccomp_status_not_supported)
            0 -> stringResource(R.string.seccomp_status_disabled)
            1 -> stringResource(R.string.seccomp_status_strict)
            2 -> stringResource(R.string.seccomp_status_filter)
            else -> unknownText
        }
    } else {
        nonePermissionText
    }

    SegmentedListGroup(
        modifier = modifier.fillMaxWidth(),
    ) {
        item(key = "suPermission") {
            SegmentedListItem(
                onClick = onOpenDetails,
                shapes = LocalSegmentedItemShapes.current ?: ListItemDefaults.segmentedShapes(0, 1),
                colors = ListItemDefaults.segmentedColors(
                    containerColor = MaterialTheme.colorScheme.surfaceBright,
                ),
                verticalAlignment = Alignment.CenterVertically,
                leadingContent = {
                    Icon(
                        MaterialSymbols.Filled.Rounded.Person,
                        contentDescription = stringResource(R.string.home_root_su_permission),
                    )
                },
                trailingContent = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        suSimpleStatusText?.let { statusText ->
                            Text(
                                text = statusText,
                                color = suStatusColor,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                        Icon(
                            imageVector = MaterialSymbols.Filled.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                        )
                    }
                },
                supportingContent = {
                    Text(
                        text = suPermissionDisplay,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            ) {
                Text(
                    text = stringResource(R.string.home_root_su_permission),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }

        item(key = "group", visible = rootInfo.hasSu) {
            RootInfoRow(
                icon = MaterialSymbols.Filled.Rounded.Group,
                label = stringResource(R.string.home_root_group),
                value = groupDisplay,
                supportingText = groupSupportingText,
            )
        }
        item(key = "selinuxContext", visible = rootInfo.hasSu) {
            RootInfoRow(
                icon = MaterialSymbols.Filled.Rounded.Security,
                label = stringResource(R.string.home_root_selinux_context),
                value = selinuxDisplay,
            )
        }
        item(key = "capabilities", visible = rootInfo.hasSu) {
            RootInfoRow(
                icon = MaterialSymbols.Rounded.Shield,
                label = stringResource(R.string.home_root_capabilities),
                value = capabilitiesDisplay,
            )
        }
        item(key = "rootSeccomp", visible = rootInfo.hasSu) {
            RootInfoRow(
                icon = MaterialSymbols.Rounded.FilterList,
                label = stringResource(R.string.home_root_seccomp_status),
                value = seccompDisplay,
            )
        }
    }
}

/** A read-only root fact row: [label] as the title, [value] underneath and [icon] at the leading edge. */
@Composable
private fun RootInfoRow(
    icon: ImageVector,
    label: String,
    value: String,
    supportingText: String? = null,
) {
    SegmentedListItem(
        onClick = {},
        shapes = LocalSegmentedItemShapes.current ?: ListItemDefaults.segmentedShapes(0, 1),
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceBright,
        ),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = {
            Icon(imageVector = icon, contentDescription = label)
        },
        supportingContent = {
            Column {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (supportingText != null) {
                    Text(
                        text = supportingText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            }
        },
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** A read-only row: [label] as the title, [value] underneath and [icon] at the leading edge. */
@Composable
private fun SegmentedInfoRow(
    icon: ImageVector,
    label: String,
    value: String,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
) {
    SegmentedListItem(
        onClick = {},
        onLongClick = onLongClick,
        onLongClickLabel = onLongClickLabel,
        shapes = LocalSegmentedItemShapes.current ?: ListItemDefaults.segmentedShapes(0, 1),
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceBright,
        ),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = {
            Icon(imageVector = icon, contentDescription = label)
        },
        supportingContent = {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Shown when the LSPosed service is disconnected and edits remain preview-only. */
@Composable
private fun InactiveDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
) {
    BreezeAlertDialog(
        onDismissRequest = onDismiss,
        state = rememberBreezeDialogState(visible),
        title = { Text(stringResource(R.string.home_not_installed)) },
        text = { Text(stringResource(R.string.not_support)) },
        confirmButton = {
            Button(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.got_it))
            }
        },
    )
}

/** Root capability detail: three diagnostics with pass/fail and a refresh action. */
@Composable
private fun RootDetailDialog(
    visible: Boolean,
    rootInfo: RootInfo,
    isLoadingRoot: Boolean,
    onRefreshRoot: () -> Unit,
    onDismiss: () -> Unit,
) {
    val passedText = stringResource(R.string.home_root_status_passed)
    val failedText = stringResource(R.string.home_root_status_failed)

    val summaryText = when {
        !rootInfo.hasSu -> stringResource(R.string.home_root_dialog_summary_no_root)
        rootInfo.isComplete -> stringResource(R.string.home_root_dialog_summary_complete)
        else -> stringResource(R.string.home_root_dialog_summary_incomplete)
    }
    val summaryColor = if (!rootInfo.hasSu || !rootInfo.isComplete) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }

    val isUidValid = rootInfo.hasSu && rootInfo.isUidValidForForceStop
    val hasKill = rootInfo.hasSu && rootInfo.hasKillCapability
    val hasProcRead = rootInfo.hasSu && rootInfo.hasProcReadPermission
    val ptraceNote = if (rootInfo.hasPtraceCapability) "PTRACE: ✓" else "PTRACE: ×"
    val readprocNote = if (rootInfo.inReadprocGroup) "readproc: ✓" else "readproc: ×"

    BreezeAlertDialog(
        onDismissRequest = onDismiss,
        state = rememberBreezeDialogState(visible),
        title = { Text(stringResource(R.string.home_root_su_permission)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = summaryColor,
                )

                SegmentedListGroup(modifier = Modifier.fillMaxWidth()) {
                    item(key = "forceStop") {
                        DiagnosticRow(
                            label = stringResource(R.string.home_root_diag_force_stop),
                            requirement = stringResource(
                                R.string.home_root_diag_force_stop_req,
                                rootInfo.suUid,
                            ),
                            passed = isUidValid,
                            passedText = passedText,
                            failedText = failedText,
                        )
                    }
                    item(key = "capKill") {
                        DiagnosticRow(
                            label = stringResource(R.string.home_root_diag_cap_kill),
                            requirement = stringResource(R.string.home_root_diag_cap_kill_req),
                            passed = hasKill,
                            passedText = passedText,
                            failedText = failedText,
                        )
                    }
                    item(key = "procRead") {
                        DiagnosticRow(
                            label = stringResource(R.string.home_root_diag_proc_read),
                            requirement = stringResource(R.string.home_root_diag_proc_read_req) +
                                "\n($ptraceNote, $readprocNote)",
                            passed = hasProcRead,
                            passedText = passedText,
                            failedText = failedText,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onRefreshRoot,
                enabled = !isLoadingRoot,
                shapes = ButtonDefaults.shapes(),
            ) {
                if (isLoadingRoot) {
                    LoadingIndicator(
                        modifier = Modifier.size(16.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(stringResource(R.string.home_root_refresh))
                }
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.close))
            }
        },
    )
}

@Composable
private fun DiagnosticRow(
    label: String,
    requirement: String,
    passed: Boolean,
    passedText: String,
    failedText: String,
) {
    SegmentedListItem(
        onClick = {},
        shapes = LocalSegmentedItemShapes.current ?: ListItemDefaults.segmentedShapes(0, 1),
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceBright,
        ),
        verticalAlignment = Alignment.CenterVertically,
        trailingContent = {
            Text(
                text = if (passed) passedText else failedText,
                style = MaterialTheme.typography.labelLarge,
                color = if (passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        },
        supportingContent = requirement.takeIf { it.isNotBlank() }?.let { text ->
            {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    ) {
        Text(label)
    }
}

@Composable
private fun DexInfoRow(
    statuses: List<DexStatus>,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
) {
    val installed = statuses.filter { it.state != DexState.NotInstalled }
    val worst = worstDexState(installed)
    val readyCount = installed.count { it.state == DexState.Ready }
    val stateText = stringResource(dexStateRes(worst))
    val value = if (installed.isEmpty()) stateText else stateText + "  (" + readyCount + "/" + installed.size + ")"
    val valueColor = when (worst) {
        DexState.Failed -> MaterialTheme.colorScheme.error
        DexState.Generating, DexState.Stale, DexState.NotGenerated -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    val icon = when (worst) {
        DexState.Failed -> MaterialSymbols.Rounded.Block
        DexState.Generating -> MaterialSymbols.Filled.Rounded.RestartAlt
        DexState.Stale, DexState.NotGenerated -> MaterialSymbols.Rounded.Warning
        else -> MaterialSymbols.Filled.Rounded.CallSplit
    }
    val label = stringResource(R.string.home_dex_card_title)
    SegmentedListItem(
        onClick = onClick,
        onLongClick = onLongClick,
        onLongClickLabel = onLongClickLabel,
        shapes = LocalSegmentedItemShapes.current ?: ListItemDefaults.segmentedShapes(0, 1),
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceBright,
        ),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = {
            Icon(imageVector = icon, contentDescription = label)
        },
        supportingContent = {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = valueColor,
            )
        },
        trailingContent = {
            Icon(
                imageVector = MaterialSymbols.Filled.Rounded.KeyboardArrowRight,
                contentDescription = null,
            )
        },
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Worst state among [list]; an empty list maps to [DexState.NotInstalled]. */
private fun worstDexState(list: List<DexStatus>): DexState {
    val order = listOf(
        DexState.Failed,
        DexState.Generating,
        DexState.NotGenerated,
        DexState.Stale,
        DexState.Ready,
    )
    return order.firstOrNull { state -> list.any { it.state == state } } ?: DexState.NotInstalled
}

/** Detail sheet: a Markdown body listing every installed scope, scrollable on its own. */
@Composable
private fun DexStatusSheet(visible: Boolean, statuses: List<DexStatus>, onDismiss: () -> Unit) {
    if (!visible) return
    val context = LocalContext.current
    val store = DexKitRepository.store
    val markdown = remember(statuses, store) { buildDexStatusMarkdown(context, statuses, store) }
    val markdownState = rememberLazyMarkdownState(markdown)
    BreezeOverlaySheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.statusBarsPadding(),
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        LazyMarkdownContent(
            content = markdown,
            style = BreezeMarkdownStyle.Default,
            state = markdownState,
            modifier = Modifier.fillMaxHeight(),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun FrameworkDetailSheet(
    visible: Boolean,
    info: FrameworkInfo,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    val passedText = stringResource(R.string.home_root_status_passed)
    val failedText = stringResource(R.string.home_root_status_failed)
    val unknownText = stringResource(R.string.selinux_status_unknown)
    val props = info.properties

    BreezeOverlaySheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.statusBarsPadding(),
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = stringResource(R.string.home_framework_detail_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            SegmentedListGroup(modifier = Modifier.fillMaxWidth()) {
                item(key = "fwName") {
                    SegmentedInfoRow(
                        icon = MaterialSymbols.Filled.Rounded.Info,
                        label = stringResource(R.string.home_framework_name),
                        value = info.frameworkName.ifBlank { unknownText },
                    )
                }
                item(key = "fwVersion") {
                    SegmentedInfoRow(
                        icon = MaterialSymbols.Filled.Rounded.Tag,
                        label = stringResource(R.string.home_framework_version),
                        value = if (info.frameworkVersion.isBlank()) {
                            unknownText
                        } else {
                            info.frameworkVersion + " (" + info.frameworkVersionCode + ")"
                        },
                    )
                }
                item(key = "fwApi") {
                    SegmentedInfoRow(
                        icon = MaterialSymbols.Rounded.DeveloperBoard,
                        label = stringResource(R.string.home_framework_api_version),
                        value = if (info.apiVersion >= 0) info.apiVersion.toString() else unknownText,
                    )
                }
                item(key = "fwTargets") {
                    SegmentedInfoRow(
                        icon = MaterialSymbols.Filled.Rounded.Group,
                        label = stringResource(R.string.home_framework_targets),
                        value = info.runningTargets.toString(),
                    )
                }
            }

            Text(
                text = stringResource(R.string.home_framework_caps),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            SegmentedListGroup(modifier = Modifier.fillMaxWidth()) {
                item(key = "capSystem") {
                    DiagnosticRow(
                        label = stringResource(R.string.home_cap_system),
                        requirement = "",
                        passed = props and XposedService.PROP_CAP_SYSTEM != 0L,
                        passedText = passedText,
                        failedText = failedText,
                    )
                }
                item(key = "capRemote") {
                    DiagnosticRow(
                        label = stringResource(R.string.home_cap_remote),
                        requirement = "",
                        passed = props and XposedService.PROP_CAP_REMOTE != 0L,
                        passedText = passedText,
                        failedText = failedText,
                    )
                }
                item(key = "capRt") {
                    DiagnosticRow(
                        label = stringResource(R.string.home_cap_rt_protection),
                        requirement = "",
                        passed = props and XposedService.PROP_RT_API_PROTECTION != 0L,
                        passedText = passedText,
                        failedText = failedText,
                    )
                }
            }

            Text(
                text = stringResource(R.string.home_framework_scope, info.scope.size),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            if (info.scope.isEmpty()) {
                Text(
                    text = unknownText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                SegmentedListGroup(modifier = Modifier.fillMaxWidth()) {
                    info.scope.forEachIndexed { index, pkg ->
                        item(key = "scope_$index") {
                            SegmentedListItem(
                                onClick = {},
                                shapes = LocalSegmentedItemShapes.current
                                    ?: ListItemDefaults.segmentedShapes(index, info.scope.size),
                                colors = ListItemDefaults.segmentedColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceBright,
                                ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(text = pkg)
                            }
                        }
                    }
                }
            }
        }
    }
}

