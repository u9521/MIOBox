package u9521.mioBox.hook.components.systemui

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.ext.hookMethod
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.Disposer
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.ReadOnlySignal
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.WeakHashMap

/**
 * Status bar and dropdown header custom clock format, plus dropdown clock font size scaling.
 *
 * Status bar and dropdown share `com.android.systemui.statusbar.policy.Clock`; instances under
 * CCHeaderView are treated as dropdown clocks while excluding am_pm_view.
 * Clock.getSmallTime() must still execute chain.proceed() so mContentDescriptionFormat is initialized.
 */
object CustomClock : FeaturePlugin<CustomClock.Config> {
    data class Config(
        val statusFormatSw: Boolean,
        val statusPatternRaw: String,
        val dropdownFormatSw: Boolean,
        val dropdownPatternRaw: String,
        val dropdownSizeSw: Boolean,
        val sizePortraitDp: Int,
        val sizeLandscapeDp: Int,
    )

    private data class OriginalClockStyle(
        var systemTextSizePx: Float,
        val includeFontPadding: Boolean,
        val gravity: Int,
    )

    private data class OriginalWidthConstraint(
        val maxWidth: Int,
        val maxLines: Int,
        val ellipsize: TextUtils.TruncateAt?,
        val layoutWidth: Int?,
    )

    private class WatchedLayoutEntry(
        val generation: Int,
        val clockRef: WeakReference<TextView>,
        val listener: View.OnLayoutChangeListener,
    )

    override val id: String = "CustomClock"
    override val configSpec: ConfigSpec<Config> = object : ConfigSpec<Config> {
        override fun project(snapshot: ConfigSnapshot): Config = Config(
            statusFormatSw = snapshot[Keys.SystemUI.statusBarClockFormatSw],
            statusPatternRaw = snapshot[Keys.SystemUI.statusBarClockFormat],
            dropdownFormatSw = snapshot[Keys.SystemUI.dropdownClockFormatSw],
            dropdownPatternRaw = snapshot[Keys.SystemUI.dropdownClockFormat],
            dropdownSizeSw = snapshot[Keys.SystemUI.dropdownClockSizeSw],
            sizePortraitDp = snapshot[Keys.SystemUI.dropdownClockSizePortrait].coerceIn(16, 56),
            sizeLandscapeDp = snapshot[Keys.SystemUI.dropdownClockSizeLandscape].coerceIn(16, 34),
        )

        override fun needsRemount(oldConfig: Config, newConfig: Config): Boolean = false
    }

    override fun isEnabled(config: Config): Boolean =
        config.statusFormatSw || config.dropdownFormatSw || config.dropdownSizeSw

    private const val CLOCK = "com.android.systemui.statusbar.policy.Clock"
    private const val CC_HEADER = "com.zte.controlcenter.widget.CCHeaderView"
    private const val STATUS_ICON_CONTAINER = "com.android.systemui.statusbar.phone.StatusIconContainer"
    private const val STATUS_ICON_VISIBLE_STATE_HIDDEN = 2
    private const val MIN_RIGHT_RESERVE_DP = 116f
    private const val MIN_CLOCK_WIDTH_DP = 80f
    private const val RIGHT_GAP_DP = 4f
    private const val PRE_LAYOUT_PORTRAIT_MARGIN_DP = 40f
    private const val MAX_RIGHT_RESERVE_RATIO = 0.65f
    private const val MAX_DEFAULT_RESERVE_RATIO = 0.45f

    private val viewLock = Any()
    private val clocks = Collections.newSetFromMap(WeakHashMap<TextView, Boolean>())
    private val qsClocks = Collections.newSetFromMap(WeakHashMap<TextView, Boolean>())
    private val originalStyles = WeakHashMap<TextView, OriginalClockStyle>()
    private val originalWidthConstraints = WeakHashMap<TextView, OriginalWidthConstraint>()
    private val layoutWatchers = WeakHashMap<View, WatchedLayoutEntry>()
    private val secondClocks = Collections.newSetFromMap(WeakHashMap<TextView, Boolean>())
    private val originalShowSeconds = WeakHashMap<TextView, Boolean>()
    private var mountGeneration = 0

    @Volatile
    private var latestConfig: Config? = null

    @Volatile
    private var activeStatusPattern: String? = null

    @Volatile
    private var activeDropdownPattern: String? = null

    private var lastLoggedInvalidStatusPattern: String? = null
    private var lastLoggedInvalidDropdownPattern: String? = null

    @Volatile
    private var amPmViewId = 0

    @Volatile
    private var statusIconsGroupId = 0

    @Volatile
    private var qsFooterActionsId = 0

    @Volatile
    private var dateViewId = 0

