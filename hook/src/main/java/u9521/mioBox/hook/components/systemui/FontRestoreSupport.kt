package u9521.mioBox.hook.components.systemui

import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import u9521.mioBox.hook.base.HookLog
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger

internal data class FontOverrideSpec(
    val bold: Boolean,
    val clearFontFeature: Boolean = false,
    val wrapContentWidth: Boolean = false,
)

/**
 * Shared main-thread style cache, window scan, and LIFO hot-restore helper for font-restore plugins.
 */
internal class FontRestoreTracker(private val scope: String) {
    private data class OriginalFontStyle(
        val typeface: Typeface?,
        val fontFeatureSettings: String?,
        val hasWidthOverride: Boolean,
        val layoutWidth: Int,
    )

    private data class StyleSnapshot(
        val tv: TextView,
        val beforeTypeface: Typeface?,
        val beforeFeature: String?,
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val generation = AtomicInteger(0)
    private val originals = WeakHashMap<TextView, OriginalFontStyle>()

    fun nextGeneration(): Int = generation.incrementAndGet()

    fun isActive(gen: Int): Boolean = generation.get() == gen

    fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    fun dispose() {
        val disposeGen = generation.incrementAndGet()
        runOnMain {
            if (generation.get() == disposeGen) {
                restoreAll()
            }
        }
    }

    fun applyTo(tv: TextView, spec: FontOverrideSpec) {
        checkMainThread()
        val lp = tv.layoutParams
        val existing = originals[tv]
        if (existing == null) {
            originals[tv] = OriginalFontStyle(
                typeface = tv.typeface,
                fontFeatureSettings = tv.fontFeatureSettings,
                hasWidthOverride = spec.wrapContentWidth && lp != null,
                layoutWidth = lp?.width ?: 0,
            )
        } else if (spec.wrapContentWidth && !existing.hasWidthOverride && lp != null) {
            originals[tv] = existing.copy(hasWidthOverride = true, layoutWidth = lp.width)
        }

        if (spec.bold) {
            tv.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        } else {
            tv.typeface = Typeface.DEFAULT
        }
        if (spec.clearFontFeature) {
            tv.fontFeatureSettings = ""
        }
        if (spec.wrapContentWidth && lp != null && lp.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT
            tv.layoutParams = lp
        }
        tv.requestLayout()
        tv.invalidate()
    }

    fun wrapResourceRefresh(
        views: List<TextView>,
        proceed: () -> Any?,
        reapply: () -> Unit,
    ): Any? {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            val result = proceed()
            runOnMain { reapply() }
            return result
        }
        val snapshots = views.mapNotNull { tv ->
            if (originals.containsKey(tv)) {
                StyleSnapshot(tv, tv.typeface, tv.fontFeatureSettings)
            } else {
                null
            }
        }
        val result = proceed()
        runCatching {
            for ((tv, beforeTypeface, beforeFeature) in snapshots) {
                val orig = originals[tv] ?: continue
                val currentTypeface = tv.typeface
                val currentFeature = tv.fontFeatureSettings
                val nextTypeface = if (currentTypeface !== beforeTypeface) currentTypeface else orig.typeface
                val nextFeature = if (currentFeature != beforeFeature) currentFeature else orig.fontFeatureSettings
                if (nextTypeface !== orig.typeface || nextFeature != orig.fontFeatureSettings) {
                    originals[tv] = orig.copy(
                        typeface = nextTypeface,
                        fontFeatureSettings = nextFeature,
                    )
                }
            }
            reapply()
        }.onFailure { HookLog.w(scope, "reapply_after_refresh_failed", it) }
        return result
    }

    fun scanWindowRoots(
        cl: ClassLoader,
        targetClassNames: Set<String>,
        onMatch: (className: String, view: View) -> Unit,
    ) = scanWindowRoots(scope, cl, targetClassNames, onMatch)

    private fun restoreAll() {
        checkMainThread()
        if (originals.isEmpty()) return
        val snapshot = originals.entries.mapNotNull { (k, v) -> k?.let { it to v } }
        originals.clear()
        for ((tv, orig) in snapshot) {
            runCatching {
                tv.typeface = orig.typeface
                tv.fontFeatureSettings = orig.fontFeatureSettings
                if (orig.hasWidthOverride) {
                    tv.layoutParams?.let { lp ->
                        if (lp.width != orig.layoutWidth) {
                            lp.width = orig.layoutWidth
                            tv.layoutParams = lp
                        }
                    }
                }
                tv.requestLayout()
                tv.invalidate()
            }.onFailure { HookLog.w(scope, "restore_view_failed view=${tv.javaClass.name}", it) }
        }
    }

    private fun checkMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "FontRestoreTracker($scope) must be accessed on the main thread"
        }
    }
}
