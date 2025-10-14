package u9521.mioBox.ui.screen.about

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalUriHandler
import u9521.mioBox.ui.nav.LocalBreezeNavigator

private const val GITHUB_REPO_URL = "https://github.com/u9521/MIOBox"

/** Wires [AboutBreeze] to [LocalBreezeNavigator] and external link opening. */
@Composable
fun AboutEntry() {
    val navigator = LocalBreezeNavigator.current
    val uriHandler = LocalUriHandler.current

    AboutBreeze(
        onBack = { navigator.pop() },
        onOpenGithub = { runCatching { uriHandler.openUri(GITHUB_REPO_URL) } },
    )
}
