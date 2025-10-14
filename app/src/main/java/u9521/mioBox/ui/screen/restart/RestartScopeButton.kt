package u9521.mioBox.ui.screen.restart

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import u9521.mioBox.R
import u9521.mioBox.foundation.system.RestartKind
import u9521.mioBox.foundation.system.RestartTarget
import u9521.mioBox.ui.icons.MaterialSymbols

/**
 * Top-bar action that asks [onClick] to restart this scope.
 *
 * Renders nothing when the scope has no target (no package, e.g. `other` / `playground`), so the
 * action slot stays empty instead of showing a dead button.
 */
@Composable
fun RestartScopeButton(target: RestartTarget?, onClick: () -> Unit) {
    if (target == null) return
    val description = when (target.kind) {
        RestartKind.Reboot -> stringResource(R.string.reboot_system)
        RestartKind.PkillSystemUi -> stringResource(R.string.restart_scope)
        RestartKind.ForceStop -> stringResource(R.string.force_stop_scope)
    }
    IconButton(onClick = onClick) {
        Icon(
            imageVector = MaterialSymbols.Filled.Rounded.RestartAlt,
            contentDescription = description,
        )
    }
}