    @Volatile
    private var sysUiIdsResolved = false

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<Config>) {
        val cl = ctx.classLoader
        val initialCfg = config.value
        latestConfig = initialCfg
        lastLoggedInvalidStatusPattern = null
        lastLoggedInvalidDropdownPattern = null
        syncPatterns(initialCfg)

        val activeGen = synchronized(viewLock) {
            ++mountGeneration
        }

        // Register view restoration first so EffectScope LIFO unhooks everything before restoring views.
        ctx.onDispose {
            latestConfig = null
            activeStatusPattern = null
            activeDropdownPattern = null
            lastLoggedInvalidStatusPattern = null
            lastLoggedInvalidDropdownPattern = null
            synchronized(viewLock) {
                mountGeneration++
            }
            restoreAllOnDispose()
        }

        HookHelpers.method(cl, CLOCK, "onAttachedToWindow")?.let { attachMethod ->
            ctx.hook(attachMethod).intercept { chain ->
                val result = chain.proceed()
                val clock = chain.thisObject as? TextView
                if (clock != null && !isAmPmView(clock)) {
                    val isQs = trackClock(clock)
                    val cfg = latestConfig
                    if (cfg != null && isQs) {
                        if (cfg.dropdownSizeSw) {
                            runCatching { applySize(clock, cfg) }
                                .onFailure { HookLog.w(id, "apply_size_on_attach_failed", it) }
                        }
                        if (needsWidthConstraint(cfg)) {
                            runCatching { applyWidthConstraint(clock, activeGen) }
                                .onFailure { HookLog.w(id, "apply_width_on_attach_failed", it) }
                        }
                    }
                }
                result
            }
        }

        val subHookLock = Any()
        var scopeDisposed = false
        var formatDisposer: Disposer? = null
        var headerSizeDisposer: Disposer? = null

        val getSmallTimeMethod = runCatching {
            HookHelpers.clazz(cl, CLOCK)?.getDeclaredMethod("getSmallTime")?.apply { isAccessible = true }
        }.getOrNull()
        val updateHeaderMethod = HookHelpers.method(cl, CC_HEADER, "updateHeaderResources")

        fun disposeSubHook(getDisposer: () -> Disposer?, setDisposer: (Disposer?) -> Unit) {
            val toDispose = synchronized(subHookLock) {
                getDisposer().also { setDisposer(null) }
            }
            toDispose?.dispose()
        }

        fun syncSubHook(
            enable: Boolean,
            shouldKeep: () -> Boolean,
            getDisposer: () -> Disposer?,
            setDisposer: (Disposer?) -> Unit,
            install: () -> Disposer?,
        ) {
            if (!enable) {
                disposeSubHook(getDisposer, setDisposer)
                return
            }
            synchronized(subHookLock) {
                if (scopeDisposed || getDisposer() != null) return
            }
            val disposer = install() ?: return
            val raceLost = synchronized(subHookLock) {
                if (!scopeDisposed && getDisposer() == null && shouldKeep()) {
                    setDisposer(disposer)
                    false
                } else {
                    true
                }
            }
            if (raceLost) {
                disposer.dispose()
            }
        }

        fun syncFormatHook(enable: Boolean) {
            syncSubHook(
                enable = enable,
                shouldKeep = { config.value.let { it.statusFormatSw || it.dropdownFormatSw } },
                getDisposer = { formatDisposer },
                setDisposer = { formatDisposer = it },
            ) {
                val method = getSmallTimeMethod ?: return@syncSubHook null
                var warned = false
                ctx.hookMethod(method) { chain ->
                    val original = chain.proceed()
                    val clock = chain.thisObject as? TextView ?: return@hookMethod original
                    if (isAmPmView(clock)) return@hookMethod original
                    val formatted = runCatching {
                        val isQs = trackClock(clock)
                        val pattern = if (isQs) activeDropdownPattern else activeStatusPattern
                        if (pattern.isNullOrEmpty()) {
                            null
                        } else {
                            val text = format(clock, pattern)
                            if (text != null && hasSeconds(pattern)) enableSeconds(clock)
                            text
                        }
                    }.onFailure {
                        if (!warned) {
                            warned = true
                            HookLog.e(id, "custom_clock_format_failed", it)
                        }
                    }.getOrNull()
                    formatted ?: original
                }
            }
        }

        fun syncHeaderSizeHook(enable: Boolean) {
            syncSubHook(
                enable = enable,
                shouldKeep = { needsWidthConstraint(config.value) },
                getDisposer = { headerSizeDisposer },
                setDisposer = { headerSizeDisposer = it },
            ) {
                val method = updateHeaderMethod ?: return@syncSubHook null
                ctx.hookMethod(method) { chain ->
                    val result = chain.proceed()
                    runCatching {
                        val clock = HookHelpers.getField(chain.thisObject, "mClockView") as? TextView
                            ?: return@runCatching
                        if (isAmPmView(clock)) return@runCatching
                        val cfg = latestConfig
                        synchronized(viewLock) {
                            clocks.add(clock)
                            qsClocks.add(clock)
                            val freshTextSizePx = clock.textSize
                            val existing = originalStyles[clock]
                            if (existing != null) {
                                existing.systemTextSizePx = freshTextSizePx
                            } else if (cfg?.dropdownSizeSw == true) {
                                originalStyles[clock] = OriginalClockStyle(
                                    systemTextSizePx = freshTextSizePx,
                                    includeFontPadding = clock.includeFontPadding,
                                    gravity = clock.gravity,
                                )
                            }
                        }
                        if (cfg != null) {
                            if (cfg.dropdownSizeSw) {
                                applySize(clock, cfg)
                            }
                            if (needsWidthConstraint(cfg)) {
                                applyWidthConstraint(clock, activeGen)
                            }
                        }
                    }.onFailure { HookLog.w(id, "update_header_resources_failed", it) }
                    result
                }
            }
        }

        syncFormatHook(initialCfg.statusFormatSw || initialCfg.dropdownFormatSw)
        syncHeaderSizeHook(needsWidthConstraint(initialCfg))

        runOnMainThread {
            val currentCfg = synchronized(viewLock) {
                if (mountGeneration != activeGen) return@runOnMainThread
                latestConfig
            } ?: return@runOnMainThread
            rememberExistingClocks()
            if (currentCfg.dropdownSizeSw) {
                applySizeToQsClocks(currentCfg)
            }
            if (needsWidthConstraint(currentCfg)) {
                applyWidthConstraintToQsClocks(activeGen)
            }
            reconcileAllSeconds()
            refreshTrackedClocks(
                refreshStatus = currentCfg.statusFormatSw,
                refreshDropdown = currentCfg.dropdownFormatSw,
            )
        }

        var prevConfig = initialCfg
        val signalSub = config.observe { next ->
            val prev = prevConfig
            prevConfig = next
            latestConfig = next
            syncPatterns(next)
            syncFormatHook(next.statusFormatSw || next.dropdownFormatSw)
            syncHeaderSizeHook(needsWidthConstraint(next))

            val statusFormatChanged = next.statusFormatSw != prev.statusFormatSw ||
                (next.statusFormatSw && next.statusPatternRaw != prev.statusPatternRaw)
            val dropdownFormatChanged = next.dropdownFormatSw != prev.dropdownFormatSw ||
                (next.dropdownFormatSw && next.dropdownPatternRaw != prev.dropdownPatternRaw)
            val switchTurnedOn = (!prev.dropdownSizeSw && next.dropdownSizeSw) ||
                (!prev.statusFormatSw && next.statusFormatSw) ||
                (!prev.dropdownFormatSw && next.dropdownFormatSw)

            runOnMainThread {
                val currentCfg = synchronized(viewLock) {
                    if (mountGeneration != activeGen) return@runOnMainThread
                    latestConfig
                } ?: return@runOnMainThread
                val shouldScan = switchTurnedOn || synchronized(viewLock) {
                    clocks.isEmpty() || (needsWidthConstraint(currentCfg) && qsClocks.isEmpty())
                }
                if (shouldScan) {
                    rememberExistingClocks()
                }
                if (currentCfg.dropdownSizeSw) {
                    applySizeToQsClocks(currentCfg)
                } else {
                    restoreStylesIfNeeded()
                }
                if (needsWidthConstraint(currentCfg)) {
                    applyWidthConstraintToQsClocks(activeGen)
                } else {
                    restoreWidthConstraintsIfNeeded()
                }
                reconcileAllSeconds()
                if (statusFormatChanged || dropdownFormatChanged) {
                    refreshTrackedClocks(
                        refreshStatus = statusFormatChanged,
                        refreshDropdown = dropdownFormatChanged,
                    )
                }
            }
        }

        ctx.onDispose {
            signalSub.dispose()
            synchronized(subHookLock) {
                scopeDisposed = true
            }
            disposeSubHook({ formatDisposer }, { formatDisposer = it })
            disposeSubHook({ headerSizeDisposer }, { headerSizeDisposer = it })
        }
    }

    private fun syncPatterns(cfg: Config) {
        val (statusPattern, nextInvalidStatus) = validatePattern(
            enabled = cfg.statusFormatSw,
            raw = cfg.statusPatternRaw,
            lastLoggedInvalid = lastLoggedInvalidStatusPattern,
        )
        lastLoggedInvalidStatusPattern = nextInvalidStatus
        activeStatusPattern = statusPattern

        val (dropdownPattern, nextInvalidDropdown) = validatePattern(
            enabled = cfg.dropdownFormatSw,
            raw = cfg.dropdownPatternRaw,
            lastLoggedInvalid = lastLoggedInvalidDropdownPattern,
        )
        lastLoggedInvalidDropdownPattern = nextInvalidDropdown
        activeDropdownPattern = dropdownPattern
    }

    private fun validatePattern(
        enabled: Boolean,
        raw: String,
        lastLoggedInvalid: String?,
    ): Pair<String?, String?> {
        if (!enabled || raw.isBlank()) return null to null
        val ok = runCatching { SimpleDateFormat(raw, Locale.getDefault()).format(Date()) }.isSuccess
        if (ok) return raw to null
        if (raw != lastLoggedInvalid) {
            HookLog.e(id, "invalid_clock_pattern pattern=$raw")
        }
        return null to raw
    }

    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun rememberExistingClocks() {
        runCatching {
            val wmgClass = Class.forName("android.view.WindowManagerGlobal")
            val instance = wmgClass.getMethod("getInstance").invoke(null)
            val roots = wmgClass.getDeclaredField("mRoots").apply { isAccessible = true }.get(instance)
                as? Iterable<*> ?: return@runCatching
            roots.forEach { root ->
                val view = HookHelpers.getField(root, "mView") as? View ?: return@forEach
                collectClocks(view)
            }
        }.onFailure { HookLog.w(id, "remember_clocks_failed", it) }
    }

    private fun collectClocks(view: View) {
        if (view.javaClass.name == CC_HEADER) {
            val mainClock = HookHelpers.getField(view, "mClockView") as? TextView
            if (mainClock != null && !isAmPmView(mainClock)) {
                synchronized(viewLock) {
                    clocks.add(mainClock)
                    qsClocks.add(mainClock)
                }
            }
        }
        if (view is TextView && view.javaClass.name == CLOCK && !isAmPmView(view)) {
            trackClock(view)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                collectClocks(view.getChildAt(i))
            }
        }
    }

    private fun trackClock(clock: TextView): Boolean {
        val isQs = isQsClock(clock)
        synchronized(viewLock) {
            clocks.add(clock)
            if (isQs) qsClocks.add(clock)
        }
        return isQs
    }

    private fun applySizeToQsClocks(cfg: Config) {
        val targets = synchronized(viewLock) { qsClocks.toList() }
        targets.forEach { clock ->
            runCatching { applySize(clock, cfg) }
                .onFailure { HookLog.w(id, "apply_size_failed", it) }
        }
    }

    private fun applySize(clock: TextView, cfg: Config) {
        val baseline = synchronized(viewLock) {
            originalStyles.getOrPut(clock) {
                OriginalClockStyle(
                    systemTextSizePx = clock.textSize,
                    includeFontPadding = clock.includeFontPadding,
                    gravity = clock.gravity,
                )
            }
        }
        val targetDp = if (clock.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            cfg.sizeLandscapeDp
        } else {
            cfg.sizePortraitDp
        }
        val targetSizePx = targetDp * clock.resources.displayMetrics.density
        if (targetSizePx <= 0f) return
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, targetSizePx)
        clock.includeFontPadding = false
        val horizontal = baseline.gravity and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK
        clock.gravity = horizontal or Gravity.BOTTOM
    }

    private fun restoreStylesIfNeeded() {
        val toRestore = synchronized(viewLock) {
            if (originalStyles.isEmpty()) {
                emptyList()
            } else {
                originalStyles.entries.map { it.key to it.value }.also { originalStyles.clear() }
            }
        }
        toRestore.forEach { (clock, style) -> restoreClockStyle(clock, style) }
    }

    private fun needsWidthConstraint(cfg: Config): Boolean =
        cfg.dropdownSizeSw || cfg.dropdownFormatSw

    private fun applyWidthConstraintToQsClocks(activeGen: Int) {
        val targets = synchronized(viewLock) { qsClocks.toList() }
        targets.forEach { clock ->
            runCatching { applyWidthConstraint(clock, activeGen) }
                .onFailure { HookLog.w(id, "apply_clock_width_failed", it) }
        }
    }

    private fun applyWidthConstraint(clock: TextView, activeGen: Int) {
        synchronized(viewLock) {
            originalWidthConstraints.getOrPut(clock) {
                OriginalWidthConstraint(
                    maxWidth = clock.maxWidth,
                    maxLines = clock.maxLines,
                    ellipsize = clock.ellipsize,
                    layoutWidth = clock.layoutParams?.width,
                )
            }
        }
        ensureHeaderLayoutWatchers(clock, activeGen)
        applySafeClockWidth(clock)
    }

    private fun applySafeClockWidth(clock: TextView) {
        val safeMaxWidth = computeSafeClockMaxWidth(clock)
        var changed = false
        val lp = clock.layoutParams
        if (lp != null && lp.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT
            clock.layoutParams = lp
            changed = true
        }
        if (clock.maxLines != 1) {
            clock.maxLines = 1
            changed = true
        }
        if (clock.ellipsize != TextUtils.TruncateAt.END) {
            clock.ellipsize = TextUtils.TruncateAt.END
            changed = true
        }
        if (safeMaxWidth > 0 && clock.maxWidth != safeMaxWidth) {
            clock.maxWidth = safeMaxWidth
            changed = true
        }
        if (changed) {
            clock.requestLayout()
        }
    }

    private fun needsWidthReapply(clock: TextView): Boolean {
        val safeMaxWidth = computeSafeClockMaxWidth(clock)
        val lp = clock.layoutParams
        if (lp != null && lp.width != ViewGroup.LayoutParams.WRAP_CONTENT) return true
        if (clock.maxLines != 1) return true
        if (clock.ellipsize != TextUtils.TruncateAt.END) return true
        return safeMaxWidth > 0 && clock.maxWidth != safeMaxWidth
    }

    private fun ensureHeaderLayoutWatchers(clock: TextView, activeGen: Int) {
        val header = findCcHeader(clock) ?: return
        resolveSystemUiIds(header)
        val timeGroup = findDirectChildContaining(header, clock)
        val rightContainer = findRightContainer(header, timeGroup)
        val statusIconsGroup = if (statusIconsGroupId != 0) header.findViewById<View>(statusIconsGroupId) else null
        val qsFooterActions = if (qsFooterActionsId != 0) header.findViewById<View>(qsFooterActionsId) else null
        val targets = linkedSetOf<View>().apply {
            add(header)
            if (rightContainer != null) add(rightContainer)
            if (statusIconsGroup != null) add(statusIconsGroup)
            if (qsFooterActions != null) add(qsFooterActions)
        }
        targets.forEach { target ->
            registerLayoutWatcher(target, clock, activeGen)
        }
    }

    private fun registerLayoutWatcher(target: View, clock: TextView, activeGen: Int) {
        val oldListener = synchronized(viewLock) {
            val existing = layoutWatchers[target]
            if (existing != null && existing.generation == activeGen && existing.clockRef.get() === clock) {
                return
            }
            existing?.listener
        }
        if (oldListener != null) {
            runCatching { target.removeOnLayoutChangeListener(oldListener) }
        }
        val clockRef = WeakReference(clock)
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val targetClock = clockRef.get() ?: return@OnLayoutChangeListener
            val cfg = latestConfig
            val genValid = synchronized(viewLock) { mountGeneration == activeGen }
            if (!genValid || cfg == null || !needsWidthConstraint(cfg)) return@OnLayoutChangeListener
            if (!needsWidthReapply(targetClock)) return@OnLayoutChangeListener
            targetClock.post {
                val curCfg = latestConfig
                val stillValid = synchronized(viewLock) { mountGeneration == activeGen }
                if (!stillValid || curCfg == null || !needsWidthConstraint(curCfg)) return@post
                if (!targetClock.isAttachedToWindow) return@post
                runCatching { applySafeClockWidth(targetClock) }
                    .onFailure { HookLog.w(id, "reapply_clock_width_failed", it) }
            }
        }
        target.addOnLayoutChangeListener(listener)
        synchronized(viewLock) {
            layoutWatchers[target] = WatchedLayoutEntry(activeGen, clockRef, listener)
        }
    }

    private fun computeSafeClockMaxWidth(clock: TextView): Int {
        val dm = clock.resources.displayMetrics
        val density = dm.density
        val minClockPx = (MIN_CLOCK_WIDTH_DP * density).toInt().coerceAtLeast(1)
        val gapPx = (RIGHT_GAP_DP * density).toInt()
        val header = findCcHeader(clock)

        if (header == null || header.width <= 0) {
            val isLandscape = clock.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val estHeaderWidth = if (isLandscape) {
                dm.widthPixels / 2
            } else {
                dm.widthPixels - (PRE_LAYOUT_PORTRAIT_MARGIN_DP * density).toInt()
            }
            val estReserve = (MIN_RIGHT_RESERVE_DP * density).toInt() + gapPx
            return (estHeaderWidth - estReserve).coerceAtLeast(minClockPx)
        }

        val headerInnerWidth = (header.width - header.paddingLeft - header.paddingRight).coerceAtLeast(minClockPx)
        resolveSystemUiIds(header)
        val timeGroup = findDirectChildContaining(header, clock)
        val rightContainer = findRightContainer(header, timeGroup)

        val rightReserve = if (rightContainer != null && rightContainer.visibility != View.GONE) {
            val rightMarginsH = horizontalMargins(rightContainer)
            val contentRight = estimateContentWidth(rightContainer)
            val defaultMinReserve = minOf(
                (MIN_RIGHT_RESERVE_DP * density).toInt(),
                (headerInnerWidth * MAX_DEFAULT_RESERVE_RATIO).toInt(),
            )
            val desiredRight = contentRight + rightMarginsH + gapPx
            maxOf(desiredRight, defaultMinReserve)
                .coerceAtMost((headerInnerWidth * MAX_RIGHT_RESERVE_RATIO).toInt())
        } else {
            0
        }

        val timeGroupMarginsH = if (timeGroup != null) horizontalMargins(timeGroup) else 0
        val timeGroupPaddingH = if (timeGroup != null && timeGroup !== clock) {
            timeGroup.paddingLeft + timeGroup.paddingRight
        } else {
            0
        }
        val clockMarginsH = if (timeGroup !== clock) horizontalMargins(clock) else 0
        val amPmReserve = if (timeGroup is ViewGroup) {
            var siblingReserve = 0
            for (i in 0 until timeGroup.childCount) {
                val child = timeGroup.getChildAt(i)
                if (child === clock || child.visibility == View.GONE) continue
                siblingReserve += maxOf(child.width, child.measuredWidth) + horizontalMargins(child)
            }
            siblingReserve
        } else {
            0
        }

        return (headerInnerWidth - rightReserve - timeGroupMarginsH - timeGroupPaddingH - clockMarginsH - amPmReserve)
            .coerceAtLeast(minClockPx)
            .coerceAtMost(headerInnerWidth)
    }

    private fun findCcHeader(clock: View): ViewGroup? {
        var parent = clock.parent
        while (parent != null) {
            if (parent is ViewGroup && parent.javaClass.name == CC_HEADER) return parent
            parent = parent.parent
        }
        return null
    }

    private fun findDirectChildContaining(header: ViewGroup, descendant: View): View? {
        var current: View? = descendant
        while (current != null) {
            val parent = current.parent
            if (parent === header) return current
            current = parent as? View
        }
        return null
    }

    private fun findRightContainer(header: ViewGroup, timeGroup: View?): View? {
        if (statusIconsGroupId != 0) {
            header.findViewById<View>(statusIconsGroupId)?.let { icons ->
                val direct = findDirectChildContaining(header, icons)
                if (direct != null && direct !== timeGroup) return direct
            }
        }
        if (qsFooterActionsId != 0) {
            header.findViewById<View>(qsFooterActionsId)?.let { footer ->
                val direct = findDirectChildContaining(header, footer)
                if (direct != null && direct !== timeGroup) return direct
            }
        }
        var fallback: View? = null
        for (i in 0 until header.childCount) {
            val child = header.getChildAt(i)
            if (child === timeGroup || child.visibility == View.GONE) continue
            if (dateViewId != 0 && child.id == dateViewId) continue
            val rlLp = child.layoutParams as? RelativeLayout.LayoutParams
            if (rlLp != null) {
                val rules = rlLp.rules
                if (rules[RelativeLayout.ALIGN_PARENT_END] != 0 ||
                    rules[RelativeLayout.ALIGN_PARENT_RIGHT] != 0 ||
                    rules[RelativeLayout.END_OF] != 0 ||
                    rules[RelativeLayout.RIGHT_OF] != 0
                ) {
                    return child
                }
            }
            if (fallback == null && child.left > header.paddingLeft + header.width / 3) {
                fallback = child
            }
        }
        return fallback
    }

    private fun estimateContentWidth(view: View): Int {
        if (view.visibility == View.GONE) return 0
        if (view.javaClass.name == STATUS_ICON_CONTAINER && view is ViewGroup) {
            return estimateStatusIconContainerWidth(view)
        }
        val lpWidth = view.layoutParams?.width ?: ViewGroup.LayoutParams.WRAP_CONTENT
        if (view !is ViewGroup || view.childCount == 0) {
            // INVISIBLE leaf views (e.g. footer_actions_spacer) and MATCH_PARENT spacers have no
            // intrinsic width and must not feed rightContainer.width back into clock.maxWidth.
            if (view.visibility != View.VISIBLE) return 0
            if (lpWidth == ViewGroup.LayoutParams.MATCH_PARENT) {
                return view.minimumWidth.coerceAtLeast(0)
            }
            return maxOf(view.width, view.measuredWidth, view.minimumWidth)
        }
        if (lpWidth > 0) {
            // Fixed-width containers (e.g. INVISIBLE MultiUserSwitch with a MATCH_PARENT child)
            // keep their explicit slot width inside horizontal LinearLayouts.
            return maxOf(view.width, view.measuredWidth, lpWidth, view.minimumWidth)
        }
        val paddingH = view.paddingLeft + view.paddingRight
        if (view is LinearLayout && view.orientation == LinearLayout.HORIZONTAL) {
            var sum = 0
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                if (child.visibility == View.GONE) continue
                sum += estimateContentWidth(child) + horizontalMargins(child)
            }
            return sum + paddingH
        }
        var maxChild = 0
        var hasSideBySide = false
        var minLeft = Int.MAX_VALUE
        var maxRight = Int.MIN_VALUE
        val laidOut = ArrayList<View>(view.childCount)
        for (i in 0 until view.childCount) {
            val child = view.getChildAt(i)
            if (child.visibility == View.GONE) continue
            val childTotal = estimateContentWidth(child) + horizontalMargins(child)
            if (childTotal > maxChild) maxChild = childTotal
            if (child.width > 0 && child.height > 0) {
                for (prev in laidOut) {
                    if (child.bottom > prev.top && prev.bottom > child.top) {
                        hasSideBySide = true
                        break
                    }
                }
                laidOut.add(child)
                if (child.left < minLeft) minLeft = child.left
                if (child.right > maxRight) maxRight = child.right
            }
        }
        val spanWidth = if (hasSideBySide && maxRight > minLeft) maxRight - minLeft else 0
        return maxOf(maxChild + paddingH, spanWidth + paddingH)
    }

    private fun estimateStatusIconContainerWidth(container: ViewGroup): Int {
        val paddingH = container.paddingLeft + container.paddingRight
        var hasActive = false
        var fallbackSum = 0
        var hasLaidOut = false
        var minLeft = Int.MAX_VALUE
        var maxRight = Int.MIN_VALUE
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            if (!isActiveStatusIcon(child)) continue
            hasActive = true
            fallbackSum += maxOf(child.measuredWidth, child.minimumWidth) + horizontalMargins(child)
            if (container.width > 0 && child.width > 0 && child.right > child.left) {
                val visualLeft = (child.left + child.translationX).toInt()
                val visualRight = visualLeft + child.width
                if (visualLeft < minLeft) minLeft = visualLeft
                if (visualRight > maxRight) maxRight = visualRight
                hasLaidOut = true
            }
        }
        if (!hasActive) return paddingH
        if (hasLaidOut && container.width > 0) {
            return if (container.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                maxRight.coerceIn(0, container.width) + container.paddingRight
            } else {
                (container.width - minLeft.coerceIn(0, container.width)) + container.paddingLeft
            }
        }
        return fallbackSum + paddingH
    }

    private fun isActiveStatusIcon(child: View): Boolean {
        if (child.visibility == View.GONE) return false
        val cls = child.javaClass
        val visible = runCatching { cls.getMethod("isIconVisible").invoke(child) as? Boolean }.getOrNull()
        if (visible == false) return false
        val blocked = runCatching { cls.getMethod("isIconBlocked").invoke(child) as? Boolean }.getOrNull()
        if (blocked == true) return false
        val state = runCatching { cls.getMethod("getVisibleState").invoke(child) as? Int }.getOrNull()
        return state != STATUS_ICON_VISIBLE_STATE_HIDDEN
    }

    private fun horizontalMargins(view: View): Int {
        val lp = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return 0
        val startEnd = lp.marginStart + lp.marginEnd
        val leftRight = lp.leftMargin + lp.rightMargin
        return maxOf(startEnd, leftRight, 0)
    }

    private fun restoreWidthConstraintsIfNeeded() {
        val (watchers, constraints) = synchronized(viewLock) {
            val watcherSnapshot = if (layoutWatchers.isEmpty()) {
                emptyList()
            } else {
                layoutWatchers.entries.map { it.key to it.value.listener }.also { layoutWatchers.clear() }
            }
            val constraintSnapshot = if (originalWidthConstraints.isEmpty()) {
                emptyList()
            } else {
                originalWidthConstraints.entries.map { it.key to it.value }.also { originalWidthConstraints.clear() }
            }
            watcherSnapshot to constraintSnapshot
        }
        watchers.forEach { (view, listener) ->
            runCatching { view.removeOnLayoutChangeListener(listener) }
        }
        constraints.forEach { (clock, constraint) ->
            restoreWidthConstraint(clock, constraint)
        }
    }

    private fun restoreWidthConstraint(clock: TextView, constraint: OriginalWidthConstraint) {
        runCatching {
            clock.maxWidth = constraint.maxWidth
            clock.maxLines = constraint.maxLines
            clock.ellipsize = constraint.ellipsize
            val origWidth = constraint.layoutWidth
            val lp = clock.layoutParams
            if (origWidth != null && lp != null && lp.width != origWidth) {
                lp.width = origWidth
                clock.layoutParams = lp
            }
            clock.requestLayout()
        }.onFailure { HookLog.w(id, "restore_clock_width_failed", it) }
    }

    private fun restoreClockStyle(clock: TextView, style: OriginalClockStyle) {
        runCatching {
            clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, style.systemTextSizePx)
            clock.includeFontPadding = style.includeFontPadding
            clock.gravity = style.gravity
        }.onFailure { HookLog.w(id, "restore_clock_style_failed", it) }
    }

    private fun restoreAllOnDispose() {
        var secSnapshot: List<Pair<TextView, Boolean>>
        var styleSnapshot: List<Pair<TextView, OriginalClockStyle>>
        var widthSnapshot: List<Pair<TextView, OriginalWidthConstraint>>
        var watcherSnapshot: List<Pair<View, View.OnLayoutChangeListener>>
        var clockSnapshot: List<TextView>
        synchronized(viewLock) {
            secSnapshot = secondClocks.mapNotNull { clock ->
                originalShowSeconds[clock]?.let { orig -> clock to orig }
            }
            secondClocks.clear()
            originalShowSeconds.clear()
            styleSnapshot = originalStyles.entries.map { it.key to it.value }
            originalStyles.clear()
            widthSnapshot = originalWidthConstraints.entries.map { it.key to it.value }
            originalWidthConstraints.clear()
            watcherSnapshot = layoutWatchers.entries.map { it.key to it.value.listener }
            layoutWatchers.clear()
            clockSnapshot = clocks.toList()
            clocks.clear()
            qsClocks.clear()
        }
        if (secSnapshot.isEmpty() && styleSnapshot.isEmpty() && widthSnapshot.isEmpty() &&
            watcherSnapshot.isEmpty() && clockSnapshot.isEmpty()
        ) {
            return
        }
        runOnMainThread {
            watcherSnapshot.forEach { (view, listener) ->
                runCatching { view.removeOnLayoutChangeListener(listener) }
            }
            secSnapshot.forEach { (clock, original) ->
                runCatching {
                    if (isShowSeconds(clock) != original) {
                        setShowSeconds(clock, original)
                        clock.javaClass.getMethod("updateShowSeconds").invoke(clock)
                    }
                }.onFailure { HookLog.w(id, "restore_seconds_failed", it) }
            }
            widthSnapshot.forEach { (clock, constraint) ->
                restoreWidthConstraint(clock, constraint)
            }
            styleSnapshot.forEach { (clock, style) ->
                restoreClockStyle(clock, style)
            }
            clockSnapshot.forEach { clock ->
                if (clock.isAttachedToWindow) refresh(clock)
            }
        }
    }

    private fun reconcileAllSeconds() {
        val targets = synchronized(viewLock) {
            LinkedHashSet<TextView>(clocks.size + secondClocks.size).apply {
                addAll(clocks)
                addAll(secondClocks)
            }
        }
        targets.forEach { clock ->
            val pattern = activePatternFor(clock)
            if (pattern != null && hasSeconds(pattern)) {
                enableSeconds(clock)
            } else {
                val original = synchronized(viewLock) {
                    val wasTracked = secondClocks.remove(clock)
                    val orig = originalShowSeconds.remove(clock)
                    if (wasTracked || orig != null) orig else null
                }
                if (original != null) {
                    runCatching {
                        if (isShowSeconds(clock) != original) {
                            setShowSeconds(clock, original)
                            clock.javaClass.getMethod("updateShowSeconds").invoke(clock)
                        }
                    }.onFailure { HookLog.w(id, "restore_seconds_failed", it) }
                }
            }
        }
    }

    private fun activePatternFor(clock: TextView): String? {
        if (isAmPmView(clock)) return null
        return if (isQsClock(clock)) activeDropdownPattern else activeStatusPattern
    }

    private fun refreshTrackedClocks(refreshStatus: Boolean, refreshDropdown: Boolean) {
        if (!refreshStatus && !refreshDropdown) return
        val targets = synchronized(viewLock) { clocks.toList() }
        targets.forEach { clock ->
            if (clock.isAttachedToWindow) {
                val isQs = isQsClock(clock)
                if ((isQs && refreshDropdown) || (!isQs && refreshStatus)) {
                    refresh(clock)
                }
            }
        }
    }

    private fun isQsClock(clock: TextView): Boolean {
        if (isAmPmView(clock)) return false
        synchronized(viewLock) {
            if (qsClocks.contains(clock)) return true
        }
        var parent = clock.parent
        while (parent != null) {
            if (parent.javaClass.name == CC_HEADER) {
                synchronized(viewLock) { qsClocks.add(clock) }
                return true
            }
            parent = parent.parent
        }
        return false
    }

    @SuppressLint("DiscouragedApi")
    private fun resolveSystemUiIds(view: View) {
        if (sysUiIdsResolved) return
        val res = view.resources
        amPmViewId = runCatching { res.getIdentifier("am_pm_view", "id", "com.android.systemui") }.getOrDefault(0)
        statusIconsGroupId =
            runCatching { res.getIdentifier("status_icons_group", "id", "com.android.systemui") }.getOrDefault(0)
        qsFooterActionsId =
            runCatching { res.getIdentifier("qs_footer_actions_container", "id", "com.android.systemui") }.getOrDefault(
                0,
            )
        dateViewId = runCatching { res.getIdentifier("date_view", "id", "com.android.systemui") }.getOrDefault(0)
        sysUiIdsResolved = true
    }

    private fun isAmPmView(clock: TextView): Boolean {
        resolveSystemUiIds(clock)
        if (amPmViewId != 0 && clock.id == amPmViewId) return true
        return (HookHelpers.getField(clock, "mAmPmStyle") as? Int) == 3
    }

    private fun enableSeconds(clock: TextView) {
        val added = synchronized(viewLock) {
            if (!secondClocks.add(clock)) {
                false
            } else {
                originalShowSeconds[clock] = isShowSeconds(clock)
                true
            }
        }
        if (!added) return
        runCatching {
            setShowSeconds(clock, true)
            clock.javaClass.getMethod("updateShowSeconds").invoke(clock)
        }.onFailure { HookLog.w(id, "enable_seconds_failed", it) }
    }

    private fun isShowSeconds(clock: TextView): Boolean =
        runCatching {
            clock.javaClass.getMethod("isShowSeconds").invoke(clock) as? Boolean
        }.getOrNull() ?: (HookHelpers.getField(clock, "mShowSeconds") as? Boolean) ?: false

    private fun setShowSeconds(clock: TextView, value: Boolean) {
        val setter = runCatching {
            clock.javaClass.getMethod("setShowSeconds", java.lang.Boolean.TYPE)
        }.getOrNull()
        if (setter != null) setter.invoke(clock, value) else HookHelpers.setField(clock, "mShowSeconds", value)
    }

    private fun refresh(clock: TextView) {
        runCatching { clock.javaClass.getMethod("updateClock").invoke(clock) }
    }

    private fun format(clock: TextView, pattern: String): String? = runCatching {
        val calendar = HookHelpers.getField(clock, "mCalendar") as? Calendar
        val date = calendar?.time ?: Date()
        val timeZone = calendar?.timeZone ?: TimeZone.getDefault()
        SimpleDateFormat(pattern, Locale.getDefault()).apply {
            this.timeZone = timeZone
        }.format(date)
    }.getOrNull()

    /** Returns whether [pattern] contains unquoted second or millisecond pattern letters. */
    private fun hasSeconds(pattern: String): Boolean {
        var quoted = false
        for (c in pattern) {
            when (c) {
                '\'' -> quoted = !quoted
                's', 'S' -> if (!quoted) return true
            }
        }
        return false
    }

    private fun runOnMainThread(action: () -> Unit) {
        val main = Looper.getMainLooper()
        if (main == null || Looper.myLooper() == main) {
            action()
        } else {
            Handler(main).post(action)
        }
    }
}
