package u9521.mioBox.hook.components.systemui

import android.annotation.SuppressLint
import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.ext.hookAllConstructors
import u9521.mioBox.hook.kernel.FeatureContext
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap
import java.lang.reflect.Array as ReflectArray

private const val CLS_MFV_QS_ANIMATOR = "com.zte.mifavor.qs.MfvQSAnimator"
private const val CLS_CC_PANEL_ANIMATOR = "com.zte.controlcenter.animation.ControlCenterPanelAnimator"
private const val CLS_CC_UTILS = "com.zte.controlcenter.animation.ControlCenterUtils"
private const val CLS_CC_UTILS_COMPANION = $$"com.zte.controlcenter.animation.ControlCenterUtils$Companion"
private const val CLS_SPRING_ANIM_EVENT = "com.android.systemui.statusbar.notification.stack.SpringAnimationEvent"
private const val CLS_SPRING_ANIM_COMPANION =
    $$"com.android.systemui.statusbar.notification.stack.SpringAnimationEvent$Companion"
private const val CLS_TOUCH_ANIMATOR = "com.android.systemui.qs.TouchAnimator"
private const val CLS_TOUCH_ANIMATOR_BUILDER = $$"com.android.systemui.qs.TouchAnimator$Builder"
private const val CLS_PROPERTY_ANIMATOR = "com.android.systemui.statusbar.notification.PropertyAnimator"
private const val CLS_ANIMATABLE_PROPERTY = "com.android.systemui.statusbar.notification.AnimatableProperty"
private const val CLS_QS_DIMEN_UTILS = "com.zte.utils.QsDimenUtils"
private const val CLS_SYSTEMUI_UTILS = "com.zte.utils.SystemuiUtils"
private const val CLS_FLAVOR_UTILS = "com.zte.utils.FlavorUtils"
private const val CLS_INTERPOLATORS = "com.android.app.animation.Interpolators"
private const val PKG_SYSTEMUI = "com.android.systemui"

private val STOCK_ROW_START_DELAY: Array<Float> = arrayOf(0.1f, 0.35f, 0.5f)
private const val STOCK_END_DELAY = 0.3f
private const val MAX_EXTENDED_START_DELAY = 0.55f
private const val EXTENDED_STEP_DECAY = 0.35f

private val refsCache = WeakHashMap<ClassLoader, AnimatorRefs>()
private val lastPageNumbers = WeakHashMap<Any, Int>()

internal fun installQsAnimatorHooks(
    ctx: FeatureContext,
    scope: String,
    onQsAnimatorSeen: (Any) -> Unit,
    onCcAnimatorSeen: (Any) -> Unit,
) {
    val refs = refsFor(ctx.classLoader, scope)
    installMfvQsAnimatorHooks(ctx, scope, refs, onQsAnimatorSeen)
    installCcPanelAnimatorHooks(ctx, scope, refs, onCcAnimatorSeen)
    installControlCenterUtilsHooks(ctx, scope, refs)
    installSpringAnimationEventHooks(ctx, scope, refs)
}

internal fun refreshQsAnimator(animator: Any, scope: String) {
    runOnMainThread(scope, "refresh_qs_animator") {
        val cl = animator.javaClass.classLoader ?: return@runOnMainThread
        val refs = refsFor(cl, scope)
        resetQsAnimatorViews(animator, refs, resetAlphaScale = true)
        resetFloatField(animator, refs.qsTransHeightField)
        refs.qsUpdateViewsMethod?.invoke(animator)
        refs.qsUpdateAnimatorsMethod?.invoke(animator)
        refs.qsSetCurrentPositionMethod?.invoke(animator)
    }
}

internal fun refreshCcAnimator(animator: Any, scope: String) {
    runOnMainThread(scope, "refresh_cc_animator") {
        val cl = animator.javaClass.classLoader ?: return@runOnMainThread
        val refs = refsFor(cl, scope)
        resetCcAnimatorViews(animator, refs)
        resetFloatField(animator, refs.ccTransHeightField)
        refs.ccUpdateViewsMethod?.invoke(animator)
    }
}

internal fun restoreQsAnimator(animator: Any, scope: String) {
    runOnMainThread(scope, "restore_qs_animator") {
        val cl = animator.javaClass.classLoader ?: return@runOnMainThread
        val refs = refsFor(cl, scope)
        resetQsAnimatorViews(animator, refs, resetAlphaScale = true)
        resetFloatField(animator, refs.qsTransHeightField)
        shrinkRowAnimatorsToStock(animator, refs, scope)
        clearLastPageNumber(animator)
        refs.qsUpdateViewsMethod?.invoke(animator)
        refs.qsUpdateAnimatorsMethod?.invoke(animator)
        refs.qsSetCurrentPositionMethod?.invoke(animator)
    }
}

internal fun restoreCcAnimator(animator: Any, scope: String) {
    runOnMainThread(scope, "restore_cc_animator") {
        val cl = animator.javaClass.classLoader ?: return@runOnMainThread
        val refs = refsFor(cl, scope)
        resetCcAnimatorViews(animator, refs)
        resetFloatField(animator, refs.ccTransHeightField)
        refs.ccUpdateViewsMethod?.invoke(animator)
    }
}

private fun installMfvQsAnimatorHooks(
    ctx: FeatureContext,
    scope: String,
    refs: AnimatorRefs,
    onQsAnimatorSeen: (Any) -> Unit,
) {
    val cls = refs.mfvQsAnimatorCls ?: run {
        HookLog.w(scope, "qs_animator_class_missing cls=$CLS_MFV_QS_ANIMATOR")
        return
    }

    ctx.hookAllConstructors(cls) { chain ->
        val res = chain.proceed()
        chain.thisObject?.let { animator ->
            onQsAnimatorSeen(animator)
            runCatching { syncRowStartDelaysAfterInit(animator, refs, scope) }
                .onFailure { HookLog.w(scope, "qs_ctor_row_delay_sync_failed", it) }
        }
        res
    }

    refs.qsUpdateAnimatorsMethod?.let { m ->
        ctx.hook(m).intercept { chain ->
            val animator = chain.thisObject ?: return@intercept chain.proceed()
            onQsAnimatorSeen(animator)
            runCatching { resetAllQsTileViewStates(animator, refs) }
                .onFailure { HookLog.w(scope, "qs_reset_tile_state_failed", it) }

            val prep = runCatching { prepareRowAnimatorsBeforeUpdate(animator, refs, scope) }
                .onFailure { HookLog.w(scope, "qs_prepare_row_animators_failed", it) }
                .getOrNull()

            val res = chain.proceed()
            runCatching { applyExpandedRowAnimators(animator, refs, prep) }
                .onFailure { HookLog.w(scope, "qs_update_animators_failed", it) }
            res
        }
    } ?: HookLog.w(scope, "method_missing target=$CLS_MFV_QS_ANIMATOR#updateAnimators")

    refs.qsSetPositionMethod?.let { m ->
        ctx.hook(m).intercept { chain ->
            val res = chain.proceed()
            val animator = chain.thisObject ?: return@intercept res
            val pos = chain.getArg(0) as? Float ?: return@intercept res
            runCatching { driveExtendedRowAnimators(animator, pos, refs) }
                .onFailure { HookLog.w(scope, "qs_set_position_failed", it) }
            res
        }
    } ?: HookLog.w(scope, "method_missing target=$CLS_MFV_QS_ANIMATOR#setPosition")

    refs.qsUpdateViewsMethod?.let { m ->
        ctx.hook(m).intercept { chain ->
            val animator = chain.thisObject ?: return@intercept chain.proceed()
            onQsAnimatorSeen(animator)
            val handled = runCatching { applyQsUpdateViews(animator, refs) }
                .onFailure { HookLog.w(scope, "qs_update_views_failed", it) }
                .getOrDefault(false)
            if (handled) null else chain.proceed()
        }
    } ?: HookLog.w(scope, "method_missing target=$CLS_MFV_QS_ANIMATOR#updateViews")

    refs.qsOnPageChangedMethod?.let { m ->
        ctx.hook(m).intercept { chain ->
            val animator = chain.thisObject ?: return@intercept chain.proceed()
            val wasFirst = isOnFirstPage(animator, refs)
            val res = chain.proceed()
            val isFirst = chain.getArg(0) as? Boolean ?: wasFirst
            val currentPage = getCurrentPageNumber(animator, refs)
            val lastPage = getLastPageNumber(animator)
            val pageChanged = currentPage != null && currentPage != lastPage
            if (wasFirst != isFirst || pageChanged) {
                if (currentPage != null) {
                    setLastPageNumber(animator, currentPage)
                }
                runCatching { refs.qsUpdateViewsMethod?.invoke(animator) }
                    .onFailure { HookLog.w(scope, "qs_page_change_update_views_failed", it) }
            }
            res
        }
    }

    refs.qsStartBackAnimMethod?.let { m ->
        ctx.hook(m).intercept { chain ->
            val res = chain.proceed()
            chain.thisObject?.let { resetFloatField(it, refs.qsTransHeightField) }
            res
        }
    }
}

