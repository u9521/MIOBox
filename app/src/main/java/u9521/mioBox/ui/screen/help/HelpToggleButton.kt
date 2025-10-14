package u9521.mioBox.ui.screen.help

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import u9521.mioBox.R
import u9521.mioBox.ui.icons.MaterialSymbols

/** Must match `ConfigRenderer`'s row fade, so the button and the rows settle together. */
private const val HelpToggleFadeMillis = 165

/**
 * Top-bar question mark that toggles the page's help mode.
 *
 * Filled while help mode is on, so the toggle is readable as a state and not just an action.
 */
@Composable
fun HelpToggleButton(
    helpMode: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    // Crossfade container and content colors in sync with ConfigRenderer's row transition.
    val containerColor = animateColorAsState(
        targetValue = if (helpMode) scheme.primary else Color.Transparent,
        animationSpec = tween(HelpToggleFadeMillis),
        label = "help_toggle_container",
    ).value
    val contentColor = animateColorAsState(
        targetValue = if (helpMode) scheme.onPrimary else scheme.onSurfaceVariant,
        animationSpec = tween(HelpToggleFadeMillis),
        label = "help_toggle_content",
    ).value

    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
    ) {
        Icon(
            imageVector = MaterialSymbols.Filled.Rounded.Help,
            contentDescription = stringResource(R.string.help_mode),
        )
    }
}