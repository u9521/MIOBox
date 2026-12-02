package u9521.mioBox.hook.components.systemui.color

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.dynamiccolor.MaterialDynamicColors
import com.materialkolor.hct.Hct
import com.materialkolor.scheme.DynamicScheme
import com.materialkolor.scheme.SchemeContent
import com.materialkolor.scheme.SchemeExpressive
import com.materialkolor.scheme.SchemeFidelity
import com.materialkolor.scheme.SchemeFruitSalad
import com.materialkolor.scheme.SchemeMonochrome
import com.materialkolor.scheme.SchemeNeutral
import com.materialkolor.scheme.SchemeRainbow
import com.materialkolor.scheme.SchemeTonalSpot
import com.materialkolor.scheme.SchemeVibrant
import com.materialkolor.scheme.Variant
import org.json.JSONObject
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.components.systemui.color.SystemUIColorPlugin.id

/**
 * Process-wide Material colour provider. Holds the light/dark [SystemColorScheme] derived from the
 * device's own primary colours; [SystemUIColorPlugin] builds and refreshes it, callers only read.
 * Reading before the first [refresh] throws, so an uninitialised engine is never silently guessed.
 */
internal object SystemUIColor {
    private val SPEC = ColorSpec.SpecVersion.SPEC_2025
    private val PLATFORM = DynamicScheme.Platform.PHONE
    private const val SECURE_KEY = "theme_customization_overlay_packages"
    private const val FIELD_THEME_STYLE = "android.theme.customization.theme_style"

    private class Snapshot(val light: SystemColorScheme, val dark: SystemColorScheme)

    @Volatile
    private var snapshot: Snapshot? = null

    @Volatile
    var night: Boolean = false
        private set

    val light: SystemColorScheme get() = snapshot?.light ?: fail()

    val dark: SystemColorScheme get() = snapshot?.dark ?: fail()

    /** Roles for the mode last reported to [refresh]. */
    val auto: SystemColorScheme get() = (snapshot ?: fail()).let { if (night) it.dark else it.light }

    private fun fail(): Nothing = throw IllegalStateException("SystemUIColor read before publish")

    /** Rebuilds and publishes the snapshot; throws if the light seed cannot be read. */
    fun refresh(context: Context, night: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) throw Throwable("unsupported version")
        val lightSeed = context.getColor(android.R.color.system_primary_light)
        val darkSeed = runCatching { context.getColor(android.R.color.system_primary_dark) }
            .getOrDefault(lightSeed)
        val variant = readVariant(context)
        snapshot = Snapshot(
            light = build(variant, Hct.fromInt(lightSeed), false),
            dark = build(variant, Hct.fromInt(darkSeed), true),
        )
        HookLog.d(
            id,
            "update night:$night ,lightSeed:${lightSeed.toHexString()}, darkSeed:${
                darkSeed.toHexString()
            }",
        )

        this.night = night
    }

    fun clear() {
        snapshot = null
    }

    private fun build(variant: Variant, hct: Hct, isDark: Boolean): SystemColorScheme {
        val scheme = schemeFor(variant, hct, isDark)
        val colors = MaterialDynamicColors()
        val values = LinkedHashMap<String, Int>()
        for (role in colors.allDynamicColors()) values[role.name] = role.invoke().getArgb(scheme)
        return SystemColorScheme(values)
    }

    private fun schemeFor(variant: Variant, hct: Hct, isDark: Boolean): DynamicScheme = when (variant) {
        Variant.MONOCHROME -> SchemeMonochrome(hct, isDark, 0.0, SPEC, PLATFORM)
        Variant.NEUTRAL -> SchemeNeutral(hct, isDark, 0.0, SPEC, PLATFORM)
        Variant.TONAL_SPOT -> SchemeTonalSpot(hct, isDark, 0.0, SPEC, PLATFORM)
        Variant.VIBRANT -> SchemeVibrant(hct, isDark, 0.0, SPEC, PLATFORM)
        Variant.EXPRESSIVE -> SchemeExpressive(hct, isDark, 0.0, SPEC, PLATFORM)
        Variant.FIDELITY -> SchemeFidelity(hct, isDark, 0.0, SPEC, PLATFORM)
        Variant.CONTENT -> SchemeContent(hct, isDark, 0.0, SPEC, PLATFORM)
        Variant.RAINBOW -> SchemeRainbow(hct, isDark, 0.0, SPEC, PLATFORM)
        Variant.FRUIT_SALAD -> SchemeFruitSalad(hct, isDark, 0.0, SPEC, PLATFORM)
    }

    /** Device theme style -> Material Variant; unknown (SPRITZ / ZTE_* etc.) falls back to TonalSpot. */
    private fun readVariant(context: Context): Variant {
        val raw = runCatching {
            Settings.Secure.getString(context.contentResolver, SECURE_KEY)
        }.getOrNull() ?: return Variant.TONAL_SPOT
        val name = runCatching { JSONObject(raw).optString(FIELD_THEME_STYLE, "") }.getOrDefault("")
        return when (name.uppercase()) {
            "TONAL_SPOT" -> Variant.TONAL_SPOT
            "VIBRANT" -> Variant.VIBRANT
            "EXPRESSIVE" -> Variant.EXPRESSIVE
            "NEUTRAL" -> Variant.NEUTRAL
            "MONOCHROME", "MONOCHROMATIC" -> Variant.MONOCHROME
            "FIDELITY" -> Variant.FIDELITY
            "CONTENT" -> Variant.CONTENT
            "RAINBOW" -> Variant.RAINBOW
            "FRUIT_SALAD" -> Variant.FRUIT_SALAD
            else -> Variant.TONAL_SPOT
        }
    }
}