private fun installCcPanelAnimatorHooks(
    ctx: FeatureContext,
    scope: String,
    refs: AnimatorRefs,
    onCcAnimatorSeen: (Any) -> Unit,
) {
    val cls = refs.ccPanelAnimatorCls ?: run {
        HookLog.w(scope, "cc_animator_class_missing cls=$CLS_CC_PANEL_ANIMATOR")
        return
    }

    ctx.hookAllConstructors(cls) { chain ->
        val res = chain.proceed()
        chain.thisObject?.let(onCcAnimatorSeen)
        res
    }

    refs.ccUpdateViewsMethod?.let { m ->
        ctx.hook(m).intercept { chain ->
            val animator = chain.thisObject ?: return@intercept chain.proceed()
            onCcAnimatorSeen(animator)
            val handled = runCatching { applyCcUpdateViews(animator, refs) }
                .onFailure { HookLog.w(scope, "cc_update_views_failed", it) }
                .getOrDefault(false)
            if (handled) null else chain.proceed()
        }
    } ?: HookLog.w(scope, "method_missing target=$CLS_CC_PANEL_ANIMATOR#updateViews")

    refs.ccStartBackAnimMethod?.let { m ->
        ctx.hook(m).intercept { chain ->
            val res = chain.proceed()
            chain.thisObject?.let { resetFloatField(it, refs.ccTransHeightField) }
            res
        }
    }
}

private fun installControlCenterUtilsHooks(
    ctx: FeatureContext,
    scope: String,
    refs: AnimatorRefs,
) {
    val method = refs.ccUtilsUpdateTranslationYMethod ?: return

    ctx.hook(method).intercept { chain ->
        val companion = chain.thisObject ?: return@intercept chain.proceed()
        val views = chain.getArg(0) as? List<*> ?: return@intercept chain.proceed()
        val dragHeight = chain.getArg(1) as? Float ?: return@intercept chain.proceed()

        @Suppress("UNCHECKED_CAST")
        val depthArray = chain.getArg(2) as? Array<Int> ?: return@intercept chain.proceed()

        val handled = runCatching {
            applyDynamicTranslationY(companion, views, dragHeight, depthArray, refs)
        }.onFailure {
            HookLog.w(scope, "cc_update_translation_y_failed", it)
        }.getOrDefault(false)

        if (handled) null else chain.proceed()
    }
}

private fun installSpringAnimationEventHooks(
    ctx: FeatureContext,
    scope: String,
    refs: AnimatorRefs,
) {
    val method = refs.springGetInterpolatorMethod ?: run {
        HookLog.w(scope, "method_missing target=$CLS_SPRING_ANIM_COMPANION#getInterpolatorForIndex")
        return
    }

    ctx.hook(method).intercept { chain ->
        val index = chain.getArg(0) as? Int ?: return@intercept chain.proceed()
        val tableSize = refs.springTableSize().coerceAtLeast(1)
        val lastIndex = tableSize - 1
        if (index in 0..lastIndex) {
            return@intercept chain.proceed()
        }
        chain.proceed(arrayOf(index.coerceIn(0, lastIndex)))
    }
}

private data class RowPrepResult(
    val neededRows: Int,
    val fallbackClamped: Boolean,
)

private fun syncRowStartDelaysAfterInit(animator: Any, refs: AnimatorRefs, scope: String) {
    val maxRows = getMaxRows(animator, refs)
    val rowLen = getRowAnimators(animator, refs)?.size ?: 0
    val neededRows = maxOf(3, maxRows, rowLen)
    val delays = computeRowStartDelays(actualRows = neededRows, neededRows = neededRows)
    setRowStartDelays(animator, refs, delays, neededRows, scope)
}

private fun prepareRowAnimatorsBeforeUpdate(
    animator: Any,
    refs: AnimatorRefs,
    scope: String,
): RowPrepResult {
    val currentMaxRows = getMaxRows(animator, refs)
    val actualRows = computeActualRows(animator, refs)
    val neededRows = maxOf(3, currentMaxRows, actualRows)
    val delays = computeRowStartDelays(actualRows = actualRows, neededRows = neededRows)
    val delayWritten = setRowStartDelays(animator, refs, delays, neededRows, scope)
    val currentRowAnimators = getRowAnimators(animator, refs)

    if (delayWritten) {
        if (currentRowAnimators != null && currentRowAnimators.size < neededRows) {
            resizeRowAnimators(animator, refs, currentRowAnimators, neededRows, copyLimit = currentRowAnimators.size)
        }
        return RowPrepResult(neededRows = neededRows, fallbackClamped = false)
    }

    // Defensive fallback: if ROW_START_DELAY could not be updated, keep mRowAnimators within
    // the readable delay table bounds so stock updateAnimators() cannot throw ArrayIndexOutOfBoundsException.
    val readableDelayLen = runCatching { (refs.qsRowStartDelayField?.get(animator) as? Array<*>)?.size }
        .getOrNull() ?: STOCK_ROW_START_DELAY.size
    val safeMaxLen = readableDelayLen.coerceIn(0, STOCK_ROW_START_DELAY.size)
    if (currentRowAnimators != null && currentRowAnimators.size > safeMaxLen) {
        resizeRowAnimators(animator, refs, currentRowAnimators, safeMaxLen, copyLimit = safeMaxLen)
    }
    return RowPrepResult(neededRows = neededRows, fallbackClamped = true)
}

