package u9521.mioBox.hook.components.launcher.drawerscrim

import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Pair
import android.view.View
import android.view.WindowInsets
import java.util.WeakHashMap
import kotlin.math.roundToInt

private const val SCRIM_RADIUS_FALLBACK_DP = 28f
private const val HANDLE_WIDTH_DP = 32f
private const val HANDLE_HEIGHT_DP = 4f
private const val HANDLE_CORNER_DP = 2f
private const val HANDLE_TOP_OFFSET_DP = 10f
private const val HANDLE_DARK_MODE = 0x66FFFFFF
private const val HANDLE_LIGHT_MODE = 0x4D000000

/** Manages drawer state matching, scrim color syncing, double-layer card drawing, and night-mode refresh. */
internal class DrawerScrimRenderer(
    private val handles: DrawerScrimHandles,
    private val palette: DrawerScrimPalette,
) {
    private val lastNightByScrim = WeakHashMap<View, Int>()
    private val sheetPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun clear() {
        synchronized(lastNightByScrim) { lastNightByScrim.clear() }
    }

    fun getDepthController(launcher: Any): Any? = handles.depthAccessor?.get(launcher)

    fun isDrawerScrimActive(launcher: Any, scrimView: View): Boolean {
        if (handles.scrimIsBluredField?.getBoolean(scrimView) == true) return false
        val sm = handles.launcherGetStateManager?.invoke(launcher) ?: return false
        val cur = runCatching { handles.stateManagerGetState.invoke(sm) }.getOrNull()
        val target = runCatching { handles.stateManagerGetTargetState.invoke(sm) }.getOrNull()
        val stable = runCatching { handles.stateManagerGetStableState.invoke(sm) }.getOrNull()
        val animPair = runCatching { handles.stateManagerGetAnimPair?.invoke(sm) as? Pair<*, *> }.getOrNull()
        val to = animPair?.second

        if (!isAllowedState(cur) || !isAllowedState(target) || !isAllowedState(stable) || !isAllowedState(to)) {
            return false
        }
        if (isAllAppsState(cur) || isAllAppsState(target) || isAllAppsState(stable)) return true

        val appsView = handles.launcherGetAppsView?.invoke(launcher) as? View
        return appsView?.visibility == View.VISIBLE && target == null
    }

    private fun isAllAppsState(state: Any?): Boolean =
        state != null && handles.allAppsStateCls.isInstance(state)

    private fun isAllowedState(state: Any?): Boolean {
        if (state == null) return true
        if (handles.allAppsStateCls.isInstance(state)) return true
        return state.javaClass.superclass == handles.launcherStateBaseCls && state.toString() == "Normal"
    }

    fun ensureShelfRadius(scrim: View) {
        val field = handles.scrimRadiusField ?: return
        if (field.getFloat(scrim) <= 0.0f) {
            field.setFloat(scrim, palette.dpToPx(scrim.context, SCRIM_RADIUS_FALLBACK_DP))
        }
    }

    fun syncShelfScrimColors(scrim: View, dispatchOpaqueness: Boolean) {
        val launcher = handles.scrimLauncherField.get(scrim) ?: return
        if (isDrawerScrimActive(launcher, scrim)) {
            val depth = getDepthController(launcher)
            val sheetBase = palette.resolveSheetScrimColor(
                scrim.context,
                palette.isBlurActive(scrim.context, depth),
                palette.isNightMode(scrim.context),
            )
            val endAlpha = Color.alpha(sheetBase)
            val progress = handles.scrimProgressField.getFloat(scrim)
            val t = (1.0f - progress).coerceIn(0.0f, 1.0f)
            val alpha = (endAlpha * t).roundToInt().coerceIn(0, 255)
            val color = palette.setAlphaComponent(sheetBase, alpha)
            handles.scrimFlatColorField.setInt(scrim, color)
            handles.scrimShelfColorField.setInt(scrim, color)
            handles.scrimRemainingColorField?.setInt(scrim, 0)
        } else if (handles.scrimIsBluredField?.getBoolean(scrim) != true) {
            handles.scrimFlatColorField.setInt(scrim, 0)
            handles.scrimShelfColorField.setInt(scrim, 0)
        }
        if (dispatchOpaqueness) {
            runCatching { handles.scrimDispatchVisibility?.invoke(scrim) }
        }
    }

    fun drawDoubleLayerDrawerScrim(launcher: Any, scrim: View, canvas: Canvas) {
        val progress = handles.scrimProgressField.getFloat(scrim)
        val t = (1.0f - progress).coerceIn(0.0f, 1.0f)
        if (t <= 0.0f) return

        val ctx = scrim.context
        val night = palette.isNightMode(ctx)
        val blurActive = palette.isBlurActive(ctx, getDepthController(launcher))
        val outerBase = palette.resolveOuterScrimColor(ctx, blurActive, night)
        val outerAlpha = (Color.alpha(outerBase) * t).roundToInt().coerceIn(0, 255)
        if (outerAlpha > 0) {
            canvas.drawColor(palette.setAlphaComponent(outerBase, outerAlpha))
        }

        val topInset = handles.scrimTopOffsetField?.getFloat(scrim)?.takeIf { it > 0.0f }
            ?: scrim.rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())?.top?.toFloat()
                ?.takeIf { it > 0.0f }
            ?: palette.dpToPx(ctx, 24f)
        val restingTop = topInset
        val radius = handles.scrimRadiusField?.getFloat(scrim)?.takeIf { it > 0.0f }
            ?: palette.dpToPx(ctx, SCRIM_RADIUS_FALLBACK_DP)
        val shiftRange = handles.scrimShiftRangeField?.getFloat(scrim)?.takeIf { it > 0.0f }
            ?: (scrim.height.toFloat() - restingTop).coerceAtLeast(0.0f)
        val sheetTop = restingTop + shiftRange * progress.coerceIn(0.0f, 1.0f)

        val sheetBase = palette.resolveSheetScrimColor(ctx, blurActive, night)
        val sheetAlpha = (Color.alpha(sheetBase) * t).roundToInt().coerceIn(0, 255)
        if (sheetAlpha > 0) {
            sheetPaint.color = palette.setAlphaComponent(sheetBase, sheetAlpha)
            canvas.drawRoundRect(
                0.0f,
                sheetTop,
                scrim.width.toFloat(),
                scrim.height.toFloat() + radius,
                radius,
                radius,
                sheetPaint,
            )

            val handleBase = if (night) HANDLE_DARK_MODE else HANDLE_LIGHT_MODE
            val handleAlpha = (Color.alpha(handleBase) * t).roundToInt().coerceIn(0, 255)
            if (handleAlpha > 0) {
                handlePaint.color = palette.setAlphaComponent(handleBase, handleAlpha)
                val hw = palette.dpToPx(ctx, HANDLE_WIDTH_DP)
                val hh = palette.dpToPx(ctx, HANDLE_HEIGHT_DP)
                val hc = palette.dpToPx(ctx, HANDLE_CORNER_DP)
                val hLeft = (scrim.width.toFloat() - hw) * 0.5f
                val hTop = sheetTop + palette.dpToPx(ctx, HANDLE_TOP_OFFSET_DP)
                canvas.drawRoundRect(hLeft, hTop, hLeft + hw, hTop + hh, hc, hc, handlePaint)
            }
        }
    }

    fun scrimCoversTop(scrim: View): Boolean {
        if (scrim.visibility != View.VISIBLE || scrim.alpha <= 0.9f) return false
        val progress = handles.scrimProgressField.getFloat(scrim)
        return progress < 0.9f
    }

    fun handleNightModeChangeIfNeeded(scrim: View) {
        val nightMask = scrim.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val prev = synchronized(lastNightByScrim) {
            val old = lastNightByScrim[scrim]
            lastNightByScrim[scrim] = nightMask
            old
        }
        if (prev == null || prev == nightMask) return
        val launcher = handles.scrimLauncherField.get(scrim) ?: return
        val appsView = handles.launcherGetAppsView?.invoke(launcher) as? View ?: return
        appsView.post {
            runCatching { handles.allAppsUpdateColors.invoke(appsView, true) }
        }
    }
}
