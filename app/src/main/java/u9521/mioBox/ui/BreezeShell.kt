package u9521.mioBox.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import u9521.mioBox.data.UiSettings
import u9521.mioBox.data.repository.SettingsRepository
import u9521.mioBox.ui.component.breeze.overlay.BreezeOverlayHost
import u9521.mioBox.ui.component.breeze.overlay.BreezeOverlayHostState
import u9521.mioBox.ui.component.breeze.overlay.OverlayBackdrop
import u9521.mioBox.ui.component.breeze.overlay.rememberBreezeOverlayHostState
import u9521.mioBox.ui.theme.BreezeTheme
import u9521.mioBox.ui.theme.LocalEnableBlur

/** Settings repository of the running app; provided once by `BreezeApp`. */
val LocalSettingsRepository = staticCompositionLocalOf<SettingsRepository> {
    error("LocalSettingsRepository not provided")
}

/**
 * Skin runtime shell: theme, blur flag and the shared overlay window around [content].
 *
 * Swapping skins means replacing this composable only; the navigator, pager state and every
 * `NavEntry` view model store live above it and therefore survive the swap.
 */
@Composable
fun BreezeShell(
    settings: UiSettings,
    overlayHost: BreezeOverlayHostState = rememberBreezeOverlayHostState(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalEnableBlur provides settings.enableBlur) {
        BreezeTheme(settings = settings) {
            BreezeOverlayHost(
                state = overlayHost,
                backdrop = if (settings.enableBlur) OverlayBackdrop.Blur else OverlayBackdrop.Scrim,
            ) {
                content()
            }
        }
    }
}