private fun applyExpandedRowAnimators(
    animator: Any,
    refs: AnimatorRefs,
    prep: RowPrepResult?,
) {
    val rowCount = getIntField(animator, refs.qsNumRowsField)
    val maxRows = getMaxRows(animator, refs)
    val targetRows = maxOf(prep?.neededRows ?: 3, rowCount, maxRows)
    val currentRowAnimators = getRowAnimators(animator, refs) ?: return
    val needResize = currentRowAnimators.size < targetRows
    if (needResize) {
        resizeRowAnimators(animator, refs, currentRowAnimators, targetRows, copyLimit = currentRowAnimators.size)
    }

    val needsRebuild = prep == null || prep.fallbackClamped || rowCount > maxRows || currentRowAnimators.size < rowCount
    if (!needsRebuild) return

    val qsPanel = refs.qsPanelField?.get(animator) ?: return
    val host = refs.qsHostField?.get(animator) ?: return
    val tiles = refs.hostGetTilesMethod?.invoke(host) as? Collection<*> ?: return
    val tileLayout = refs.qsPanelGetTileLayoutMethod?.invoke(qsPanel) ?: return
    val numVisibleTiles = (refs.tileLayoutNumVisibleMethod?.invoke(tileLayout) as? Int) ?: 0
    if (rowCount <= 0 || numVisibleTiles <= 0) return

    val rowAnimators = getRowAnimators(animator, refs) ?: return
    for (pair in rowAnimators) {
        pair[0] = null
        pair[1] = null
    }

    val tileViews = ArrayList<View>(tiles.size)
    val getTileViewMethod = refs.qsPanelGetTileViewMethod ?: return
    for (tile in tiles) {
        if (tile == null) continue
        val tv = getTileViewMethod.invoke(qsPanel, tile) as? View ?: continue
        tileViews.add(tv)
    }

    val colCount = getEffectiveColumnCount(animator, refs)
    val delays = computeRowStartDelays(actualRows = rowCount, neededRows = rowCount)

    @Suppress("UNCHECKED_CAST")
    val allViews = refs.qsAllViewsField?.get(animator) as? MutableList<View>
    val easyEase = refs.qsEasyEaseField?.get(animator) as? Interpolator
    val linearInterpolator = refs.linearInterpolator()

    val builderCtor = refs.touchBuilderCtor ?: return
    val addFloatMethod = refs.touchBuilderAddFloatMethod ?: return
    val setInterpolatorMethod = refs.touchBuilderSetInterpolatorMethod ?: return
    val setStartDelayMethod = refs.touchBuilderSetStartDelayMethod ?: return
    val setEndDelayMethod = refs.touchBuilderSetEndDelayMethod ?: return
    val buildMethod = refs.touchBuilderBuildMethod ?: return

    val alphaValues = floatArrayOf(0.0f, 1.0f)
    val scaleValues = floatArrayOf(0.8f, 1.0f)

    for (r in 0 until rowCount) {
        val alphaBuilder = builderCtor.newInstance()
        val scaleBuilder = builderCtor.newInstance()
        var hasTiles = false
        for (c in 0 until colCount) {
            val idx = r * colCount + c
            if (idx >= numVisibleTiles || idx >= tileViews.size) break
            val tv = tileViews[idx]
            hasTiles = true
            addFloatMethod.invoke(alphaBuilder, tv, "alpha", alphaValues)
            addFloatMethod.invoke(scaleBuilder, tv, "scaleX", scaleValues)
            addFloatMethod.invoke(scaleBuilder, tv, "scaleY", scaleValues)
            if (allViews != null && !allViews.contains(tv)) {
                allViews.add(tv)
            }
        }
        if (!hasTiles) continue
        val startDelay = delays[r]
        if (easyEase != null) {
            setInterpolatorMethod.invoke(scaleBuilder, easyEase)
        }
        setStartDelayMethod.invoke(scaleBuilder, startDelay)
        setEndDelayMethod.invoke(scaleBuilder, STOCK_END_DELAY)
        rowAnimators[r][0] = buildMethod.invoke(scaleBuilder)

        setInterpolatorMethod.invoke(alphaBuilder, linearInterpolator)
        setStartDelayMethod.invoke(alphaBuilder, startDelay)
        setEndDelayMethod.invoke(alphaBuilder, STOCK_END_DELAY)
        rowAnimators[r][1] = buildMethod.invoke(alphaBuilder)
    }
}

private fun computeActualRows(animator: Any, refs: AnimatorRefs): Int {
    val qsPanel = refs.qsPanelField?.get(animator)
        ?: return getIntField(animator, refs.qsNumRowsField).coerceAtLeast(0)
    val tileLayout = refs.qsPanelGetTileLayoutMethod?.invoke(qsPanel)
        ?: return getIntField(animator, refs.qsNumRowsField).coerceAtLeast(0)
    val numVisibleTiles = (refs.tileLayoutNumVisibleMethod?.invoke(tileLayout) as? Int)
        ?: return getIntField(animator, refs.qsNumRowsField).coerceAtLeast(0)
    if (numVisibleTiles <= 0) return 0
    val colCount = getEffectiveColumnCount(animator, refs)
    return (numVisibleTiles + colCount - 1) / colCount
}

private fun getEffectiveColumnCount(animator: Any, refs: AnimatorRefs): Int =
    ((refs.qsGetColumnCountMethod?.invoke(animator) as? Int) ?: 0)
        .let { if (it > 0) it else refs.getTileColumns().coerceAtLeast(1) }

private fun computeRowStartDelays(actualRows: Int, neededRows: Int): Array<Float> {
    val size = neededRows.coerceAtLeast(STOCK_ROW_START_DELAY.size)
    if (size <= STOCK_ROW_START_DELAY.size) {
        return STOCK_ROW_START_DELAY.copyOf()
    }
    if (actualRows <= STOCK_ROW_START_DELAY.size) {
        return Array(size) { r ->
            if (r < STOCK_ROW_START_DELAY.size) STOCK_ROW_START_DELAY[r] else MAX_EXTENDED_START_DELAY
        }
    }
    val activeRows = actualRows.coerceAtLeast(2)
    return Array(size) { r ->
        (0.1f + 0.45f * r / (activeRows - 1)).coerceAtMost(MAX_EXTENDED_START_DELAY)
    }
}

private fun setRowStartDelays(
    animator: Any,
    refs: AnimatorRefs,
    delays: Array<Float>,
    minLen: Int,
    scope: String,
): Boolean {
    val field = refs.qsRowStartDelayField ?: return false
    runCatching {
        field.set(animator, delays)
    }.onFailure {
        HookLog.w(scope, "qs_set_row_start_delay_failed", it)
        return false
    }
    val written = runCatching { field.get(animator) as? Array<*> }.getOrNull()
    return written != null && written.size >= minLen
}

private fun resizeRowAnimators(
    animator: Any,
    refs: AnimatorRefs,
    current: Array<Array<Any?>>,
    targetSize: Int,
    copyLimit: Int,
) {
    val touchAnimatorCls = refs.touchAnimatorCls ?: return

    @Suppress("UNCHECKED_CAST")
    val resized = ReflectArray.newInstance(touchAnimatorCls, targetSize, 2) as Array<Array<Any?>>
    val count = minOf(current.size, targetSize, copyLimit).coerceAtLeast(0)
    for (r in 0 until count) {
        resized[r][0] = current[r][0]
        resized[r][1] = current[r][1]
    }
    refs.qsRowAnimatorsField?.set(animator, resized)
}

