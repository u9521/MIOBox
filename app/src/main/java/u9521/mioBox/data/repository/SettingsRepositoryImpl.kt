package u9521.mioBox.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet
import u9521.mioBox.data.ColorMode
import u9521.mioBox.data.UiSettings

private const val SETTINGS_PREFS = "settings"

private const val KEY_COLOR_MODE = "color_mode"
private const val KEY_KEY_COLOR = "key_color"
private const val KEY_PALETTE_STYLE = "color_style"
private const val KEY_COLOR_SPEC = "color_spec"
private const val KEY_ENABLE_BLUR = "enable_blur"
private const val KEY_PAGE_SCALE = "page_scale"

/** Range the page-scale slider offers; values outside it are clamped on read and write. */
private const val MIN_PAGE_SCALE = 0.8f
private const val MAX_PAGE_SCALE = 1.1f

/** [SettingsRepository] backed by [SharedPreferences]; enum names are parsed once on construction. */
class SettingsRepositoryImpl(context: Context) : SettingsRepository {

    private val prefs = context.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)

    private val mutableSettings = MutableStateFlow(readFromPrefs())

    override val settings: StateFlow<UiSettings> = mutableSettings.asStateFlow()

    override fun update(transform: (UiSettings) -> UiSettings) {
        var previous: UiSettings? = null
        val updated = mutableSettings.updateAndGet { current ->
            previous = current
            transform(current).normalized()
        }
        previous?.let { writeChanged(it, updated) }
    }

    private fun UiSettings.normalized(): UiSettings =
        copy(pageScale = pageScale.coerceIn(MIN_PAGE_SCALE, MAX_PAGE_SCALE))

    private fun readFromPrefs(): UiSettings = UiSettings(
        colorMode = ColorMode.fromValue(prefs.getInt(KEY_COLOR_MODE, ColorMode.SYSTEM.value)),
        keyColor = prefs.getInt(KEY_KEY_COLOR, 0),
        paletteStyle = prefs.enumOrDefault(KEY_PALETTE_STYLE, PaletteStyle.TonalSpot),
        colorSpec = prefs.enumOrDefault(KEY_COLOR_SPEC, ColorSpec.SpecVersion.SPEC_2025),
        enableBlur = prefs.getBoolean(KEY_ENABLE_BLUR, true),
        pageScale = prefs.getFloat(KEY_PAGE_SCALE, 1f).coerceIn(MIN_PAGE_SCALE, MAX_PAGE_SCALE),
    )

    private fun writeChanged(previous: UiSettings, updated: UiSettings) {
        prefs.edit {
            if (previous.colorMode != updated.colorMode) {
                putInt(KEY_COLOR_MODE, updated.colorMode.value)
            }
            if (previous.keyColor != updated.keyColor) putInt(KEY_KEY_COLOR, updated.keyColor)
            if (previous.paletteStyle != updated.paletteStyle) {
                putString(KEY_PALETTE_STYLE, updated.paletteStyle.name)
            }
            if (previous.colorSpec != updated.colorSpec) {
                putString(KEY_COLOR_SPEC, updated.colorSpec.name)
            }
            if (previous.enableBlur != updated.enableBlur) {
                putBoolean(KEY_ENABLE_BLUR, updated.enableBlur)
            }
            if (previous.pageScale != updated.pageScale) {
                putFloat(KEY_PAGE_SCALE, updated.pageScale)
            }
        }
    }
}

/** Reads an enum stored by name, falling back to [default] for missing or renamed values. */
private inline fun <reified T : Enum<T>> SharedPreferences.enumOrDefault(
    key: String,
    default: T,
): T {
    val stored = getString(key, null) ?: return default
    return runCatching { enumValueOf<T>(stored) }.getOrDefault(default)
}
