package u9521.mioBox.ui.screen.colorpalette

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import u9521.mioBox.ui.LocalSettingsRepository
import u9521.mioBox.ui.nav.LocalBreezeNavigator

/** Reads the live `SettingsRepository` and writes every change back through `update`. */
@Composable
fun ColorPaletteEntry() {
    val repository = LocalSettingsRepository.current
    val navigator = LocalBreezeNavigator.current
    val settings by repository.settings.collectAsStateWithLifecycle()

    // Option lists and their labels are built once: the enums are fixed and only the indices move.
    val paletteStyles = remember { PaletteStyle.entries }
    val paletteStyleNames = remember(paletteStyles) { paletteStyles.map { it.name } }
    val colorSpecs = remember { ColorSpec.SpecVersion.entries }
    val colorSpecNames = remember(colorSpecs) { colorSpecs.map { it.name } }
    val state = ColorPaletteUiState(
        settings = settings,
        paletteStyles = paletteStyles,
        paletteStyleNames = paletteStyleNames,
        selectedStyleIndex = paletteStyles.indexOf(settings.paletteStyle).coerceAtLeast(0),
        colorSpecs = colorSpecs,
        colorSpecNames = colorSpecNames,
        selectedSpecIndex = colorSpecs.indexOf(settings.colorSpec).coerceAtLeast(0),
    )

    val actions = ColorPaletteActions(
        onBack = { navigator.pop() },
        onColorModeChange = { mode -> repository.update { it.copy(colorMode = mode) } },
        onKeyColorChange = { color -> repository.update { it.copy(keyColor = color) } },
        onPaletteStyleChange = { style -> repository.update { it.copy(paletteStyle = style) } },
        onColorSpecChange = { spec -> repository.update { it.copy(colorSpec = spec) } },
        onEnableBlurChange = { enabled -> repository.update { it.copy(enableBlur = enabled) } },
        onPageScaleChange = { scale -> repository.update { it.copy(pageScale = scale) } },
    )

    ColorPaletteScreenBreeze(state = state, actions = actions)
}