private fun driveExtendedRowAnimators(animator: Any, pos: Float, refs: AnimatorRefs) {
    if (!isOnFirstPage(animator, refs)) return
    val rowAnimators = getRowAnimators(animator, refs) ?: return
    val numRows = getIntField(animator, refs.qsNumRowsField)
    val maxRows = getMaxRows(animator, refs)
    val stockDrivenEnd = minOf(rowAnimators.size, maxRows, numRows).coerceAtLeast(0)
    val actualEnd = minOf(rowAnimators.size, numRows).coerceAtLeast(0)
    if (actualEnd <= stockDrivenEnd) return

    val setPositionMethod = refs.touchAnimatorSetPositionMethod ?: return
    for (r in stockDrivenEnd until actualEnd) {
        rowAnimators[r][0]?.let { setPositionMethod.invoke(it, pos) }
        rowAnimators[r][1]?.let { setPositionMethod.invoke(it, pos) }
    }
}

private fun applyQsUpdateViews(animator: Any, refs: AnimatorRefs): Boolean {
    @Suppress("UNCHECKED_CAST")
    val transViews = refs.qsTransViewsField?.get(animator) as? MutableList<View> ?: return false
    val qs = refs.qsField?.get(animator) ?: return false
    val root = refs.invokeQsGetView(qs) ?: return false
    refs.ensureIdsResolved(root)

    val tagId = refs.idTagCcTransLine
    val qsContentId = refs.idQsContent
    val ccHeaderId = refs.idCcHeader
    val quickQsPanelId = refs.idQuickQsPanel
    val brightnessId = refs.idQsBrightnessDialog
    val expandedScrollId = refs.idExpandedQsScrollView
    val quickSettingsId = refs.idQuickSettingsPanel
    if (tagId == 0 || qsContentId == 0 || ccHeaderId == 0 || quickQsPanelId == 0 ||
        brightnessId == 0 || expandedScrollId == 0 || quickSettingsId == 0
    ) {
        return false
    }

    resetQsAnimatorViews(animator, refs, resetAlphaScale = false)
    transViews.clear()
    val qsContent = root.findViewById<View>(qsContentId) ?: return true

    fun addTrans(view: View?, line: Int) {
        if (view == null) return
        view.setTag(tagId, line)
        transViews.add(view)
    }

    addTrans(root.findViewById(ccHeaderId), 0)
    addTrans(qsContent, 0)

    val quickQsPanel = root.findViewById<View>(quickQsPanelId)
    addTrans(quickQsPanel, 1)
    val lineAfterQuick = if (refs.getQuickTileRows() > 1 && quickQsPanel != null) {
        val quickRecords = refs.getTileRecords(quickQsPanel)
        quickRecords?.forEachIndexed { idx, rec ->
            if (idx >= 2) {
                addTrans(refs.recordTileView(rec), 2)
            }
        }
        3
    } else {
        2
    }

    val baseLine = lineAfterQuick + 1
    addTrans(root.findViewById(brightnessId), lineAfterQuick)
    addTrans(root.findViewById(expandedScrollId), baseLine)

    var cols = 0
    var records: List<*>? = null
    val pagedLayout = refs.qsPagedLayoutField?.get(animator)
    if (pagedLayout != null) {
        val pages = refs.pagedPagesField?.get(pagedLayout) as? List<*>
        if (!pages.isNullOrEmpty()) {
            val pageIdx = getPagedCurrentPage(pagedLayout, pages.size, refs)
            val currentPage = pages[pageIdx]
            if (currentPage != null) {
                cols = getIntField(currentPage, refs.tileLayoutColumnsField)
                records = refs.tileLayoutRecordsField?.get(currentPage) as? List<*>
            }
        }
    }
    if (records == null) {
        val qsPanel = root.findViewById(quickSettingsId) ?: refs.qsPanelField?.get(animator)
        if (qsPanel != null) {
            val tileLayout = refs.qsPanelGetTileLayoutMethod?.invoke(qsPanel)
            if (tileLayout != null && cols <= 0) {
                cols = getIntField(tileLayout, refs.tileLayoutColumnsField)
            }
            records = refs.getTileRecords(qsPanel)
        }
    }
    if (cols <= 0) {
        cols = refs.getTileColumns().coerceAtLeast(1)
    }

    var totalRows = 0
    if (records != null) {
        totalRows = (records.size + cols - 1) / cols
        records.forEachIndexed { idx, rec ->
            val row = idx / cols
            if (row >= 1) {
                addTrans(refs.recordTileView(rec), baseLine + row)
            }
        }
    }

    val stockOverFling = if (!refs.isOrientationLandscape() || refs.isTablet()) 11 else 7
    setIntField(animator, refs.qsOverFlingLinesField, maxOf(stockOverFling, baseLine + totalRows))
    getCurrentPageNumber(animator, refs)?.let { setLastPageNumber(animator, it) }
    return true
}

private fun applyCcUpdateViews(animator: Any, refs: AnimatorRefs): Boolean {
    @Suppress("UNCHECKED_CAST")
    val animViews = refs.ccAnimViewsField?.get(animator) as? MutableList<View> ?: return false

    @Suppress("UNCHECKED_CAST")
    val transViews = refs.ccTransViewsField?.get(animator) as? MutableList<View> ?: return false
    val panelView = refs.ccGetPanelViewMethod?.invoke(animator) as? View ?: return false
    refs.ensureIdsResolved(panelView)

    val tagId = refs.idTagCcTransLine
    val brightnessId = refs.idQsBrightnessDialog
    val ccHeaderId = refs.idCcHeader
    val contentScrollerId = refs.idContentScroller
    if (tagId == 0 || brightnessId == 0 || ccHeaderId == 0 || contentScrollerId == 0) {
        return false
    }
    if (refs.ccPanelGetTopPanelMethod?.invoke(panelView) != null) {
        // NebulaOS 2.0+ ControlCenterPanelAnimator#updateViews already populates rows and dynamic allTilesLayout lines.
        return false
    }

    resetCcAnimatorViews(animator, refs)
    animViews.clear()
    transViews.clear()

    val isPortrait = (refs.ccPanelIsPortraitMethod?.invoke(panelView) as? Boolean) ?: true
    val bigTilesLayout = refs.ccPanelGetBigTilesMethod?.invoke(panelView)
    val allTilesLayout = refs.ccPanelGetAllTilesMethod?.invoke(panelView)

    val allRows = if (allTilesLayout != null) {
        (refs.ccTileLayoutGetRowsMethod?.invoke(allTilesLayout) as? Int) ?: 0
    } else {
        0
    }
    val baseOverFling = if (isPortrait || refs.isTablet()) 7 else 5
    setIntField(animator, refs.ccOverFlingLinesField, baseOverFling + allRows)

    fun addTrans(view: View?, line: Int) {
        if (view == null) return
        view.setTag(tagId, line)
        transViews.add(view)
    }

    val brightnessView = panelView.findViewById<View>(brightnessId)
    val ccHeader = panelView.findViewById<View>(ccHeaderId)
    val contentScroller = panelView.findViewById<View>(contentScrollerId)

    brightnessView?.let { animViews.add(it) }
    ccHeader?.let { animViews.add(it) }
    addTrans(ccHeader, 0)
    addTrans(contentScroller, 0)

    val lineAfterBig = if (bigTilesLayout is View) {
        addTrans(bigTilesLayout, 1)
        val bigRecords = refs.tileLayoutRecordsField?.get(bigTilesLayout) as? List<*>
        if (refs.getQuickTileRows() > 1 && bigRecords != null) {
            bigRecords.forEachIndexed { idx, rec ->
                if (idx >= 2) {
                    addTrans(refs.recordTileView(rec), 2)
                }
            }
            3
        } else {
            2
        }
    } else {
        1
    }

    val baseLine = lineAfterBig + 1
    addTrans(brightnessView, lineAfterBig)

    if (allTilesLayout is View) {
        addTrans(allTilesLayout, baseLine)
        val cols = getIntField(allTilesLayout, refs.tileLayoutColumnsField)
            .let { if (it > 0) it else refs.getTileColumns().coerceAtLeast(1) }
        val records = refs.tileLayoutRecordsField?.get(allTilesLayout) as? List<*>
        records?.forEachIndexed { idx, rec ->
            val row = idx / cols
            if (row >= 1) {
                addTrans(refs.recordTileView(rec), baseLine + row)
            }
        }
    }

    return true
}

