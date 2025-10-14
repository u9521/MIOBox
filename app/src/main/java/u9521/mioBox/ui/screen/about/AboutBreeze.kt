package u9521.mioBox.ui.screen.about

import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import u9521.mioBox.BuildConfig
import u9521.mioBox.R
import u9521.mioBox.ui.component.breeze.bar.BreezeTopAppBar
import u9521.mioBox.ui.component.breeze.button.BreezeBackButton
import u9521.mioBox.ui.component.breeze.list.SegmentedListGroup
import u9521.mioBox.ui.component.breeze.list.SegmentedNavItem
import u9521.mioBox.ui.component.breeze.scaffold.BreezeScaffold
import u9521.mioBox.ui.component.breeze.scaffold.BreezeScrollColumn
import kotlin.time.Duration.Companion.milliseconds

/** About screen: app icon, version info, and repository link. */
@Composable
fun AboutBreeze(
    onBack: () -> Unit,
    onOpenGithub: () -> Unit,
) {
    BreezeScaffold(
        topBar = {
            BreezeTopAppBar(
                title = { Text(stringResource(R.string.settings_about)) },
                navigationIcon = {
                    BreezeBackButton(
                        onClick = onBack,
                        collapseFraction = scrollBehavior.state.collapsedFraction,
                    )
                },
            )
        },
    ) { innerPadding ->
        BreezeScrollColumn(innerPadding, horizontalPadding = 0.dp) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(vertical = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AppIcon()
                Text(
                    modifier = Modifier.padding(top = 12.dp),
                    text = stringResource(R.string.app_name),
                    fontWeight = FontWeight.Medium,
                    fontSize = MaterialTheme.typography.headlineMedium.fontSize,
                )
                Text(
                    text = "${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE})",
                    fontSize = MaterialTheme.typography.bodyMedium.fontSize,
                )
            }
            Spacer(Modifier.height(8.dp))
            SegmentedListGroup(Modifier.padding(horizontal = 16.dp)) {
                item(key = "github") {
                    SegmentedNavItem(
                        title = "GitHub",
                        summary = "https://github.com/u9521/MIOBox",
                        onClick = onOpenGithub,
                    )
                }
            }
        }
    }
}

/**
 * The splash artwork, replayable on tap. It reuses [R.drawable.ic_launcher_splash] rather than a
 * second copy of the logo, so the launcher icon, the startup window and this box can never drift.
 */
@Composable
private fun AppIcon() {
    /** Layout size of the logo. The disc fills it exactly; there is no padding to compensate for. */
    val aboutLogoSize = 80.dp

    /**
     * Matches the animator duration in res/animator/anim_about_*.xml.
     *
     * Those are the splash animators with the front wait cut from 500ms to 100ms. Playing this both
     * ways is the whole effect: forwards the dots appear and spin out into the mark, and the reverse
     * pass collapses it back into the dots, which are then cut off on the frame they form.
     */
    val animDuration = 1100L.milliseconds
    val image = AnimatedImageVector.animatedVectorResource(id = R.drawable.ic_about_logo_replay)

    val coroutineScope = rememberCoroutineScope()

    var atEnd by remember { mutableStateOf(true) }
    var isRunning by remember { mutableStateOf(false) }

    val painter = rememberAnimatedVectorPainter(image, atEnd = atEnd)

    Image(
        painter = painter,
        contentDescription = null,
        modifier = Modifier
            .clip(RoundedCornerShape(aboutLogoSize / 2))
            .clickable {
                if (!isRunning) {
                    coroutineScope.launch {
                        isRunning = true
                        atEnd = false
                        delay(animDuration)
                        atEnd = true
                        delay(animDuration)
                        isRunning = false
                    }
                }
            }
            .size(aboutLogoSize),
    )
}
