package u9521.mioBox.hook.components.launcher.drawerscrim

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import kotlin.math.roundToInt

private const val SEARCH_BAR_EXTRA_TOP_DP = 18f
private const val SHADOW_RADIUS = 6.0f
private const val SHADOW_DY = 3.0f
private const val SHADOW_COLOR = 0x45000000

/** Styles drawer icons, headers, search box, insets, and expanded header drag-to-dismiss hit-testing. */
internal class DrawerForegroundStyler(
    private val handles: DrawerScrimHandles,
    private val palette: DrawerScrimPalette,
) {
    val activeScroller = ThreadLocal<View?>()

    fun clear() {
        activeScroller.remove()
    }

    fun isAllAppsBubbleIcon(view: View): Boolean {
        val cls = handles.bubbleCls ?: return false
        if (!cls.isInstance(view)) return false
        val display = runCatching { handles.bubbleGetIconDisplay?.invoke(view) as? Int }.getOrNull()
        return display == 1
    }

    fun applyBubbleTextStyle(view: TextView) {
        val isDark = palette.isScrimDark(view.context)
        val targetColor = palette.drawerTextColor(isDark)
        runCatching {
            handles.bubbleTextColorField.setInt(view, targetColor)
            handles.bubbleTextColorListField.set(view, null)
            val alpha = handles.bubbleTextAlphaField.getFloat(view)
            handles.bubbleSetTextAlpha?.invoke(view, alpha)
        }.onFailure {
            view.setTextColor(targetColor)
        }
        updateTextShadow(view.paint, isDark)
    }

    fun applySearchBarStyle(container: View) {
        val ctx = container.context
        val isDark = palette.isScrimDark(ctx)
        val searchId = palette.resId(ctx, "apps_search_container_layout", "id")
        val searchView = if (searchId != 0) container.findViewById<View>(searchId) else null
        if (searchView is TextView) {
            searchView.setTextColor(palette.drawerTextColor(isDark))
            val hintName = if (isDark) "all_apps_search_hint_mfv_light" else "all_apps_search_hint_mfv_dark"
            val hintId = palette.resId(ctx, hintName, "drawable")
            if (hintId != 0) {
                searchView.setHintTextColor(ctx.getColorStateList(hintId))
            }
            val bgName = if (isDark) "bg_all_apps_searchbox_mfv_light" else "bg_all_apps_searchbox_mfv_dark"
            val bgId = palette.resId(ctx, bgName, "drawable")
            if (bgId != 0) {
                searchView.background = ctx.getDrawable(bgId)
            }
        }
        val menuId = palette.resId(ctx, "all_apps_menu_btn", "id")
        val menuBtn = if (menuId != 0) container.findViewById<View>(menuId) else null
        if (menuBtn != null && menuBtn.isVisible) {
            val tintName = if (isDark) "more_menu_background_tint_light" else "more_menu_background_tint_dark"
            val tintId = palette.resId(ctx, tintName, "color")
            if (tintId != 0) {
                menuBtn.backgroundTintList = ColorStateList.valueOf(ctx.getColor(tintId))
            }
        }
    }

    fun resolveScrollerShadowArgs(paint: Paint): Array<Any>? {
        val scroller = activeScroller.get() ?: return null
        val scrollerPaint = handles.scrollerPaintField?.get(scroller) as? Paint
        if (scrollerPaint != null && scrollerPaint !== paint) return null

        val isDark = palette.isScrimDark(scroller.context)
        val colorName = if (isDark) {
            "all_apps_unfocus_index_mifavor_light"
        } else {
            "all_apps_unfocus_index_mifavor_dark"
        }
        val colorId = palette.resId(scroller.context, colorName, "color")
        if (colorId != 0) {
            paint.color = scroller.resources.getColor(colorId, null)
        }
        return arrayOf(paint, isDark)
    }

    fun applyAdapterTextStyle(tv: TextView, isTitle: Boolean) {
        val isDark = palette.isScrimDark(tv.context)
        if (isTitle) {
            val titleColorName = if (isDark) "all_apps_title_color_light" else "all_apps_title_color_dark"
            val colorId = palette.resId(tv.context, titleColorName, "color")
            val color = if (colorId != 0) tv.context.getColor(colorId) else palette.drawerTextColor(isDark)
            if (tv.currentTextColor != color) {
                tv.setTextColor(color)
            }
            updateTextShadow(tv.paint, isDark)
        } else if (isAllAppsBubbleIcon(tv)) {
            applyBubbleTextStyle(tv)
        } else {
            tv.setTextColor(palette.drawerTextColor(isDark))
            updateTextShadow(tv.paint, isDark)
        }
    }

    fun applyBoundItemStyle(itemView: View, viewType: Int) {
        when (viewType) {
            2 -> if (itemView is TextView && isAllAppsBubbleIcon(itemView)) {
                applyBubbleTextStyle(itemView)
            }

            4 -> if (itemView is TextView) {
                val isDark = palette.isScrimDark(itemView.context)
                itemView.setTextColor(palette.drawerTextColor(isDark))
                updateTextShadow(itemView.paint, isDark)
            }
        }
    }

    fun applyWorkPausedStyle(card: View) {
        val ctx = card.context
        val color = palette.drawerTextColor(palette.isScrimDark(ctx))
        listOf("work_apps_paused_title", "work_apps_paused_content", "enable_work_apps").forEach { name ->
            val viewId = palette.resId(ctx, name, "id")
            val tv = if (viewId != 0) card.findViewById<View>(viewId) as? TextView else null
            if (tv != null) {
                tv.setTextColor(color)
                updateTextShadow(tv.paint, false)
            }
        }
    }

    fun applyMenuBarTopMargin(view: View, insets: Rect) {
        if (view.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) return
        val lp = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val desired = insets.top + palette.dpToPx(view.context, SEARCH_BAR_EXTRA_TOP_DP).roundToInt()
        if (lp.topMargin != desired) {
            lp.topMargin = desired
            view.requestLayout()
        }
    }

    fun updateTextShadow(paint: Paint?, enabled: Boolean) {
        if (paint == null) return
        if (enabled) {
            paint.setShadowLayer(SHADOW_RADIUS, 0.0f, SHADOW_DY, SHADOW_COLOR)
        } else {
            paint.clearShadowLayer()
        }
    }

    fun shouldHeaderContainerScroll(appsView: View, ev: MotionEvent): Boolean {
        val tmpLoc = IntArray(2)
        val coordBase = findDragLayerBase(appsView)
        coordBase.getLocationInWindow(tmpLoc)
        val winX = ev.x + tmpLoc[0]
        val winY = ev.y + tmpLoc[1]

        val fastScroller = findViewByName(appsView, "fast_scroller")
        val letterLayout = findViewByName(appsView, "scroll_letter_layout")
        if (isPointInWindowView(fastScroller, winX, winY, tmpLoc) ||
            isPointInWindowView(letterLayout, winX, winY, tmpLoc)
        ) {
            return false
        }

        val searchContainer = findViewByName(appsView, "search_container_all_apps")
        if (searchContainer == null || searchContainer.visibility != View.VISIBLE || searchContainer.height <= 0) {
            return false
        }
        searchContainer.getLocationInWindow(tmpLoc)
        var headerBottom = (tmpLoc[1] + searchContainer.height).toFloat()

        val tabs = findViewByName(appsView, "tabs")
        if (tabs != null && tabs.isVisible && tabs.isShown && tabs.height > 0) {
            tabs.getLocationInWindow(tmpLoc)
            val tabsBottom = (tmpLoc[1] + tabs.height).toFloat()
            if (tabsBottom > headerBottom) {
                headerBottom = tabsBottom
            }
        }
        return winY <= headerBottom
    }

    private fun findDragLayerBase(appsView: View): View {
        val dlCls = handles.dragLayerCls
        if (dlCls != null) {
            var p = appsView.parent
            while (p is View) {
                if (dlCls.isInstance(p)) return p
                p = p.parent
            }
            val ctx = appsView.context
            val getDragLayer = handles.launcherGetDragLayer
            if (ctx != null && getDragLayer != null) {
                val dl = runCatching { getDragLayer.invoke(ctx) as? View }.getOrNull()
                if (dl != null) return dl
            }
        }
        return appsView.rootView
    }

    private fun findViewByName(root: View, name: String): View? {
        val viewId = palette.resId(root.context, name, "id")
        return if (viewId != 0) root.findViewById(viewId) else null
    }

    private fun isPointInWindowView(view: View?, winX: Float, winY: Float, tmpLoc: IntArray): Boolean {
        if (view == null || view.visibility != View.VISIBLE || view.width <= 0 || view.height <= 0) return false
        view.getLocationInWindow(tmpLoc)
        val left = tmpLoc[0].toFloat()
        val top = tmpLoc[1].toFloat()
        return winX >= left && winX < left + view.width && winY >= top && winY < top + view.height
    }
}