private fun applyDynamicTranslationY(
    companion: Any,
    views: List<*>,
    dragHeight: Float,
    depthArray: Array<Int>,
    refs: AnimatorRefs,
): Boolean {
    val maxDrag = (refs.ccUtilsGetMaxDragDistanceMethod?.invoke(companion) as? Float) ?: return false
    val dragInterpolator = refs.ccUtilsDragInterpolatorField?.get(null) as? Interpolator ?: return false
    val getLineMethod = refs.ccUtilsGetLineMethod ?: return false
    val updateViewTransYMethod = refs.ccUtilsUpdateViewTransYMethod ?: return false

    if (maxDrag <= 0f) return true

    var maxViewLine = 0
    for (item in views) {
        val view = item as? View ?: continue
        val line = (getLineMethod.invoke(companion, view) as? Int) ?: 0
        if (line > maxViewLine) maxViewLine = line
    }
    val maxLine = maxOf((depthArray.size - 1).coerceAtLeast(0), maxViewLine)

    val ratio = (dragHeight / maxDrag).coerceIn(0f, 1f)
    val baseDrag = dragInterpolator.getInterpolation(ratio) * maxDrag
    val transY = FloatArray(maxLine + 1)
    val stockLen = depthArray.size
    val extendedParentLine = if (stockLen > 0) depthArray[stockLen - 1] else 0

    var acc = 0f
    for (i in 0..maxLine) {
        if (i < stockLen) {
            // Preserve exact stock calculation for built-in lines (integer i / stockLen == 0 -> factor 1).
            acc += 0.15f * baseDrag
            val world = baseDrag + acc
            transY[i] = if (i == 0) {
                world
            } else {
                var rel = world - transY[0]
                val parentLine = depthArray[i]
                if (parentLine in 1 until i) {
                    rel -= transY[parentLine]
                }
                rel
            }
        } else {
            val extraIndex = i - stockLen + 1
            val step = 0.15f * baseDrag / (1f + EXTENDED_STEP_DECAY * extraIndex)
            acc += step
            val world = baseDrag + acc
            var rel = world - transY[0]
            if (extendedParentLine in 1 until i) {
                rel -= transY[extendedParentLine]
            }
            transY[i] = rel
        }
    }

    for (item in views) {
        val view = item as? View ?: continue
        val line = ((getLineMethod.invoke(companion, view) as? Int) ?: 0).coerceIn(0, maxLine)
        updateViewTransYMethod.invoke(companion, view, transY[line], false)
    }
    return true
}

private fun resetQsAnimatorViews(
    animator: Any,
    refs: AnimatorRefs,
    resetAlphaScale: Boolean,
) {
    val transViews = refs.qsTransViewsField?.get(animator) as? List<*>
    transViews?.forEach { item ->
        val view = item as? View ?: return@forEach
        resetViewTranslationAndTag(view, refs)
    }

    val qs = refs.qsField?.get(animator)
    val root = if (qs != null) refs.invokeQsGetView(qs) else null
    if (root != null) refs.ensureIdsResolved(root)
    if (root != null && refs.idQuickQsPanel != 0) {
        val quickQsPanel = root.findViewById<View>(refs.idQuickQsPanel)
        if (quickQsPanel != null) {
            resetPanelTileRecords(quickQsPanel, refs, resetAlphaScale = false)
        }
    }

    val qsPanel = refs.qsPanelField?.get(animator)
    if (qsPanel != null) {
        resetPanelTileRecords(qsPanel, refs, resetAlphaScale)
    }
    val pagedLayout = refs.qsPagedLayoutField?.get(animator)
    if (pagedLayout != null) {
        val pages = refs.pagedPagesField?.get(pagedLayout) as? List<*>
        pages?.forEach { page ->
            if (page != null) {
                resetTileLayoutChildren(page, refs, resetAlphaScale)
            }
        }
    }
}

private fun resetAllQsTileViewStates(animator: Any, refs: AnimatorRefs) {
    val qsPanel = refs.qsPanelField?.get(animator)
    if (qsPanel != null) {
        refs.getTileRecords(qsPanel)?.forEach { rec ->
            resetViewAlphaScale(refs.recordTileView(rec))
        }
    }
    val pagedLayout = refs.qsPagedLayoutField?.get(animator)
    if (pagedLayout != null) {
        val pages = refs.pagedPagesField?.get(pagedLayout) as? List<*>
        pages?.forEach { page ->
            if (page != null) {
                val recs = refs.tileLayoutRecordsField?.get(page) as? List<*>
                recs?.forEach { rec -> resetViewAlphaScale(refs.recordTileView(rec)) }
                if (page is ViewGroup) {
                    for (i in 0 until page.childCount) {
                        resetViewAlphaScale(page.getChildAt(i))
                    }
                }
            }
        }
    }
}

private fun resetCcAnimatorViews(animator: Any, refs: AnimatorRefs) {
    val transViews = refs.ccTransViewsField?.get(animator) as? List<*>
    transViews?.forEach { item ->
        val view = item as? View ?: return@forEach
        resetViewTranslationAndTag(view, refs)
    }

    val panelView = refs.ccGetPanelViewMethod?.invoke(animator) ?: return
    (panelView as? View)?.let { refs.ensureIdsResolved(it) }
    refs.ccPanelGetTopPanelMethod?.invoke(panelView)?.let { top ->
        resetTileLayoutChildren(top, refs, resetAlphaScale = false)
    }
    refs.ccPanelGetBigTilesMethod?.invoke(panelView)?.let { big ->
        resetTileLayoutChildren(big, refs, resetAlphaScale = false)
    }
    refs.ccPanelGetAllTilesMethod?.invoke(panelView)?.let { all ->
        resetTileLayoutChildren(all, refs, resetAlphaScale = false)
    }
}

