package u9521.mioBox.hook.components.systemui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.ext.hookAllConstructors
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.ReadOnlySignal
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Customizes Quick Settings rows/columns and editor columns with bidirectional live hot-reload.
 *
 * Keeps wide-tile layouts untouched, clamps non-wide rows to tile count, and coordinates
 * scroll and animator adjustments via [installQsScrollHooks] and [installQsAnimatorHooks].
 */
object QsCustomLayout : FeaturePlugin<QsCustomLayout.Config> {
    data class Config(
        val enabled: Boolean,
        val rowsPortrait: Int,
        val rowsLandscape: Int,
        val columnsPortrait: Int,
        val columnsLandscape: Int,
        val columnsEditorPortrait: Int,
        val columnsEditorLandscape: Int,
    )

    override val id: String = "QsCustomLayout"

    override val configSpec: ConfigSpec<Config> = object : ConfigSpec<Config> {
        override fun project(snapshot: ConfigSnapshot): Config = Config(
            enabled = snapshot[Keys.SystemUI.qsCustomSwitch],
            rowsPortrait = snapshot[Keys.SystemUI.qsCustomRows],
            rowsLandscape = snapshot[Keys.SystemUI.qsCustomRowsLandscape],
            columnsPortrait = snapshot[Keys.SystemUI.qsCustomColumns],
            columnsLandscape = snapshot[Keys.SystemUI.qsCustomColumnsLandscape],
            columnsEditorPortrait = snapshot[Keys.SystemUI.qsCustomColumnsEditor],
            columnsEditorLandscape = snapshot[Keys.SystemUI.qsCustomColumnsLandscapeOriginal],
        )

        override fun needsRemount(oldConfig: Config, newConfig: Config): Boolean = false
    }

    override fun isEnabled(config: Config): Boolean = config.enabled

    private const val CLS_QS_DIMEN_COMPANION = $$"com.zte.utils.QsDimenUtils$Companion"
    private const val CLS_QS_CUSTOMIZER_MODULE = "com.zte.feature.qs.layout.QsCustomizerModule"
    private const val CLS_MFV_TILE_LAYOUT_ADAPT = "com.zte.adapt.mifavor.qs.MfvTileLayoutAdapt"
    private const val CLS_TILE_LAYOUT_TYPE = "com.zte.mifavor.qs.TileLayoutType"
    private const val CLS_MFV_TILE_LAYOUT = "com.zte.mifavor.qs.MfvTileLayout"
    private const val CLS_MFV_PAGED_TILE_LAYOUT = "com.zte.mifavor.qs.MfvPagedTileLayout"
    private const val CLS_MFV_QS_PANEL = "com.zte.mifavor.qs.MfvQSPanel"
    private const val CLS_MFV_QUICK_QS_PANEL = "com.zte.mifavor.qs.MfvQuickQSPanel"
    private const val CLS_MFV_QS_CONTAINER_IMPL = "com.zte.mifavor.qs.MfvQSContainerImpl"
    private const val CLS_MFV_QS_FRAGMENT = "com.zte.mifavor.qs.MfvQSFragment"
    private const val CLS_CC_PANEL_VIEW = "com.zte.controlcenter.view.ControlCenterPanelView"
    private const val CLS_CC_PANEL_VIEW_CONTROLLER = "com.zte.controlcenter.view.ControlCenterPanelViewController"
    private const val CLS_CC_TILE_LAYOUT = "com.zte.controlcenter.view.ControlCenterTileLayout"
    private const val CLS_CC_CUSTOMIZER_CONTROLLER = "com.zte.controlcenter.CCCustomizerController"
    private const val CLS_CONTROL_PANEL_CONTENT_VIEW = "com.zte.controlcenter.ControlPanelContentView"
    private const val CLS_QS_CUSTOMIZER = "com.android.systemui.qs.customize.QSCustomizer"
    private const val CLS_TILE_ADAPTER = "com.android.systemui.qs.customize.TileAdapter"
    private const val CLS_VIEW_PAGER = "androidx.viewpager.widget.ViewPager"
    private const val CLS_RECYCLER_VIEW = "androidx.recyclerview.widget.RecyclerView"
    private const val CLS_RV_ADAPTER = $$"androidx.recyclerview.widget.RecyclerView$Adapter"
    private const val CLS_GRID_LAYOUT_MANAGER = "androidx.recyclerview.widget.GridLayoutManager"
    private const val CLS_SPAN_SIZE_LOOKUP = $$"androidx.recyclerview.widget.GridLayoutManager$SpanSizeLookup"

    private val SCAN_TARGET_CLASSES = setOf(
        CLS_MFV_QS_CONTAINER_IMPL,
        CLS_MFV_QS_PANEL,
        CLS_MFV_PAGED_TILE_LAYOUT,
        CLS_CC_PANEL_VIEW,
        CLS_QS_CUSTOMIZER,
        CLS_CONTROL_PANEL_CONTENT_VIEW,
    )

    private const val MAX_FOLLOWUP_FRAME_HOPS = 2
    private const val FOLLOWUP_FALLBACK_DELAY_MS = 32L

    private val REFRESH_TOKEN = Any()
    private val FOLLOWUP_TOKEN = Any()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val generation = AtomicInteger(0)
    private val stateLock = Any()
    private val followUpLock = Any()
    private val trackLock = Any()
    private val refsCache = WeakHashMap<ClassLoader, LayoutRefs>()

    private var mainChoreographer: Choreographer? = null
    private var pendingFollowUpCallback: Choreographer.FrameCallback? = null

