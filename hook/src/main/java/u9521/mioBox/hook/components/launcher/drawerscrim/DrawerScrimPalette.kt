package u9521.mioBox.hook.components.launcher.drawerscrim

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.WindowManager
import kotlin.math.roundToInt

private const val SETTING_DISPLAY_GAUSSIAN_BLUR = "display_gaussian_blur"
private const val BLUR_RADIUS_FALLBACK_DP = 34f
private const val OUTER_SCRIM_BLUR = 0x4D000000
private const val OUTER_SCRIM_NO_BLUR = 0x59000000
private const val SHEET_BG_FALLBACK_DARK = 0xFF141414.toInt()
private const val SHEET_BG_FALLBACK_LIGHT = 0xFFFAF8FA.toInt()
private const val SHEET_FG_ALPHA_DARK = 56
private const val SHEET_BG_ALPHA_DARK = 118
private const val SHEET_FG_ALPHA_LIGHT = 46
private const val SHEET_BG_ALPHA_LIGHT = 97
private const val SHEET_NO_BLUR_ALPHA_DARK = 204
private const val SHEET_NO_BLUR_ALPHA_LIGHT = 209
private const val DRAWER_LIGHT_TEXT = -1 // 0xFFFFFFFF
private const val DRAWER_DARK_TEXT = 0xDE000000.toInt()

/** Resolves blur status, dynamic frosted scrim colors, opaque fallbacks, and SysUI contrast rules. */
internal class DrawerScrimPalette(private val handles: DrawerScrimHandles) {
    private val resCache = HashMap<String, Int>()

    fun clear() {
        synchronized(resCache) { resCache.clear() }
    }

    fun dpToPx(context: Context, dp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, context.resources.displayMetrics)

    @SuppressLint("DiscouragedApi")
    fun resId(context: Context, name: String, defType: String, pkgName: String = context.packageName): Int {
        val key = "$pkgName:$defType:$name"
        synchronized(resCache) {
            resCache[key]?.let { return it }
        }
        val id = context.resources.getIdentifier(name, defType, pkgName)
        if (id != 0) {
            synchronized(resCache) { resCache[key] = id }
        }
        return id
    }