private fun resetPanelTileRecords(panel: Any, refs: AnimatorRefs, resetAlphaScale: Boolean) {
    refs.getTileRecords(panel)?.forEach { rec ->
        val tv = refs.recordTileView(rec) ?: return@forEach
        resetViewTranslationAndTag(tv, refs)
        if (resetAlphaScale) resetViewAlphaScale(tv)
    }
}

private fun resetTileLayoutChildren(tileLayout: Any, refs: AnimatorRefs, resetAlphaScale: Boolean) {
    val records = refs.tileLayoutRecordsField?.get(tileLayout) as? List<*>
    records?.forEach { rec ->
        val tv = refs.recordTileView(rec) ?: return@forEach
        resetViewTranslationAndTag(tv, refs)
        if (resetAlphaScale) resetViewAlphaScale(tv)
    }
    if (tileLayout is ViewGroup) {
        for (i in 0 until tileLayout.childCount) {
            val child = tileLayout.getChildAt(i) ?: continue
            resetViewTranslationAndTag(child, refs)
            if (resetAlphaScale) resetViewAlphaScale(child)
        }
    }
}

private fun resetViewTranslationAndTag(view: View, refs: AnimatorRefs) {
    val transYProp = refs.ccUtilsTransYPropField?.get(null)
    val cancelMethod = refs.propertyAnimCancelMethod
    if (cancelMethod != null && transYProp != null) {
        runCatching { cancelMethod.invoke(null, view, transYProp) }
    }
    view.translationY = 0f
    if (refs.idTagCcTransLine != 0) {
        view.setTag(refs.idTagCcTransLine, null)
    }
}

private fun resetViewAlphaScale(view: View?) {
    if (view == null) return
    view.alpha = 1f
    view.translationX = 0f
    view.scaleX = 1f
    view.scaleY = 1f
}

private fun shrinkRowAnimatorsToStock(animator: Any, refs: AnimatorRefs, scope: String) {
    runCatching {
        refs.qsRowStartDelayField?.set(animator, STOCK_ROW_START_DELAY.copyOf())
    }.onFailure {
        HookLog.w(scope, "qs_restore_row_start_delay_failed", it)
    }

    val current = getRowAnimators(animator, refs) ?: return
    val stockMaxRows = getMaxRows(animator, refs).coerceAtLeast(1)
    val targetSize = maxOf(STOCK_ROW_START_DELAY.size, stockMaxRows)
    if (current.size == targetSize) return
    runCatching {
        resizeRowAnimators(animator, refs, current, targetSize, copyLimit = stockMaxRows)
    }.onFailure {
        HookLog.w(scope, "qs_shrink_row_animators_failed", it)
    }
}

private fun getCurrentPageNumber(animator: Any, refs: AnimatorRefs): Int? {
    val pagedLayout = refs.qsPagedLayoutField?.get(animator) ?: return null
    val pages = refs.pagedPagesField?.get(pagedLayout) as? List<*> ?: return null
    if (pages.isEmpty()) return null
    return getPagedCurrentPage(pagedLayout, pages.size, refs)
}

private fun getLastPageNumber(animator: Any): Int? =
    synchronized(lastPageNumbers) { lastPageNumbers[animator] }

private fun setLastPageNumber(animator: Any, page: Int) {
    synchronized(lastPageNumbers) { lastPageNumbers[animator] = page }
}

private fun clearLastPageNumber(animator: Any) {
    synchronized(lastPageNumbers) { lastPageNumbers.remove(animator) }
}

private fun getPagedCurrentPage(pagedLayout: Any, pageCount: Int, refs: AnimatorRefs): Int {
    if (pageCount <= 1) return 0
    val idx = (refs.pagedGetCurrentPageMethod?.invoke(pagedLayout) as? Int) ?: 0
    return idx.coerceIn(0, pageCount - 1)
}

private fun getMaxRows(animator: Any, refs: AnimatorRefs): Int =
    ((refs.qsGetMaxRowsMethod?.invoke(animator) as? Int) ?: 3).coerceAtLeast(1)

@Suppress("UNCHECKED_CAST")
private fun getRowAnimators(animator: Any, refs: AnimatorRefs): Array<Array<Any?>>? =
    refs.qsRowAnimatorsField?.get(animator) as? Array<Array<Any?>>

private fun getIntField(instance: Any, field: Field?): Int =
    runCatching { field?.getInt(instance) ?: 0 }.getOrDefault(0)

private fun setIntField(instance: Any, field: Field?, value: Int) {
    if (field == null) return
    runCatching { field.setInt(instance, value) }
}

private fun resetFloatField(instance: Any, field: Field?) {
    if (field == null) return
    runCatching { field.setFloat(instance, 0f) }
}

private fun isOnFirstPage(animator: Any, refs: AnimatorRefs): Boolean =
    runCatching { refs.qsOnFirstPageField?.getBoolean(animator) ?: true }.getOrDefault(true)

private fun runOnMainThread(scope: String, actionName: String, block: () -> Unit) {
    val wrapped = {
        runCatching(block).onFailure { HookLog.w(scope, "${actionName}_failed", it) }
        Unit
    }
    if (Looper.myLooper() == Looper.getMainLooper()) {
        wrapped()
    } else {
        Handler(Looper.getMainLooper()).post(wrapped)
    }
}

private fun refsFor(cl: ClassLoader, scope: String): AnimatorRefs =
    synchronized(refsCache) {
        refsCache.getOrPut(cl) { AnimatorRefs(cl, scope) }
    }

