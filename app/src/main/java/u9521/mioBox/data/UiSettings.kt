package u9521.mioBox.data

import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec

/** Light/dark preference; [SYSTEM] follows the OS and [DARK_AMOLED] paints pure black surfaces. */
enum class ColorMode(val value: Int) {
    SYSTEM(0),
    LIGHT(1),
    DARK(2),
    DARK_AMOLED(3);

    val isSystem: Boolean get() = this == SYSTEM
    val isDark: Boolean get() = this == DARK || this == DARK_AMOLED
    val isAmoled: Boolean get() = this == DARK_AMOLED

    companion object {
        fun fromValue(value: Int): ColorMode = entries.firstOrNull { it.value == value } ?: SYSTEM
    }
}

/** Immutable snapshot of the persisted appearance preferences. */
data class UiSettings(
    val colorMode: ColorMode = ColorMode.SYSTEM,
    val keyColor: Int = 0,
    val paletteStyle: PaletteStyle = PaletteStyle.TonalSpot,
    val colorSpec: ColorSpec.SpecVersion = ColorSpec.SpecVersion.SPEC_2025,
    val enableBlur: Boolean = true,
    val pageScale: Float = 1.0f,
)