    private val trackedFragments = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    private val trackedContainers = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    private val trackedQsPanels = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    private val trackedPagedLayouts = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    private val trackedQsAnimators = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    private val trackedCcPanels = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    private val trackedCcAnimators = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    private val trackedCustomizers = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    private val trackedTileAdapters = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    private val trackedCustomizerControllers = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())

    @Volatile
    private var latestConfig: Config? = null

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<Config>) {
        val cl = ctx.classLoader
        val refs = refsFor(cl)
        var mountDisposed = false
        val mountGen = synchronized(stateLock) {
            latestConfig = config.value
            generation.incrementAndGet()
        }

        // Registered before hooks so EffectScope LIFO unhooks everything before restoring stock state.
        ctx.onDispose {
            synchronized(stateLock) {
                mountDisposed = true
                latestConfig = null
                val restoreGen = generation.incrementAndGet()
                scheduleRefresh(cl, refs, restoreGen, isRestore = true)
            }
        }

        installLayoutHooks(ctx, cl, refs)
        installTrackingHooks(ctx, cl, refs)
        installQsScrollHooks(ctx, id)
        installQsAnimatorHooks(
            ctx = ctx,
            scope = id,
            onQsAnimatorSeen = { animator -> trackQsAnimator(animator, refs) },
            onCcAnimatorSeen = { animator -> trackCcAnimator(animator) },
        )

        scheduleRefresh(cl, refs, mountGen, isRestore = false)

        val subscription = config.observe { next ->
            synchronized(stateLock) {
                if (mountDisposed) return@observe
                latestConfig = next
                val updateGen = generation.incrementAndGet()
                scheduleRefresh(cl, refs, updateGen, isRestore = false)
            }
        }
        ctx.onDispose {
            synchronized(stateLock) {
                mountDisposed = true
                latestConfig = null
            }
            subscription.dispose()
        }
    }

    private fun installLayoutHooks(ctx: FeatureContext, cl: ClassLoader, refs: LayoutRefs) {
        HookHelpers.method(cl, CLS_QS_DIMEN_COMPANION, "getTileColumns")?.let { m ->
            ctx.hook(m).intercept { chain ->
                val cfg = latestConfig ?: return@intercept chain.proceed()
                if (orientationOf(cl) == Configuration.ORIENTATION_PORTRAIT) {
                    cfg.columnsPortrait.coerceAtLeast(1)
                } else {
                    cfg.columnsLandscape.coerceAtLeast(1)
                }
            }
        } ?: HookLog.w(id, "method_missing target=$CLS_QS_DIMEN_COMPANION#getTileColumns")

        HookHelpers.method(cl, CLS_QS_DIMEN_COMPANION, "getMaxQsPanelRowCount")?.let { m ->
            ctx.hook(m).intercept { chain ->
                val cfg = latestConfig ?: return@intercept chain.proceed()
                if (orientationOf(cl) == Configuration.ORIENTATION_PORTRAIT) {
                    cfg.rowsPortrait.coerceAtLeast(1)
                } else {
                    cfg.rowsLandscape.coerceAtLeast(1)
                }
            }
        } ?: HookLog.w(id, "method_missing target=$CLS_QS_DIMEN_COMPANION#getMaxQsPanelRowCount")

        HookHelpers.method(cl, CLS_QS_CUSTOMIZER_MODULE, "getColumns")?.let { m ->
            ctx.hook(m).intercept { chain ->
                val cfg = latestConfig ?: return@intercept chain.proceed()
                val customizerView = chain.thisObject?.let { refs.customizerModuleViewField?.get(it) } as? View
                val orientation = customizerView?.context?.resources?.configuration?.orientation ?: orientationOf(cl)
                if (orientation == Configuration.ORIENTATION_PORTRAIT) {
                    cfg.columnsEditorPortrait.coerceAtLeast(1)
                } else {
                    cfg.columnsEditorLandscape.coerceAtLeast(1)
                }
            }
        } ?: HookLog.w(id, "method_missing target=$CLS_QS_CUSTOMIZER_MODULE#getColumns")

        val adaptCls = HookHelpers.clazz(cl, CLS_MFV_TILE_LAYOUT_ADAPT)
        if (adaptCls != null) {
            HookHelpers.method(cl, adaptCls.name, "getTileColumns", Integer.TYPE)?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val cfg = latestConfig ?: return@intercept chain.proceed()
                    val adapt = chain.thisObject ?: return@intercept chain.proceed()
                    if (refs.isAdaptWide(adapt)) {
                        return@intercept chain.proceed()
                    }
                    val orientation = refs.orientationOfAdapt(adapt) ?: orientationOf(cl)
                    if (orientation == Configuration.ORIENTATION_PORTRAIT) {
                        cfg.columnsPortrait.coerceAtLeast(1)
                    } else {
                        cfg.columnsLandscape.coerceAtLeast(1)
                    }
                }
            } ?: HookLog.w(id, "method_missing target=$CLS_MFV_TILE_LAYOUT_ADAPT#getTileColumns")

            HookHelpers.method(cl, adaptCls.name, "getRows", Integer.TYPE)?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val cfg = latestConfig ?: return@intercept chain.proceed()
                    val adapt = chain.thisObject ?: return@intercept chain.proceed()
                    if (refs.isAdaptWide(adapt)) {
                        return@intercept chain.proceed()
                    }
                    val orientation = refs.orientationOfAdapt(adapt) ?: orientationOf(cl)
                    if (orientation == Configuration.ORIENTATION_PORTRAIT) {
                        cfg.rowsPortrait.coerceAtLeast(1)
                    } else {
                        cfg.rowsLandscape.coerceAtLeast(1)
                    }
                }
            } ?: HookLog.w(id, "method_missing target=$CLS_MFV_TILE_LAYOUT_ADAPT#getRows")
        } else {
            HookLog.w(id, "class_missing name=$CLS_MFV_TILE_LAYOUT_ADAPT")
        }

        val tileLayoutCls = HookHelpers.clazz(cl, CLS_MFV_TILE_LAYOUT)
        if (tileLayoutCls != null) {
            HookHelpers.method(cl, tileLayoutCls.name, "updateMaxRows", Integer.TYPE, Integer.TYPE)?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val tileLayout = chain.thisObject ?: return@intercept chain.proceed()
                    val cfg = latestConfig ?: return@intercept chain.proceed()
                    if (refs.isTileLayoutWide(tileLayout)) {
                        return@intercept chain.proceed()
                    }
                    val vg = tileLayout as? ViewGroup ?: return@intercept chain.proceed()
                    val rowsField = refs.tileLayoutRowsField ?: return@intercept chain.proceed()
                    val colsField = refs.tileLayoutColumnsField ?: return@intercept chain.proceed()

                    val oldRows = rowsField.getInt(tileLayout)
                    val colsBefore = colsField.getInt(tileLayout)
                    val numTiles = chain.getArg(1) as? Int
                    if (colsBefore <= 0) {
                        val newRows = if (numTiles != null && numTiles <= 0) 0 else oldRows
                        if (newRows != oldRows) {
                            rowsField.setInt(tileLayout, newRows)
                        }
                        return@intercept oldRows != newRows
                    }

                    val stockChanged = chain.proceed() as? Boolean ?: false
                    val cols = colsField.getInt(tileLayout)
                    if (numTiles == null) return@intercept stockChanged

                    val orientation = vg.context.resources.configuration.orientation
                    val configuredRows = if (orientation == Configuration.ORIENTATION_PORTRAIT) {
                        cfg.rowsPortrait
                    } else {
                        cfg.rowsLandscape
                    }.coerceAtLeast(1)

                    var newRows = configuredRows
                    if (cols > 0) {
                        val maxPossibleRows = if (numTiles <= 0) 0 else (numTiles + cols - 1) / cols
                        if (newRows > maxPossibleRows) {
                            newRows = maxPossibleRows
                        }
                    }
                    rowsField.setInt(tileLayout, newRows)
                    oldRows != newRows
                }
            } ?: HookLog.w(id, "method_missing target=$CLS_MFV_TILE_LAYOUT#updateMaxRows")

            HookHelpers.method(cl, tileLayoutCls.name, "updateResources")?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val tileLayout = chain.thisObject ?: return@intercept chain.proceed()
                    if (latestConfig == null || refs.isTileLayoutWide(tileLayout)) {
                        return@intercept chain.proceed()
                    }
                    val maxAllowedField = refs.tileLayoutMaxAllowedRowsField
                    val oldMaxAllowed = maxAllowedField?.getInt(tileLayout)
                    val changed = chain.proceed() as? Boolean ?: false
                    val newMaxAllowed = maxAllowedField?.getInt(tileLayout)
                    if (!changed && oldMaxAllowed != null && newMaxAllowed != null && oldMaxAllowed != newMaxAllowed) {
                        (tileLayout as? View)?.requestLayout()
                        return@intercept true
                    }
                    changed
                }
            } ?: HookLog.w(id, "method_missing target=$CLS_MFV_TILE_LAYOUT#updateResources")
        } else {
            HookLog.w(id, "class_missing name=$CLS_MFV_TILE_LAYOUT")
        }

        HookHelpers.method(cl, CLS_CC_TILE_LAYOUT, "onUpdateColumns")?.let { m ->
            ctx.hook(m).intercept { chain ->
                val tileLayout = chain.thisObject ?: return@intercept chain.proceed()
                if (latestConfig == null || refs.isTileLayoutWide(tileLayout)) {
                    return@intercept chain.proceed()
                }
                // Prevent ControlCenterTileLayout#onUpdateColumns from hardcoding mColumns = 4 on allTilesLayout.
                null
            }
        } ?: HookLog.w(id, "method_missing target=$CLS_CC_TILE_LAYOUT#onUpdateColumns")
    }

    private fun installTrackingHooks(ctx: FeatureContext, cl: ClassLoader, refs: LayoutRefs) {
        refs.containerCls?.let { cls ->
            listOf("onFinishInflate", "updateResources").forEach { name ->
                HookHelpers.method(cl, cls.name, name)?.let { m ->
                    ctx.hook(m).intercept { chain ->
                        val res = chain.proceed()
                        chain.thisObject?.let { trackContainer(it, refs) }
                        res
                    }
                }
            }
        }

        refs.qsPanelCls?.let { cls ->
            listOf("onFinishInflate", "updateResources").forEach { name ->
                HookHelpers.method(cl, cls.name, name)?.let { m ->
                    ctx.hook(m).intercept { chain ->
                        val res = chain.proceed()
                        chain.thisObject?.let { trackQsPanel(it, refs) }
                        res
                    }
                }
            }
            HookHelpers.methodsNamed(cl, cls.name, "setHost").forEach { m ->
                ctx.hook(m).intercept { chain ->
                    val res = chain.proceed()
                    chain.thisObject?.let { trackQsPanel(it, refs) }
                    res
                }
            }
        }

        refs.pagedCls?.let { cls ->
            listOf("onFinishInflate", "updateResources").forEach { name ->
                HookHelpers.method(cl, cls.name, name)?.let { m ->
                    ctx.hook(m).intercept { chain ->
                        val res = chain.proceed()
                        chain.thisObject?.let { trackPagedLayout(it, refs) }
                        res
                    }
                }
            }
            HookHelpers.methodsNamed(cl, cls.name, "setPageListener").forEach { m ->
                ctx.hook(m).intercept { chain ->
                    val res = chain.proceed()
                    chain.thisObject?.let { trackPagedLayout(it, refs) }
                    res
                }
            }
        }

        refs.fragmentCls?.let { cls ->
            HookHelpers.method(cl, cls.name, "onViewCreated", View::class.java, Bundle::class.java)?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val res = chain.proceed()
                    chain.thisObject?.let { trackFragment(it, refs) }
                    res
                }
            }
            HookHelpers.method(cl, cls.name, "addQSContent", Bundle::class.java)?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val res = chain.proceed()
                    chain.thisObject?.let { trackFragment(it, refs) }
                    res
                }
            }
            HookHelpers.method(cl, cls.name, "onConfigurationChanged", Configuration::class.java)?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val res = chain.proceed()
                    chain.thisObject?.let { trackFragment(it, refs) }
                    res
                }
            }
        }

        refs.ccPanelCls?.let { cls ->
            listOf("onFinishInflate", "updateResources").forEach { name ->
                HookHelpers.method(cl, cls.name, name)?.let { m ->
                    ctx.hook(m).intercept { chain ->
                        val res = chain.proceed()
                        chain.thisObject?.let { trackCcPanel(it, refs) }
                        res
                    }
                }
            }
            HookHelpers.method(
                cl,
                cls.name,
                "showPanel",
                java.lang.Boolean.TYPE,
                java.lang.Boolean.TYPE,
                java.lang.Boolean.TYPE,
            )?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val res = chain.proceed()
                    chain.thisObject?.let { trackCcPanel(it, refs) }
                    res
                }
            }
        }

        refs.customizerCls?.let { cls ->
            ctx.hookAllConstructors(cls) { chain ->
                val res = chain.proceed()
                chain.thisObject?.let { trackCustomizer(it, refs) }
                res
            }
            HookHelpers.method(cl, cls.name, "updateResources")?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val res = chain.proceed()
                    chain.thisObject?.let { trackCustomizer(it, refs) }
                    res
                }
            }
        }

        refs.tileAdapterCls?.let { cls ->
            ctx.hookAllConstructors(cls) { chain ->
                val res = chain.proceed()
                chain.thisObject?.let { trackTileAdapter(it) }
                res
            }
            HookHelpers.method(cl, cls.name, "updateNumColumns")?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val res = chain.proceed()
                    chain.thisObject?.let { trackTileAdapter(it) }
                    res
                }
            }
        }

        refs.ccCustomizerControllerCls?.let { cls ->
            HookHelpers.method(cl, cls.name, "onViewAttached")?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val res = chain.proceed()
                    chain.thisObject?.let { trackCustomizerController(it, refs) }
                    res
                }
            }
        }
    }

    private fun cancelPendingFollowUp() {
        mainHandler.removeCallbacksAndMessages(FOLLOWUP_TOKEN)
        synchronized(followUpLock) {
            val cb = pendingFollowUpCallback ?: return
            pendingFollowUpCallback = null
            runCatching { mainChoreographer?.removeFrameCallback(cb) }
        }
    }

    private fun scheduleRefresh(
        cl: ClassLoader,
        refs: LayoutRefs,
        expectedGen: Int,
        isRestore: Boolean,
    ) {
        mainHandler.removeCallbacksAndMessages(REFRESH_TOKEN)
        cancelPendingFollowUp()
        val msg = Message.obtain(mainHandler) {
            if (generation.get() != expectedGen) return@obtain
            if (!isRestore && latestConfig == null) return@obtain
            executeRefreshOrRestore(cl, refs, expectedGen, isRestore)
        }
        msg.obj = REFRESH_TOKEN
        mainHandler.sendMessage(msg)
    }

    private fun executeRefreshOrRestore(
        cl: ClassLoader,
        refs: LayoutRefs,
        expectedGen: Int,
        isRestore: Boolean,
    ) {
        discoverExistingInstances(cl, refs)

        val panels: List<Any>
        val pagedLayouts: List<Any>
        val containers: List<Any>
        val fragments: List<Any>
        val qsAnimators: List<Any>
        val ccPanels: List<Any>
        val ccAnimators: List<Any>
        val customizers: List<Any>
        val tileAdapters: List<Any>
        val customizerControllers: List<Any>

        synchronized(trackLock) {
            panels = trackedQsPanels.toList()
            pagedLayouts = trackedPagedLayouts.toList()
            containers = trackedContainers.toList()
            fragments = trackedFragments.toList()
            qsAnimators = trackedQsAnimators.toList()
            ccPanels = trackedCcPanels.toList()
            ccAnimators = trackedCcAnimators.toList()
            customizers = trackedCustomizers.toList()
            tileAdapters = trackedTileAdapters.toList()
            customizerControllers = trackedCustomizerControllers.toList()
        }

        // 1. Merged QS layout pass.
        val updatedPaged = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        for (panel in panels) {
            runCatching { refs.qsPanelUpdateResourcesMethod?.invoke(panel) }
                .onFailure { HookLog.w(id, "qs_panel_update_resources_failed", it) }
            val tileLayout = runCatching { refs.qsPanelTileLayoutField?.get(panel) }.getOrNull()
            if (refs.isPagedTileLayout(tileLayout)) {
                updatedPaged.add(tileLayout!!)
            }
            (panel as? View)?.requestLayout()
        }

        val watchedTileLayouts = ArrayList<View>()
        val allPaged = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()).apply {
            addAll(pagedLayouts)
            addAll(updatedPaged)
        }
        for (paged in allPaged) {
            if (!updatedPaged.contains(paged)) {
                runCatching { refs.pagedUpdateResourcesMethod?.invoke(paged) }
                    .onFailure { HookLog.w(id, "paged_update_resources_failed", it) }
            }
            runCatching {
                refs.pagedDistributeTilesField?.setBoolean(paged, true)
                refs.pagedLastMaxHeightField?.setInt(paged, -1)
                clampPagedTileLayoutPage(paged, refs)
                (paged as? View)?.apply {
                    requestLayout()
                    invalidate()
                    watchedTileLayouts.add(this)
                }
            }.onFailure { HookLog.w(id, "paged_refresh_failed", it) }
        }

        for (container in containers) {
            (container as? View)?.requestLayout()
        }

        // 2. Control Center pass.
        for (ccPanel in ccPanels) {
            runCatching {
                refs.ccPanelUpdateResourcesMethod?.invoke(ccPanel)
                (refs.ccPanelTopPanelField?.get(ccPanel) as? View)?.let {
                    it.requestLayout()
                    watchedTileLayouts.add(it)
                }
                (refs.ccPanelBigTilesField?.get(ccPanel) as? View)?.let {
                    it.requestLayout()
                    watchedTileLayouts.add(it)
                }
                (refs.ccPanelAllTilesField?.get(ccPanel) as? View)?.let {
                    it.requestLayout()
                    watchedTileLayouts.add(it)
                }
                (ccPanel as? View)?.apply {
                    requestLayout()
                    invalidate()
                }
            }.onFailure { HookLog.w(id, "cc_panel_refresh_failed", it) }
        }

        // 3. QS Customizer pass.
        val adapterToRv = IdentityHashMap<Any, Any?>()
        for (adapter in tileAdapters) {
            adapterToRv[adapter] = runCatching { refs.tileAdapterRecyclerViewField?.get(adapter) }.getOrNull()
        }
        for (controller in customizerControllers) {
            val adapter = runCatching { refs.ccControllerTileAdapterField?.get(controller) }.getOrNull()
            val view = runCatching { refs.viewControllerViewField?.get(controller) }.getOrNull()
            val rv = view?.let { runCatching { refs.customizerRecyclerViewField?.get(it) }.getOrNull() }
            if (refs.isTileAdapter(adapter) && adapter != null) {
                adapterToRv.putIfAbsent(adapter, rv)
            }
        }
        for (customizer in customizers) {
            val rv = runCatching { refs.customizerRecyclerViewField?.get(customizer) }.getOrNull()
            val adapter = rv?.let { runCatching { refs.rvGetAdapterMethod?.invoke(it) }.getOrNull() }
            val layoutManager = rv?.let { runCatching { refs.rvGetLayoutManagerMethod?.invoke(it) }.getOrNull() }
            if (adapter != null && layoutManager != null) {
                runCatching { refs.customizerUpdateResourcesMethod?.invoke(customizer) }
                    .onFailure { HookLog.w(id, "customizer_update_resources_failed", it) }
            }
            if (refs.isTileAdapter(adapter) && adapter != null) {
                adapterToRv[adapter] = rv
            }
        }

        for ((adapter, fallbackRv) in adapterToRv) {
            runCatching {
                refs.tileAdapterUpdateNumColumnsMethod?.invoke(adapter)
                val numColumns = (refs.tileAdapterGetNumColumnsMethod?.invoke(adapter) as? Int) ?: 0
                val rv = (refs.tileAdapterRecyclerViewField?.get(adapter)) ?: fallbackRv
                if (rv != null && numColumns > 0) {
                    val lm = refs.rvGetLayoutManagerMethod?.invoke(rv)
                    if (refs.isGridLayoutManager(lm) && lm != null) {
                        refs.glmSetSpanCountMethod?.invoke(lm, numColumns)
                        val lookup = refs.glmGetSpanSizeLookupMethod?.invoke(lm)
                        if (lookup != null) {
                            refs.spanSizeLookupInvalidateCacheMethod?.invoke(lookup)
                        }
                    }
                }
                refs.adapterNotifyDataSetChangedMethod?.invoke(adapter)
                if (rv is View) {
                    refs.rvInvalidateItemDecorationsMethod?.invoke(rv)
                    rv.requestLayout()
                }
            }.onFailure { HookLog.w(id, "tile_adapter_refresh_failed", it) }
        }

        // 4. Follow-up pass after Choreographer layout traversal completes.
        fun runFollowUpPass() {
            if (generation.get() != expectedGen) return
            if (!isRestore && latestConfig == null) return

            for (paged in allPaged) {
                runCatching { clampPagedTileLayoutPage(paged, refs) }
                    .onFailure { HookLog.w(id, "paged_clamp_followup_failed", it) }
            }
            for (animator in qsAnimators) {
                if (isRestore) {
                    restoreQsAnimator(animator, id)
                } else {
                    refreshQsAnimator(animator, id)
                }
            }
            for (container in containers) {
                runCatching {
                    if (refs.containerHeaderField?.get(container) != null) {
                        refs.containerUpdateExpansionMethod?.invoke(container)
                    }
                }.onFailure { HookLog.w(id, "container_update_expansion_failed", it) }
            }
            for (fragment in fragments) {
                runCatching {
                    if (refs.fragmentContainerField?.get(fragment) != null) {
                        refs.fragmentNotifyCustomizeChangedMethod?.invoke(fragment)
                    }
                }.onFailure { HookLog.w(id, "fragment_notify_customize_failed", it) }
            }
            for (ccAnimator in ccAnimators) {
                if (isRestore) {
                    restoreCcAnimator(ccAnimator, id)
                } else {
                    refreshCcAnimator(ccAnimator, id)
                }
            }
        }

        fun postFollowUpRunnable(delayMs: Long = 0L, runnable: () -> Unit) {
            val msg = Message.obtain(mainHandler) {
                if (generation.get() != expectedGen) return@obtain
                if (!isRestore && latestConfig == null) return@obtain
                runnable()
            }
            msg.obj = FOLLOWUP_TOKEN
            if (delayMs > 0L) {
                mainHandler.sendMessageDelayed(msg, delayMs)
            } else {
                mainHandler.sendMessage(msg)
            }
        }

        fun scheduleFollowUp(hop: Int) {
            if (generation.get() != expectedGen) return
            if (!isRestore && latestConfig == null) return

            val choreographer = synchronized(followUpLock) {
                mainChoreographer ?: runCatching { Choreographer.getInstance() }.getOrNull()
                    ?.also { mainChoreographer = it }
            }
            if (choreographer == null) {
                postFollowUpRunnable(FOLLOWUP_FALLBACK_DELAY_MS) { runFollowUpPass() }
                return
            }

            val frameCallback = object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    synchronized(followUpLock) {
                        if (pendingFollowUpCallback === this) {
                            pendingFollowUpCallback = null
                        }
                    }
                    if (generation.get() != expectedGen) return
                    if (!isRestore && latestConfig == null) return

                    // Frame callbacks run in CALLBACK_ANIMATION before CALLBACK_TRAVERSAL, so posting
                    // to mainHandler here defers execution until after layout traversal finishes.
                    postFollowUpRunnable {
                        val needsAnotherFrame = hop < MAX_FOLLOWUP_FRAME_HOPS &&
                            watchedTileLayouts.any {
                                it.isAttachedToWindow && it.isShown && it.isLayoutRequested
                            }
                        if (needsAnotherFrame) {
                            scheduleFollowUp(hop + 1)
                        } else {
                            runFollowUpPass()
                        }
                    }
                }
            }

            synchronized(followUpLock) {
                if (generation.get() != expectedGen) return
                pendingFollowUpCallback?.let { prev ->
                    runCatching { choreographer.removeFrameCallback(prev) }
                }
                pendingFollowUpCallback = frameCallback
                runCatching { choreographer.postFrameCallback(frameCallback) }
                    .onFailure {
                        if (pendingFollowUpCallback === frameCallback) {
                            pendingFollowUpCallback = null
                        }
                        postFollowUpRunnable(FOLLOWUP_FALLBACK_DELAY_MS) { runFollowUpPass() }
                    }
            }
        }

        cancelPendingFollowUp()
        scheduleFollowUp(hop = 1)
    }

    private fun clampPagedTileLayoutPage(paged: Any, refs: LayoutRefs) {
        val pages = refs.pagedPagesField?.get(paged) as? List<*> ?: return
        val pageCount = pages.size
        if (pageCount <= 0) return
        val rawItem = refs.viewPagerGetCurrentItemMethod?.invoke(paged) as? Int ?: return
        val isRtl = (paged as? View)?.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val logicalPage = if (isRtl) (pageCount - 1) - rawItem else rawItem
        if (logicalPage !in 0 until pageCount) {
            val clamped = logicalPage.coerceIn(0, pageCount - 1)
            refs.pagedSetCurrentItemMethod?.invoke(paged, clamped, false)
        }
    }

    private fun discoverExistingInstances(cl: ClassLoader, refs: LayoutRefs) {
        scanWindowRoots(id, cl, SCAN_TARGET_CLASSES) { className, view ->
            when (className) {
                CLS_MFV_QS_CONTAINER_IMPL -> trackContainer(view, refs)
                CLS_MFV_QS_PANEL -> trackQsPanel(view, refs)
                CLS_MFV_PAGED_TILE_LAYOUT -> trackPagedLayout(view, refs)
                CLS_CC_PANEL_VIEW -> trackCcPanel(view, refs)
                CLS_QS_CUSTOMIZER -> trackCustomizer(view, refs)
                CLS_CONTROL_PANEL_CONTENT_VIEW -> {
                    runCatching { refs.contentViewCustomizerField?.get(view) }.getOrNull()
                        ?.let { trackCustomizer(it, refs) }
                    runCatching { refs.contentViewControllerField?.get(view) }.getOrNull()
                        ?.let { trackCustomizerController(it, refs) }
                }
            }
        }
    }

    private fun trackContainer(container: Any, refs: LayoutRefs) {
        synchronized(trackLock) { trackedContainers.add(container) }
        runCatching { refs.containerCustomizerField?.get(container) }.getOrNull()
            ?.let { trackCustomizer(it, refs) }
    }

    private fun trackQsPanel(panel: Any, refs: LayoutRefs) {
        if (refs.isQuickQsPanel(panel)) return
        synchronized(trackLock) { trackedQsPanels.add(panel) }
        runCatching { refs.qsPanelTileLayoutField?.get(panel) }.getOrNull()
            ?.takeIf { refs.isPagedTileLayout(it) }
            ?.let { trackPagedLayout(it, refs) }
        runCatching { refs.qsPanelRegularTileLayoutField?.get(panel) }.getOrNull()
            ?.takeIf { refs.isPagedTileLayout(it) }
            ?.let { trackPagedLayout(it, refs) }
        runCatching { refs.qsPanelCustomizerControllerField?.get(panel) }.getOrNull()
            ?.let { trackCustomizerController(it, refs) }
    }

    private fun trackPagedLayout(paged: Any, refs: LayoutRefs) {
        synchronized(trackLock) { trackedPagedLayouts.add(paged) }
        val listener = runCatching { refs.pagedPageListenerField?.get(paged) }.getOrNull()
        if (refs.isQsAnimator(listener) && listener != null) {
            trackQsAnimator(listener, refs)
        }
    }

    private fun trackQsAnimator(animator: Any, refs: LayoutRefs) {
        synchronized(trackLock) { trackedQsAnimators.add(animator) }
        val qs = runCatching { refs.qsAnimatorQsField?.get(animator) }.getOrNull()
        if (refs.isQsFragment(qs) && qs != null) {
            trackFragment(qs, refs)
        }
        val panel = runCatching { refs.qsAnimatorPanelField?.get(animator) }.getOrNull()
        if (panel != null && !refs.isQuickQsPanel(panel)) {
            synchronized(trackLock) { trackedQsPanels.add(panel) }
        }
        val paged = runCatching { refs.qsAnimatorPagedField?.get(animator) }.getOrNull()
        if (refs.isPagedTileLayout(paged) && paged != null) {
            synchronized(trackLock) { trackedPagedLayouts.add(paged) }
        }
    }

    private fun trackFragment(fragment: Any, refs: LayoutRefs) {
        synchronized(trackLock) { trackedFragments.add(fragment) }
        runCatching { refs.fragmentContainerField?.get(fragment) }.getOrNull()
            ?.let { synchronized(trackLock) { trackedContainers.add(it) } }
        runCatching { refs.fragmentQsPanelField?.get(fragment) }.getOrNull()
            ?.takeIf { !refs.isQuickQsPanel(it) }
            ?.let { synchronized(trackLock) { trackedQsPanels.add(it) } }
        runCatching { refs.fragmentAnimatorField?.get(fragment) }.getOrNull()
            ?.let { synchronized(trackLock) { trackedQsAnimators.add(it) } }
        runCatching { refs.fragmentCustomizerControllerField?.get(fragment) }.getOrNull()
            ?.let { trackCustomizerController(it, refs) }
    }

    private fun trackCcPanel(ccPanel: Any, refs: LayoutRefs) {
        synchronized(trackLock) { trackedCcPanels.add(ccPanel) }
        val controller = runCatching { refs.ccPanelControllerField?.get(ccPanel) }.getOrNull() ?: return
        val animator = runCatching { refs.ccControllerAnimatorField?.get(controller) }.getOrNull() ?: return
        trackCcAnimator(animator)
    }

    private fun trackCcAnimator(animator: Any) {
        synchronized(trackLock) { trackedCcAnimators.add(animator) }
    }

    private fun trackCustomizer(customizer: Any, refs: LayoutRefs) {
        synchronized(trackLock) { trackedCustomizers.add(customizer) }
        val qs = runCatching { refs.customizerQsField?.get(customizer) }.getOrNull()
        if (refs.isQsFragment(qs) && qs != null) {
            trackFragment(qs, refs)
        }
        val rv = runCatching { refs.customizerRecyclerViewField?.get(customizer) }.getOrNull()
        val adapter = rv?.let { runCatching { refs.rvGetAdapterMethod?.invoke(it) }.getOrNull() }
        if (refs.isTileAdapter(adapter) && adapter != null) {
            trackTileAdapter(adapter)
        }
    }

    private fun trackTileAdapter(adapter: Any) {
        synchronized(trackLock) { trackedTileAdapters.add(adapter) }
    }

    private fun trackCustomizerController(controller: Any, refs: LayoutRefs) {
        synchronized(trackLock) { trackedCustomizerControllers.add(controller) }
        val view = runCatching { refs.viewControllerViewField?.get(controller) }.getOrNull()
        if (refs.isQsCustomizer(view) && view != null) {
            synchronized(trackLock) { trackedCustomizers.add(view) }
        }
        val adapter = runCatching { refs.ccControllerTileAdapterField?.get(controller) }.getOrNull()
        if (refs.isTileAdapter(adapter) && adapter != null) {
            trackTileAdapter(adapter)
        }
    }

    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun orientationOf(cl: ClassLoader): Int =
        runCatching {
            val at = Class.forName("android.app.ActivityThread", false, cl)
            val app = at.getDeclaredMethod("currentApplication").apply { isAccessible = true }.invoke(null) as? Context
            app?.resources?.configuration?.orientation
        }.getOrNull() ?: Configuration.ORIENTATION_PORTRAIT

    private fun refsFor(cl: ClassLoader): LayoutRefs =
        synchronized(refsCache) {
            refsCache.getOrPut(cl) { LayoutRefs(cl) }
        }

    private class LayoutRefs(cl: ClassLoader) {
        val customizerModuleCls = HookHelpers.clazz(cl, CLS_QS_CUSTOMIZER_MODULE)
        val adaptCls = HookHelpers.clazz(cl, CLS_MFV_TILE_LAYOUT_ADAPT)
        val tileLayoutTypeCls = HookHelpers.clazz(cl, CLS_TILE_LAYOUT_TYPE)
        val tileLayoutCls = HookHelpers.clazz(cl, CLS_MFV_TILE_LAYOUT)
        val headerTileLayoutCls = HookHelpers.clazz(cl, $$"com.zte.mifavor.qs.MfvQuickQSPanel$HeaderTileLayout")
        val ccTileLayoutCls = HookHelpers.clazz(cl, CLS_CC_TILE_LAYOUT)
        val pagedCls = HookHelpers.clazz(cl, CLS_MFV_PAGED_TILE_LAYOUT)
        val qsPanelCls = HookHelpers.clazz(cl, CLS_MFV_QS_PANEL)
        val quickQsPanelCls = HookHelpers.clazz(cl, CLS_MFV_QUICK_QS_PANEL)
        val containerCls = HookHelpers.clazz(cl, CLS_MFV_QS_CONTAINER_IMPL)
        val fragmentCls = HookHelpers.clazz(cl, CLS_MFV_QS_FRAGMENT)
        val qsAnimatorCls = HookHelpers.clazz(cl, "com.zte.mifavor.qs.MfvQSAnimator")
        val ccPanelCls = HookHelpers.clazz(cl, CLS_CC_PANEL_VIEW)
        val ccPanelControllerCls = HookHelpers.clazz(cl, CLS_CC_PANEL_VIEW_CONTROLLER)
        val ccCustomizerControllerCls = HookHelpers.clazz(cl, CLS_CC_CUSTOMIZER_CONTROLLER)
        val contentViewCls = HookHelpers.clazz(cl, CLS_CONTROL_PANEL_CONTENT_VIEW)
        val customizerCls = HookHelpers.clazz(cl, CLS_QS_CUSTOMIZER)
        val tileAdapterCls = HookHelpers.clazz(cl, CLS_TILE_ADAPTER)
        val viewPagerCls = HookHelpers.clazz(cl, CLS_VIEW_PAGER)
        val recyclerViewCls = HookHelpers.clazz(cl, CLS_RECYCLER_VIEW)
        val rvAdapterCls = HookHelpers.clazz(cl, CLS_RV_ADAPTER)
        val gridLayoutManagerCls = HookHelpers.clazz(cl, CLS_GRID_LAYOUT_MANAGER)
        val spanSizeLookupCls = HookHelpers.clazz(cl, CLS_SPAN_SIZE_LOOKUP)

        val customizerModuleViewField = findField(customizerModuleCls, "mQSCustomizer")
        val adaptIsWideMethod = findMethod(adaptCls, "isWideTileLayout")
        val adaptOwnerField = findField(adaptCls, "mOwner")

        val tileLayoutIsWideMethod = findMethod(tileLayoutTypeCls, "isWide")
        val ccTileLayoutTypeField = findField(ccTileLayoutCls, "tileType")
        val tileLayoutRowsField = findField(tileLayoutCls, "mRows")
        val tileLayoutColumnsField = findField(tileLayoutCls, "mColumns")
        val tileLayoutMaxAllowedRowsField = findField(tileLayoutCls, "mMaxAllowedRows")

        val pagedUpdateResourcesMethod = findMethod(pagedCls, "updateResources")
        val pagedDistributeTilesField = findField(pagedCls, "mDistributeTiles")
        val pagedLastMaxHeightField = findField(pagedCls, "mLastMaxHeight")
        val pagedPagesField = findField(pagedCls, "mPages")
        val pagedPageListenerField = findField(pagedCls, "mPageListener")
        val pagedSetCurrentItemMethod = findMethod(pagedCls, "setCurrentItem", Integer.TYPE, java.lang.Boolean.TYPE)
        val viewPagerGetCurrentItemMethod = findMethod(viewPagerCls, "getCurrentItem")

        val qsPanelUpdateResourcesMethod = findMethod(qsPanelCls, "updateResources")
        val qsPanelTileLayoutField = findField(qsPanelCls, "mTileLayout")
        val qsPanelRegularTileLayoutField = findField(qsPanelCls, "mRegularTileLayout")
        val qsPanelCustomizerControllerField = findField(qsPanelCls, "mCustomizePanelController")

        val containerCustomizerField = findField(containerCls, "qsCustomizer")
        val containerHeaderField = findField(containerCls, "mHeader")
        val containerUpdateExpansionMethod = findMethod(containerCls, "updateExpansion")

        val fragmentContainerField = findField(fragmentCls, "qsContainer")
        val fragmentQsPanelField = findField(fragmentCls, "qsPanel")
        val fragmentAnimatorField = findField(fragmentCls, "mQSAnimator")
        val fragmentCustomizerControllerField = findField(fragmentCls, "mQSCustomizerController")
        val fragmentNotifyCustomizeChangedMethod = findMethod(fragmentCls, "notifyCustomizeChanged")

        val qsAnimatorQsField = findField(qsAnimatorCls, "mQs")
        val qsAnimatorPanelField = findField(qsAnimatorCls, "mQsPanel")
        val qsAnimatorPagedField = findField(qsAnimatorCls, "mPagedLayout")

        val ccPanelUpdateResourcesMethod = findMethod(ccPanelCls, "updateResources")
        val ccPanelTopPanelField = findField(ccPanelCls, "topPanel")
        val ccPanelBigTilesField = findField(ccPanelCls, "bigTilesLayout")
        val ccPanelAllTilesField = findField(ccPanelCls, "allTilesLayout")
        val ccPanelControllerField = findField(ccPanelCls, "panelViewController")
        val ccControllerAnimatorField = findField(ccPanelControllerCls, "panelAnimator")

        val contentViewCustomizerField = findField(contentViewCls, "mQSCustomizer")
        val contentViewControllerField = findField(contentViewCls, "mCustomizerController")

        val customizerQsField = findField(customizerCls, "mQs")
        val customizerRecyclerViewField = findField(customizerCls, "mRecyclerView")
        val customizerUpdateResourcesMethod = findMethod(customizerCls, "updateResources")

        val tileAdapterRecyclerViewField = findField(tileAdapterCls, "mRecyclerView")
        val tileAdapterUpdateNumColumnsMethod = findMethod(tileAdapterCls, "updateNumColumns")
        val tileAdapterGetNumColumnsMethod = findMethod(tileAdapterCls, "getNumColumns")

        val viewControllerViewField = findField(ccCustomizerControllerCls, "mView")
        val ccControllerTileAdapterField = findField(ccCustomizerControllerCls, "mTileAdapter")

        val rvGetAdapterMethod = findMethod(recyclerViewCls, "getAdapter")
        val rvGetLayoutManagerMethod = findMethod(recyclerViewCls, "getLayoutManager")
        val rvInvalidateItemDecorationsMethod = findMethod(recyclerViewCls, "invalidateItemDecorations")
        val adapterNotifyDataSetChangedMethod = findMethod(rvAdapterCls, "notifyDataSetChanged")
        val glmSetSpanCountMethod = findMethod(gridLayoutManagerCls, "setSpanCount", Integer.TYPE)
        val glmGetSpanSizeLookupMethod = findMethod(gridLayoutManagerCls, "getSpanSizeLookup")
        val spanSizeLookupInvalidateCacheMethod = findMethod(spanSizeLookupCls, "invalidateSpanIndexCache")

        fun isAdaptWide(adapt: Any): Boolean =
            runCatching {
                val wide = adaptIsWideMethod?.invoke(adapt) as? Boolean
                if (wide != null) return@runCatching wide
                val owner = adaptOwnerField?.get(adapt)
                owner == null || isTileLayoutWide(owner)
            }.getOrDefault(true)

        fun orientationOfAdapt(adapt: Any): Int? =
            runCatching {
                (adaptOwnerField?.get(adapt) as? View)?.context?.resources?.configuration?.orientation
            }.getOrNull()

        fun isTileLayoutWide(tileLayout: Any): Boolean =
            runCatching {
                val wide = tileLayoutIsWideMethod?.invoke(tileLayout) as? Boolean
                if (wide != null) return@runCatching wide
                if (headerTileLayoutCls?.isInstance(tileLayout) == true) return@runCatching true
                if (ccTileLayoutCls?.isInstance(tileLayout) == true) {
                    return@runCatching (ccTileLayoutTypeField?.getInt(tileLayout) ?: 1) == 1
                }
                false
            }.getOrDefault(true)

        fun isPagedTileLayout(obj: Any?): Boolean =
            obj != null && pagedCls?.isInstance(obj) == true

        fun isQuickQsPanel(obj: Any?): Boolean =
            obj != null && quickQsPanelCls?.isInstance(obj) == true

        fun isQsAnimator(obj: Any?): Boolean =
            obj != null && qsAnimatorCls?.isInstance(obj) == true

        fun isQsFragment(obj: Any?): Boolean =
            obj != null && fragmentCls?.isInstance(obj) == true

        fun isTileAdapter(obj: Any?): Boolean =
            obj != null && tileAdapterCls?.isInstance(obj) == true

        fun isQsCustomizer(obj: Any?): Boolean =
            obj != null && customizerCls?.isInstance(obj) == true

        fun isGridLayoutManager(obj: Any?): Boolean =
            obj != null && gridLayoutManagerCls?.isInstance(obj) == true
    }

    private fun findField(startCls: Class<*>?, name: String): Field? {
        var cur = startCls
        while (cur != null && cur != Any::class.java) {
            runCatching {
                return cur.getDeclaredField(name).apply { isAccessible = true }
            }
            cur = cur.superclass
        }
        return null
    }

    private fun findMethod(startCls: Class<*>?, name: String, vararg params: Class<*>): Method? {
        var cur = startCls
        while (cur != null && cur != Any::class.java) {
            runCatching {
                return cur.getDeclaredMethod(name, *params).apply { isAccessible = true }
            }
            cur = cur.superclass
        }
        return null
    }
}
