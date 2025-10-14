package u9521.mioBox.ui.screen.common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import u9521.mioBox.R
import u9521.mioBox.foundation.system.LspServiceState
import u9521.mioBox.ui.icons.MaterialSymbols

/** Non-interactive status banner shown on config and settings screens while not Ready. */
@Composable
fun ServiceStatusBanner(
    serviceState: LspServiceState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    // Retain the last non-ready state so the exit animation does not flash Ready styling.
    var lastNonReady by remember {
        mutableStateOf(
            if (serviceState != LspServiceState.Ready) serviceState else LspServiceState.Binding,
        )
    }
    if (serviceState != LspServiceState.Ready) {
        lastNonReady = serviceState
    }

    val targetContainerColor = if (lastNonReady == LspServiceState.Binding) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val targetContentColor = MaterialTheme.colorScheme.contentColorFor(targetContainerColor)
    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = tween(durationMillis = 350),
        label = "serviceBannerContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = targetContentColor,
        animationSpec = tween(durationMillis = 350),
        label = "serviceBannerContent",
    )

    AnimatedVisibility(
        visible = serviceState != LspServiceState.Ready,
        modifier = modifier,
        enter = fadeIn(tween(220)) + expandVertically(expandFrom = Alignment.Top),
        exit = fadeOut(tween(180)) + shrinkVertically(shrinkTowards = Alignment.Top),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            shape = RoundedCornerShape(16.dp),
            color = containerColor,
            contentColor = contentColor,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                AnimatedContent(
                    targetState = lastNonReady,
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                    label = "serviceBannerIcon",
                ) { displayState ->
                    if (displayState == LspServiceState.Binding) {
                        LoadingIndicator(
                            modifier = Modifier.size(20.dp),
                            color = contentColor,
                        )
                    } else {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Warning,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Text(
                    text = if (lastNonReady == LspServiceState.Binding) {
                        stringResource(R.string.service_banner_binding)
                    } else {
                        stringResource(R.string.service_banner_disconnected)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}