    @SuppressLint("DiscouragedApi")
    fun resolveMaxBlurRadiusPx(context: Context): Int {
        val res = context.resources
        val id = res.getIdentifier("max_depth_blur_radius_enhanced", "dimen", context.packageName)
        return if (id != 0) {
            res.getDimensionPixelSize(id)
        } else {
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, BLUR_RADIUS_FALLBACK_DP, res.displayMetrics)
                .roundToInt()
        }
    }

    @SuppressLint("PrivateApi")
    fun isBlurActive(context: Context, depthController: Any?): Boolean {
        val crossWindow = runCatching {
            context.getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled == true
        }.getOrElse {
            runCatching {
                val cls = Class.forName("android.view.CrossWindowBlurListeners", false, context.classLoader)
                val inst = cls.getMethod("getInstance").invoke(null)
                cls.getMethod("isCrossWindowBlurEnabled").invoke(inst) as? Boolean == true
            }.getOrDefault(false)
        }
        if (!crossWindow) return false
        val globalBlur = runCatching {
            Settings.Global.getInt(context.contentResolver, SETTING_DISPLAY_GAUSSIAN_BLUR, 0)
        }.getOrDefault(0)
        if (globalBlur != 0) return false
        if (depthController != null) {
            if (handles.blurDisabledField?.getBoolean(null) == true) return false
            if (handles.pauseBlursField?.getBoolean(depthController) == true) return false
        }
        return true
    }

    fun isNightMode(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    fun resolveOpaqueSurfaceDim(context: Context, night: Boolean): Int {
        if(Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) throw Throwable("unsupported version")
        val dimId = resId(context, "materialColorSurfaceDim", "color")
        if (dimId != 0) {
            return setAlphaComponent(context.getColor(dimId), 255)
        }
        val attrId = resId(context, "allAppsScrimColor", "attr")
        if (attrId != 0) {
            val tv = TypedValue()
            if (context.theme.resolveAttribute(attrId, tv, true)) {
                val color = if (tv.resourceId != 0) context.getColor(tv.resourceId) else tv.data
                return setAlphaComponent(color, 255)
            }
        }
        val fallbackRes = if (night) {
            android.R.color.system_surface_dim_dark
        } else {
            android.R.color.system_surface_dim_light
        }
        return setAlphaComponent(context.getColor(fallbackRes), 255)
    }

    fun resolveOuterScrimColor(context: Context, blurActive: Boolean, night: Boolean): Int =
        if (blurActive) OUTER_SCRIM_BLUR else OUTER_SCRIM_NO_BLUR

    private fun resolveDynamicColor(context: Context, resName: String, fallbackColor: Int): Int {
        val id = resId(context, resName, "color", "android")
        if (id == 0) return fallbackColor
        return runCatching { context.getColor(id) }.getOrDefault(fallbackColor)
    }

    fun resolveSheetScrimColor(context: Context, blurActive: Boolean, night: Boolean = isNightMode(context)): Int {
        if (!blurActive) {
            val baseColor = resolveOpaqueSurfaceDim(context, night)
            val alpha = if (night) SHEET_NO_BLUR_ALPHA_DARK else SHEET_NO_BLUR_ALPHA_LIGHT
            return setAlphaComponent(baseColor, alpha)
        }
        val fgFallback = context.getColor(
            if (night) android.R.color.system_accent1_800 else android.R.color.system_accent1_100,
        )
        val bgFallback = if (night) SHEET_BG_FALLBACK_DARK else SHEET_BG_FALLBACK_LIGHT
        val fgColor = resolveDynamicColor(context, "surface_effect_0_color", fgFallback)
        val bgColor = resolveDynamicColor(context, "surface_effect_1_color", bgFallback)
        val fgAlpha = if (night) SHEET_FG_ALPHA_DARK else SHEET_FG_ALPHA_LIGHT
        val bgAlpha = if (night) SHEET_BG_ALPHA_DARK else SHEET_BG_ALPHA_LIGHT
        return compositeColors(setAlphaComponent(fgColor, fgAlpha), setAlphaComponent(bgColor, bgAlpha))
    }

    fun isScrimDark(context: Context, depthController: Any? = null): Boolean {
        val night = isNightMode(context)
        val sheet = resolveSheetScrimColor(context, isBlurActive(context, depthController), night)
        return Color.luminance(sheet) < 0.5f
    }

    fun shouldUseLightSysUiIcons(context: Context, depthController: Any? = null): Boolean {
        val blurActive = isBlurActive(context, depthController)
        val night = isNightMode(context)
        val outer = resolveOuterScrimColor(context, blurActive, night)
        return Color.alpha(outer) < 255 || Color.luminance(outer) < 0.5f
    }

    fun isBackgroundFullyOpaque(context: Context, depthController: Any? = null): Boolean {
        val blurActive = isBlurActive(context, depthController)
        val night = isNightMode(context)
        val outer = resolveOuterScrimColor(context, blurActive, night)
        val sheet = resolveSheetScrimColor(context, blurActive, night)
        return Color.alpha(outer) == 255 && Color.alpha(sheet) == 255
    }

    fun drawerTextColor(isDark: Boolean): Int = if (isDark) DRAWER_LIGHT_TEXT else DRAWER_DARK_TEXT

    fun setAlphaComponent(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)

    fun compositeColors(fg: Int, bg: Int): Int {
        val fgA = Color.alpha(fg) / 255f
        val bgA = Color.alpha(bg) / 255f
        val outA = fgA + bgA * (1f - fgA)
        if (outA <= 0f) return 0
        val r = ((Color.red(fg) * fgA + Color.red(bg) * bgA * (1f - fgA)) / outA).roundToInt().coerceIn(0, 255)
        val g = ((Color.green(fg) * fgA + Color.green(bg) * bgA * (1f - fgA)) / outA).roundToInt().coerceIn(0, 255)
        val b = ((Color.blue(fg) * fgA + Color.blue(bg) * bgA * (1f - fgA)) / outA).roundToInt().coerceIn(0, 255)
        val a = (outA * 255f).roundToInt().coerceIn(0, 255)
        return Color.argb(a, r, g, b)
    }
}
