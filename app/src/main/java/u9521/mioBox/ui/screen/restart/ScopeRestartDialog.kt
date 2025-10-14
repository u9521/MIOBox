package u9521.mioBox.ui.screen.restart

import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import u9521.mioBox.R
import u9521.mioBox.foundation.system.RestartKind
import u9521.mioBox.foundation.system.RestartTarget
import u9521.mioBox.ui.component.breeze.overlay.BreezeAlertDialog
import u9521.mioBox.ui.component.breeze.overlay.rememberBreezeDialogState

/**
 * Confirm dialog for stopping/restarting a scope. The page declares it from [pending]; [onConfirm]
 * runs the command.
 *
 * For a multi-app scope the body lists every app that will be force-stopped. The last non-null target
 * is retained so the card's exit animation does not blank out its title and body when [pending] flips
 * back to `null` on confirm.
 */
@Composable
fun ScopeRestartDialog(
    pending: RestartTarget?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    var lastTarget by remember { mutableStateOf<RestartTarget?>(null) }
    if (pending != null && pending !== lastTarget) lastTarget = pending
    val shown = pending ?: lastTarget

    val context = LocalContext.current
    val appLabels = remember(shown, context) {
        shown?.packageNames.orEmpty().map { pkg ->
            runCatching {
                val info = context.packageManager.getApplicationInfo(pkg, 0)
                context.packageManager.getApplicationLabel(info).toString()
            }.getOrDefault(pkg)
        }
    }

    BreezeAlertDialog(
        onDismissRequest = onDismiss,
        state = rememberBreezeDialogState(pending != null),
        title = {
            Text(
                when (shown?.kind) {
                    RestartKind.Reboot -> stringResource(R.string.reboot_system)
                    RestartKind.PkillSystemUi ->
                        stringResource(R.string.reboot_current_scope, shown.title)

                    else -> stringResource(R.string.force_stop_current_scope, shown?.title.orEmpty())
                },
            )
        },
        text = {
            when {
                shown == null -> Text("")
                shown.kind == RestartKind.Reboot -> Text(stringResource(R.string.restart_scope_body_system))
                shown.kind == RestartKind.PkillSystemUi ->
                    Text(stringResource(R.string.restart_scope_body_systemui))

                appLabels.size > 1 ->
                    Text(stringResource(R.string.force_stop_body, appLabels.joinToString("\n") { "• $it" }))

                else -> Text(stringResource(R.string.restart_scope_body))
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.done))
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}