private class AnimatorRefs(cl: ClassLoader, scope: String) {
    val mfvQsAnimatorCls = HookHelpers.clazz(cl, CLS_MFV_QS_ANIMATOR)
    val ccPanelAnimatorCls = HookHelpers.clazz(cl, CLS_CC_PANEL_ANIMATOR)
    private val ccUtilsCls = HookHelpers.clazz(cl, CLS_CC_UTILS)
    private val ccUtilsCompanionCls = HookHelpers.clazz(cl, CLS_CC_UTILS_COMPANION)
    private val springAnimCls = HookHelpers.clazz(cl, CLS_SPRING_ANIM_EVENT)
    private val springAnimCompanionCls = HookHelpers.clazz(cl, CLS_SPRING_ANIM_COMPANION)
    val touchAnimatorCls = HookHelpers.clazz(cl, CLS_TOUCH_ANIMATOR)
    private val touchBuilderCls = HookHelpers.clazz(cl, CLS_TOUCH_ANIMATOR_BUILDER)
    private val propertyAnimatorCls = HookHelpers.clazz(cl, CLS_PROPERTY_ANIMATOR)
    private val animatablePropertyCls = HookHelpers.clazz(cl, CLS_ANIMATABLE_PROPERTY)
    private val qsPanelCls = HookHelpers.clazz(cl, "com.zte.mifavor.qs.MfvQSPanel")
    private val pagedTileLayoutCls = HookHelpers.clazz(cl, "com.zte.mifavor.qs.MfvPagedTileLayout")
    private val tileLayoutCls = HookHelpers.clazz(cl, "com.zte.mifavor.qs.MfvTileLayout")
    private val tileRecordCls = HookHelpers.clazz(cl, $$"com.zte.mifavor.qs.MfvQSPanel$TileRecord")
    private val qsHostCls = HookHelpers.clazz(cl, "com.android.systemui.qs.QSHost")
    private val qsTileCls = HookHelpers.clazz(cl, "com.android.systemui.plugins.qs.QSTile")
    private val qsTileLayoutIntfCls = HookHelpers.clazz(cl, $$"com.zte.mifavor.qs.MfvQSPanel$QSTileLayout")
    private val qsFragmentBaseCls = HookHelpers.clazz(cl, "com.android.systemui.plugins.qs.FragmentBase")
    private val qsIntfCls = HookHelpers.clazz(cl, "com.android.systemui.plugins.qs.QS")
    private val ccPanelViewCls = HookHelpers.clazz(cl, "com.zte.controlcenter.view.ControlCenterPanelView")
    private val ccTileLayoutCls = HookHelpers.clazz(cl, "com.zte.controlcenter.view.ControlCenterTileLayout")
    private val qsDimenUtilsCls = HookHelpers.clazz(cl, CLS_QS_DIMEN_UTILS)
    private val qsDimenUtilsCompanionCls = HookHelpers.clazz(cl, $$"$$CLS_QS_DIMEN_UTILS$Companion")
    private val systemuiUtilsCls = HookHelpers.clazz(cl, CLS_SYSTEMUI_UTILS)
    private val flavorUtilsCls = HookHelpers.clazz(cl, CLS_FLAVOR_UTILS)
    private val flavorUtilsCompanionCls = HookHelpers.clazz(cl, $$"$$CLS_FLAVOR_UTILS$Companion")
    private val interpolatorsCls = HookHelpers.clazz(cl, CLS_INTERPOLATORS)
    private val scopeName = scope

    // MfvQSAnimator members
    val qsField = findField(mfvQsAnimatorCls, "mQs")
    val qsPanelField = findField(mfvQsAnimatorCls, "mQsPanel")
    val qsPagedLayoutField = findField(mfvQsAnimatorCls, "mPagedLayout")
    val qsHostField = findField(mfvQsAnimatorCls, "mHost")
    val qsRowAnimatorsField = findField(mfvQsAnimatorCls, "mRowAnimators")
    val qsRowStartDelayField = findField(mfvQsAnimatorCls, "ROW_START_DELAY")
    val qsEasyEaseField = findField(mfvQsAnimatorCls, "EASY_EASE")
    val qsAllViewsField = findField(mfvQsAnimatorCls, "mAllViews")
    val qsNumRowsField = findField(mfvQsAnimatorCls, "mNumRows")
    val qsOnFirstPageField = findField(mfvQsAnimatorCls, "mOnFirstPage")
    val qsTransViewsField = findField(mfvQsAnimatorCls, "mTransViews")
    val qsTransHeightField = findField(mfvQsAnimatorCls, "transHeight")
    val qsOverFlingLinesField = findField(mfvQsAnimatorCls, "overFlingLines")

    val qsGetMaxRowsMethod = findMethod(mfvQsAnimatorCls, "getMAX_ROWS")
    val qsGetColumnCountMethod = findMethod(mfvQsAnimatorCls, "getMColumnCount")
    val qsUpdateAnimatorsMethod = findMethod(mfvQsAnimatorCls, "updateAnimators")
    val qsSetPositionMethod = findMethod(mfvQsAnimatorCls, "setPosition", java.lang.Float.TYPE)
    val qsSetCurrentPositionMethod = findMethod(mfvQsAnimatorCls, "setCurrentPosition")
    val qsUpdateViewsMethod = findMethod(mfvQsAnimatorCls, "updateViews")
    val qsOnPageChangedMethod = findMethod(mfvQsAnimatorCls, "onPageChanged", java.lang.Boolean.TYPE)
    val qsStartBackAnimMethod = findMethod(mfvQsAnimatorCls, "startBackAnimOnUp")

    // ControlCenterPanelAnimator members (getPanelView() lives on ControlCenterPanelAnimatorBase)
    val ccAnimViewsField = findField(ccPanelAnimatorCls, "animViews")
    val ccTransViewsField = findField(ccPanelAnimatorCls, "mTransViews")
    val ccTransHeightField = findField(ccPanelAnimatorCls, "transHeight")
    val ccOverFlingLinesField = findField(ccPanelAnimatorCls, "overFlingLines")
    val ccGetPanelViewMethod = findMethod(ccPanelAnimatorCls, "getPanelView")
    val ccUpdateViewsMethod = findMethod(ccPanelAnimatorCls, "updateViews")
    val ccStartBackAnimMethod = findMethod(ccPanelAnimatorCls, "startBackAnimOnUp")

    // ControlCenterPanelView & ControlCenterTileLayout members
    val ccPanelIsPortraitMethod = findMethod(ccPanelViewCls, "isPortrait")
    val ccPanelGetTopPanelMethod = findMethod(ccPanelViewCls, "getTopPanel")
    val ccPanelGetBigTilesMethod = findMethod(ccPanelViewCls, "getBigTilesLayout")
    val ccPanelGetAllTilesMethod = findMethod(ccPanelViewCls, "getAllTilesLayout")
    val ccTileLayoutGetRowsMethod = findMethod(ccTileLayoutCls, "getRows")

    // MfvQSPanel / MfvPagedTileLayout / MfvTileLayout / TileRecord / QS / Host members
    val qsGetViewMethod = findMethod(qsFragmentBaseCls, "getView") ?: findMethod(qsIntfCls, "getView")
    val qsPanelGetTileRecordsMethod = findMethod(qsPanelCls, "getTileRecords")
    val qsPanelGetTileLayoutMethod = findMethod(qsPanelCls, "getTileLayout")
    val qsPanelGetTileViewMethod = qsTileCls?.let { findMethod(qsPanelCls, "getTileView", it) }
    val hostGetTilesMethod = findMethod(qsHostCls, "getTiles")
    val tileLayoutNumVisibleMethod = findMethod(qsTileLayoutIntfCls, "getNumVisibleTiles")
    val pagedPagesField = findField(pagedTileLayoutCls, "mPages")
    val pagedGetCurrentPageMethod = findMethod(pagedTileLayoutCls, "getCurrentPageNumber")
    val tileLayoutColumnsField = findField(tileLayoutCls, "mColumns")
    val tileLayoutRecordsField = findField(tileLayoutCls, "mRecords")
    val tileRecordTileViewField = findField(tileRecordCls, "tileView")

    // TouchAnimator & TouchAnimator.Builder members
    val touchAnimatorSetPositionMethod = findMethod(touchAnimatorCls, "setPosition", java.lang.Float.TYPE)
    val touchBuilderCtor: Constructor<*>? = runCatching {
        touchBuilderCls?.getDeclaredConstructor()?.apply { isAccessible = true }
    }.getOrNull()
    val touchBuilderAddFloatMethod = findMethod(
        touchBuilderCls,
        "addFloat",
        Any::class.java,
        String::class.java,
        FloatArray::class.java,
    )
    val touchBuilderSetInterpolatorMethod = findMethod(touchBuilderCls, "setInterpolator", Interpolator::class.java)
    val touchBuilderSetStartDelayMethod = findMethod(touchBuilderCls, "setStartDelay", java.lang.Float.TYPE)
    val touchBuilderSetEndDelayMethod = findMethod(touchBuilderCls, "setEndDelay", java.lang.Float.TYPE)
    val touchBuilderBuildMethod = findMethod(touchBuilderCls, "build")

