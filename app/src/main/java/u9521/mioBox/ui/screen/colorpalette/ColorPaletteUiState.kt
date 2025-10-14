package u9521.mioBox.ui.screen.colorpalette

import androidx.compose.runtime.Immutable
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import u9521.mioBox.data.ColorMode
import u9521.mioBox.data.UiSettings

/**
 * Snapshot rendered by [ColorPaletteScreenBreeze].
 *
 * The dropdown option lists and their selected indices are pre-computed so the screen only maps
 * an index back to a value instead of rebuilding enum lists on every recomposition.
 */
@Immutable
data class ColorPaletteUiState(
    val settings: UiSettings,
    val paletteStyles: List<PaletteStyle>,
    val paletteStyleNames: List<String>,
    val selectedStyleIndex: Int,
    val colorSpecs: List<ColorSpec.SpecVersion>,
    val colorSpecNames: List<String>,
    val selectedSpecIndex: Int,
)

class ColorPaletteActions(
    val onBack: () -> Unit,
    val onColorModeChange: (ColorMode) -> Unit,
    val onKeyColorChange: (Int) -> Unit,
    val onPaletteStyleChange: (PaletteStyle) -> Unit,
    val onColorSpecChange: (ColorSpec.SpecVersion) -> Unit,
    val onEnableBlurChange: (Boolean) -> Unit,
    val onPageScaleChange: (Float) -> Unit,
)