    // ControlCenterUtils & PropertyAnimator & SpringAnimationEvent members
    val ccUtilsTransYPropField = findField(ccUtilsCls, "TRANSLATION_Y")
    val ccUtilsDragInterpolatorField = findField(ccUtilsCls, "customDragInterpolator")
    val ccUtilsUpdateTranslationYMethod = findMethod(
        ccUtilsCompanionCls,
        "updateLegacyTranslationY",
        List::class.java,
        java.lang.Float.TYPE,
        Array<Int>::class.java,
    ) ?: findMethod(
        ccUtilsCompanionCls,
        "updateTranslationY",
        List::class.java,
        java.lang.Float.TYPE,
        Array<Int>::class.java,
    )
    val ccUtilsGetMaxDragDistanceMethod = findMethod(ccUtilsCompanionCls, "getMaxDragDistance")
    val ccUtilsGetLineMethod = findMethod(ccUtilsCompanionCls, "getLine", View::class.java)
    val ccUtilsUpdateViewTransYMethod = findMethod(
        ccUtilsCompanionCls,
        "updateLegacyViewTranslationY",
        View::class.java,
        java.lang.Float.TYPE,
        java.lang.Boolean.TYPE,
    ) ?: findMethod(
        ccUtilsCompanionCls,
        "updateViewTranslationY",
        View::class.java,
        java.lang.Float.TYPE,
        java.lang.Boolean.TYPE,
    )
    val propertyAnimCancelMethod = animatablePropertyCls?.let {
        findMethod(propertyAnimatorCls, "cancelAnimation", View::class.java, it)
    }

    private val springTableField = findField(springAnimCls, "NOTIFICATION_SPRING_TABLE")
    val springGetInterpolatorMethod = findMethod(springAnimCompanionCls, "getInterpolatorForIndex", Integer.TYPE)

    // SystemUI utility helpers
    private val qsDimenCompanionField = findField(qsDimenUtilsCls, "Companion")
    private val qsDimenGetQuickTileRowsMethod = findMethod(qsDimenUtilsCompanionCls, "getQuickTileRows")
    private val qsDimenGetTileColumnsMethod = findMethod(qsDimenUtilsCompanionCls, "getTileColumns")
    private val systemuiIsLandscapeMethod = findMethod(systemuiUtilsCls, "isOrientationLandscape")
    private val flavorCompanionField = findField(flavorUtilsCls, "Companion")
    private val flavorIsTabletMethod = findMethod(flavorUtilsCompanionCls, "isTablet")
    private val linearInterpolatorField = findField(interpolatorsCls, "LINEAR")

    // R.id values resolved via Resources#getIdentifier because R$id is stripped by R8.
    @Volatile
    private var idsResolved = false

    @Volatile
    var idTagCcTransLine = 0
        private set

    @Volatile
    var idQsContent = 0
        private set

    @Volatile
    var idCcHeader = 0
        private set

    @Volatile
    var idQuickQsPanel = 0
        private set

    @Volatile
    var idQsBrightnessDialog = 0
        private set

    @Volatile
    var idExpandedQsScrollView = 0
        private set

    @Volatile
    var idQuickSettingsPanel = 0
        private set

    @Volatile
    var idContentScroller = 0
        private set

    @Synchronized
    fun ensureIdsResolved(view: View) {
        if (idsResolved) return
        val res = view.resources ?: return
        val pkg = view.context?.packageName?.takeIf { it.isNotEmpty() } ?: PKG_SYSTEMUI
        idTagCcTransLine = resolveId(res, "tag_cc_trans_line", pkg)
        idQsContent = resolveId(res, "qs_content", pkg)
        idCcHeader = resolveId(res, "cc_header", pkg)
        idQuickQsPanel = resolveId(res, "quick_qs_panel", pkg)
        idQsBrightnessDialog = resolveId(res, "qs_brightness_dialog", pkg)
        idExpandedQsScrollView = resolveId(res, "expanded_qs_scroll_view", pkg)
        idQuickSettingsPanel = resolveId(res, "quick_settings_panel", pkg)
        idContentScroller = resolveId(res, "content_scroller", pkg)
        idsResolved = true
    }

    fun invokeQsGetView(qs: Any): View? {
        val m = qsGetViewMethod ?: findMethod(qs.javaClass, "getView") ?: return null
        return runCatching { m.invoke(qs) as? View }.getOrNull()
    }

    fun getTileRecords(qsPanel: Any): List<*>? =
        runCatching { qsPanelGetTileRecordsMethod?.invoke(qsPanel) as? List<*> }.getOrNull()

    fun recordTileView(record: Any?): View? =
        if (record == null) null else runCatching { tileRecordTileViewField?.get(record) as? View }.getOrNull()

    fun getQuickTileRows(): Int =
        runCatching {
            val comp = qsDimenCompanionField?.get(null) ?: return@runCatching 1
            (qsDimenGetQuickTileRowsMethod?.invoke(comp) as? Int) ?: 1
        }.getOrDefault(1)

    fun getTileColumns(): Int =
        runCatching {
            val comp = qsDimenCompanionField?.get(null) ?: return@runCatching 4
            (qsDimenGetTileColumnsMethod?.invoke(comp) as? Int) ?: 4
        }.getOrDefault(4)

    fun isOrientationLandscape(): Boolean =
        runCatching { (systemuiIsLandscapeMethod?.invoke(null) as? Boolean) ?: false }.getOrDefault(false)

    fun isTablet(): Boolean =
        runCatching {
            val comp = flavorCompanionField?.get(null) ?: return@runCatching false
            (flavorIsTabletMethod?.invoke(comp) as? Boolean) ?: false
        }.getOrDefault(false)

    fun linearInterpolator(): Interpolator =
        runCatching { linearInterpolatorField?.get(null) as? Interpolator }.getOrNull() ?: LinearInterpolator()

    fun springTableSize(): Int =
        runCatching { (springTableField?.get(null) as? List<*>)?.size ?: 9 }.getOrDefault(9)

    private fun findField(cls: Class<*>?, name: String): Field? {
        var c = cls
        while (c != null) {
            runCatching { return c.getDeclaredField(name).apply { isAccessible = true } }
            c = c.superclass
        }
        return null
    }

    private fun findMethod(cls: Class<*>?, name: String, vararg params: Class<*>): Method? {
        var c = cls
        while (c != null) {
            runCatching { return c.getDeclaredMethod(name, *params).apply { isAccessible = true } }
            c = c.superclass
        }
        return null
    }

    @SuppressLint("DiscouragedApi")
    private fun resolveId(res: Resources, name: String, pkg: String): Int {
        var resolved = res.getIdentifier(name, "id", pkg)
        if (resolved == 0 && pkg != PKG_SYSTEMUI) {
            resolved = res.getIdentifier(name, "id", PKG_SYSTEMUI)
        }
        if (resolved == 0) {
            HookLog.w(scopeName, "r_id_miss name=$name")
        }
        return resolved
    }
}
