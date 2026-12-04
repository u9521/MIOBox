package u9521.mioBox.hook.components.launcher

import android.animation.Animator
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal
import u9521.mioBox.hook.kernel.ReloadPolicy
import java.lang.reflect.Method
import java.util.WeakHashMap

/**
 * com.zte.mifavor.launcher: hides the default launcher card from fallback Recents when a
 * third-party launcher owns the default home, without disturbing native drag tracking.
 *
 * Path A (verified against a16_launcher bytecode). ZTE patched
 * AbsSwipeUpHandler#handleNormalGestureEnd to call `RecentsView.snapToPage(1, ~350ms)`
 * (zte_feature_recent_snap_to_next) when swiping from home to Recents with more than one
 * page and destination page 0. That single native scroll already slides the list one page so
 * the latest valid card becomes centred. The home placeholder stays at page 0 while it is the
 * running task and is kept invisible through the whole 350ms scroll; once the scroll settles
 * (onPageEndTransition) we silently remove the home view and re-anchor the page without a
 * single pixel of jump.
 *
 * Do NOT patch createTaskDismissAnimation's ZTE 8th arg isGoingUp: flipping it would add a
 * second -1 page translation (translateTaskWhenDismissed) on top of ZTE's snapToPage(1),
 * producing the +2 page overshoot and the snap-back flicker.
 */
object HideDefaultHomeInRecents : FeaturePlugin<ConfigSnapshot> {
    private const val CLASS_RECENTS_VIEW = "com.android.quickstep.views.RecentsView"
    private const val CLASS_FALLBACK_RECENTS_VIEW = "com.android.quickstep.fallback.FallbackRecentsView"
    private const val CLASS_TASK_VIEW = "com.android.quickstep.views.TaskView"
    private const val PKG_ANDROID = "android"
    private const val RESOLVER_ACTIVITY = "com.android.internal.app.ResolverActivity"
    private const val ACTIVITY_TYPE_HOME = 2
    private const val HOME_TTL_MS = 2000L

    override val id: String = "HideDefaultHomeInRecents"
    override val reloadPolicy: ReloadPolicy = ReloadPolicy.HOT
    override val configSpec: ConfigSpec<ConfigSnapshot> =
        KeyedConfigSpec(Keys.Launcher.hideDefaultHomeInRecents)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Launcher.hideDefaultHomeInRecents]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Launcher.hideDefaultHomeInRecents]) return
        val cl = ctx.classLoader

        val fallbackStartHome = HookHelpers.methodsNamed(cl, CLASS_FALLBACK_RECENTS_VIEW, "onGestureAnimationStartOnHome")
            .firstOrNull { it.parameterCount == 1 }
        val fallbackPrepareEnd = HookHelpers.methodsNamed(cl, CLASS_FALLBACK_RECENTS_VIEW, "onPrepareGestureEndAnimation")
            .firstOrNull { it.parameterCount == 3 }
        val fallbackGestureEnd = HookHelpers.methodsNamed(cl, CLASS_FALLBACK_RECENTS_VIEW, "onGestureAnimationEnd")
            .firstOrNull { it.parameterCount == 0 }
        val fallbackSetCurrentTask = HookHelpers.methodsNamed(cl, CLASS_FALLBACK_RECENTS_VIEW, "setCurrentTask")
            .firstOrNull { it.parameterCount == 1 && it.parameterTypes[0] == Int::class.javaPrimitiveType }
        val fallbackSetRunningTaskHidden = HookHelpers.methodsNamed(cl, CLASS_FALLBACK_RECENTS_VIEW, "setRunningTaskHidden")
            .firstOrNull { it.parameterCount == 1 && it.parameterTypes[0] == Boolean::class.javaPrimitiveType }
        val fallbackApply = HookHelpers.method(cl, CLASS_FALLBACK_RECENTS_VIEW, "applyLoadPlan", List::class.java)
        val fallbackStub = HookHelpers.methodsNamed(cl, CLASS_FALLBACK_RECENTS_VIEW, "shouldAddStubTaskView")
            .firstOrNull { it.parameterCount == 1 }

        val baseStart = HookHelpers.methodsNamed(cl, CLASS_RECENTS_VIEW, "onGestureAnimationStart")
            .firstOrNull { it.parameterCount == 1 }
        val baseSetRunningTaskHidden = HookHelpers.method(
            cl, CLASS_RECENTS_VIEW, "setRunningTaskHidden", Boolean::class.javaPrimitiveType!!,
        )
        val baseSetRunningTaskHiddenKeepThumb = HookHelpers.method(
            cl, CLASS_RECENTS_VIEW, "setRunningTaskHiddenKeepThumbnailInvisible", Boolean::class.javaPrimitiveType!!,
        )
        val baseApplyAttachAlpha = HookHelpers.methodsNamed(cl, CLASS_RECENTS_VIEW, "applyAttachAlpha")
            .firstOrNull { it.parameterCount == 0 }
        val baseSetTasksTitleHidden = HookHelpers.method(
            cl, CLASS_RECENTS_VIEW, "setTasksTitleHidden", Boolean::class.javaPrimitiveType!!,
        )
        val baseApply = HookHelpers.method(cl, CLASS_RECENTS_VIEW, "applyLoadPlan", List::class.java)
        val baseStub = HookHelpers.methodsNamed(cl, CLASS_RECENTS_VIEW, "shouldAddStubTaskView")
            .firstOrNull { it.parameterCount == 1 }
        val baseOnPageEnd = HookHelpers.methodsNamed(cl, CLASS_RECENTS_VIEW, "onPageEndTransition")
            .firstOrNull { it.parameterCount == 0 }
        val recentsReset = HookHelpers.methodsNamed(cl, CLASS_RECENTS_VIEW, "reset")
            .firstOrNull { it.parameterCount == 0 }

        val taskViewOnRecycle = HookHelpers.methodsNamed(cl, CLASS_TASK_VIEW, "onRecycle")
            .firstOrNull { it.parameterCount == 0 }
        val taskViewSetThumbnailVisibility = HookHelpers.method(
            cl, CLASS_TASK_VIEW, "setThumbnailVisibility", Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!,
        )

        val fallbackCls = HookHelpers.clazz(cl, CLASS_FALLBACK_RECENTS_VIEW)
        val recentsCls = HookHelpers.clazz(cl, CLASS_RECENTS_VIEW)
        val taskViewCls = HookHelpers.clazz(cl, CLASS_TASK_VIEW)

        if (fallbackStartHome == null || fallbackPrepareEnd == null || fallbackSetCurrentTask == null ||
            fallbackSetRunningTaskHidden == null || baseOnPageEnd == null
        ) {
            HookLog.w(id, "target_method_miss target=$CLASS_FALLBACK_RECENTS_VIEW")
            return
        }

        val baseSetSnapshotViewVisible = if (recentsCls != null && taskViewCls != null) {
            HookHelpers.findMethod(recentsCls, "setSnapshotViewVisible", taskViewCls, Int::class.javaPrimitiveType!!)
        } else {
            null
        }

        // Every hooked method and the reflective re-anchor call points are deoptimized so ART
        // inlining cannot bypass the interceptors.
        Deopt.methods(
            ctx.module, cl, CLASS_FALLBACK_RECENTS_VIEW,
            "onGestureAnimationStartOnHome", "onPrepareGestureEndAnimation", "onGestureAnimationEnd",
            "applyLoadPlan", "shouldAddStubTaskView", "setCurrentTask", "setRunningTaskHidden",
        )
        val recentsDeoptNames = listOfNotNull(
            "applyLoadPlan",
            "shouldAddStubTaskView",
            "onPageEndTransition",
            "reset",
            baseStart?.name,
            baseSetRunningTaskHidden?.name,
            baseSetRunningTaskHiddenKeepThumb?.name,
            baseApplyAttachAlpha?.name,
            baseSetTasksTitleHidden?.name,
            baseSetSnapshotViewVisible?.name,
        ).distinct().toTypedArray()
        Deopt.methods(ctx.module, cl, CLASS_RECENTS_VIEW, *recentsDeoptNames)
        if (taskViewCls != null) {
            val taskViewDeoptNames = listOfNotNull(
                taskViewOnRecycle?.name,
                taskViewSetThumbnailVisibility?.name,
                "setAttachAlpha",
                "setTitleHidden",
                "setTitleAlpha",
            ).distinct().toTypedArray()
            Deopt.methods(ctx.module, cl, CLASS_TASK_VIEW, *taskViewDeoptNames)
        }

        val refs = Refs(
            getHomeTaskView = fallbackCls?.let { HookHelpers.findMethod(it, "getHomeTaskView") },
            getTaskViewByTaskId = recentsCls?.let { HookHelpers.findMethod(it, "getTaskViewByTaskId", Int::class.javaPrimitiveType!!) },
            setCurrentTask = fallbackSetCurrentTask,
            setRunningTaskHiddenBase = baseSetRunningTaskHidden,
            setSnapshotViewVisible = baseSetSnapshotViewVisible,
            setThumbnailVisibility = taskViewSetThumbnailVisibility,
            updateEmptyMessage = recentsCls?.let { HookHelpers.findMethod(it, "updateEmptyMessage") },
            updateScrollSynchronously = recentsCls?.let { HookHelpers.findMethod(it, "updateScrollSynchronously") },
            updateTaskSize = recentsCls?.let { HookHelpers.findMethod(it, "updateTaskSize") },
            setCurrentPage = recentsCls?.let { HookHelpers.findMethod(it, "setCurrentPage", Int::class.javaPrimitiveType!!) },
            getTaskViewCount = recentsCls?.let { HookHelpers.findMethod(it, "getTaskViewCount") },
            fallbackApply = fallbackApply,
        )
        val state = PluginState(refs)
        ctx.onDispose { state.dispose() }

        // Hook 1: mark the drag phase before proceed so a synchronous applyLoadPlan triggered
        // inside onGestureAnimationStartOnHome is not treated as IDLE; record the home task id
        // after proceed (mHomeTask is populated only then).
        ctx.hook(fallbackStartHome).intercept { chain ->
            val owner = chain.thisObject
            state.beginDragging(owner)
            try {
                chain.proceed()
            } catch (t: Throwable) {
                state.resetState(owner)
                throw t
            }
            state.recordHomeTaskId(owner, state.readHomeTaskId(owner))
            null
        }

        // Hook 1b: gestures launched from a real app enter onGestureAnimationStart directly without
        // onGestureAnimationStartOnHome, so phase is not DRAGGING; clear any stale SETTLING/home
        // state before the gesture starts so real apps are never guarded.
        baseStart?.let { method ->
            ctx.hook(method).intercept { chain ->
                val owner = chain.thisObject
                if (state.phaseOf(owner) != GesturePhase.DRAGGING) {
                    state.resetState(owner)
                }
                chain.proceed()
            }
        }

        // Hook 2: after the native prepare-end runs (leaving createTaskDismissAnimation with
        // isGoingUp=false untouched), mark SETTLING when the gesture targets Recents with a home
        // task present. ZTE's own snapToPage(1) now drives the smooth scroll; we only guard the
        // hidden home card through it and clean up once the scroll settles.
        ctx.hook(fallbackPrepareEnd).intercept { chain ->
            val owner = chain.thisObject
            val endTarget = chain.args.getOrNull(1)
            chain.proceed()
            if (state.isRecentsTarget(endTarget)) {
                val id = state.currentHomeTaskId(owner)
                if (id != null) state.markSettling(owner, id)
            }
            null
        }

        // Hook 3a: keep the running home card hidden across DRAGGING (before
        // onPrepareGestureEndAnimation) and SETTLING. AbsSwipeUpHandler calls
        // setRunningTaskHiddenKeepThumbnailInvisible(false) while still in DRAGGING, which would
        // otherwise restore mRunningTaskAttachAlpha=1f and mark SnapshotView INVISIBLE(4).
        listOfNotNull(
            fallbackSetRunningTaskHidden,
            baseSetRunningTaskHidden,
            baseSetRunningTaskHiddenKeepThumb,
        ).forEach { method ->
            ctx.hook(method).intercept { chain ->
                val owner = chain.thisObject
                val flag = chain.args.getOrNull(0) as? Boolean
                if (flag == false && state.isGuardingHome(owner)) {
                    val patched = chain.args.toMutableList()
                    patched[0] = true
                    chain.proceed(patched.toTypedArray())
                } else {
                    chain.proceed()
                }
            }
        }

        // Hook 3c: prevent attach-alpha animations from pulling the guarded home card back to 1f.
        baseApplyAttachAlpha?.let { method ->
            ctx.hook(method).intercept { chain ->
                chain.proceed()
                val owner = chain.thisObject
                if (state.isGuardingHome(owner)) {
                    state.hideHomeAttachAlpha(owner)
                }
                null
            }
        }

        // Hook 3d: AbsSwipeUpHandler calls setTasksTitleHidden(false) right after
        // setRunningTaskHiddenKeepThumbnailInvisible(false); let non-home cards fade in normally
        // while keeping the guarded home card's icon and title hidden.
        baseSetTasksTitleHidden?.let { method ->
            ctx.hook(method).intercept { chain ->
                chain.proceed()
                val owner = chain.thisObject
                val flag = chain.args.getOrNull(0) as? Boolean
                if (flag == false && state.isGuardingHome(owner)) {
                    state.hideHomeTitle(owner)
                }
                null
            }
        }

        // Hook 3b: the 150ms createTaskDismissAnimation timer calls setCurrentTask(-1), which
        // clears mHomeTask and would let the home card reappear mid-scroll. Defer it until
        // finishSettling has removed the view.
        ctx.hook(fallbackSetCurrentTask).intercept { chain ->
            val owner = chain.thisObject
            val task = chain.args.getOrNull(0)
            if (task == -1 && state.phaseOf(owner) == GesturePhase.SETTLING) {
                null
            } else {
                chain.proceed()
            }
        }

        // Hook 4a: Fallback applyLoadPlan drives the phase; SETTLING defers the plan so an async
        // reload cannot interrupt the snap or re-append mHomeTask.
        fallbackApply?.let { method ->
            ctx.hook(method).intercept { chain ->
                val owner = chain.thisObject
                val arg = chain.args.getOrNull(0)
                when (state.phaseOf(owner)) {
                    GesturePhase.DRAGGING -> chain.proceed()
                    GesturePhase.SETTLING -> {
                        state.deferPlan(owner, state.safeFilter(owner, arg) ?: (arg as? List<*>))
                        null
                    }
                    GesturePhase.IDLE -> {
                        val filtered = state.safeFilter(owner, arg)
                        state.safeClearHomeTask(owner)
                        state.beginApplyLoadPlan()
                        try {
                            if (filtered != null) chain.proceed(arrayOf<Any?>(filtered)) else chain.proceed()
                        } finally {
                            state.endApplyLoadPlan()
                        }
                    }
                }
            }
        }

        // Hook 4b: base applyLoadPlan reached via fallback super, or a plain recents view.
        baseApply?.let { method ->
            ctx.hook(method).intercept { chain ->
                val owner = chain.thisObject
                if (state.inApplyLoadPlan || state.phaseOf(owner) != GesturePhase.IDLE) {
                    return@intercept chain.proceed()
                }
                val filtered = state.safeFilter(owner, chain.args.getOrNull(0))
                state.beginApplyLoadPlan()
                try {
                    if (filtered != null) chain.proceed(arrayOf<Any?>(filtered)) else chain.proceed()
                } finally {
                    state.endApplyLoadPlan()
                }
            }
        }

        // Hook 4c: suppress only IDLE load-plan home stubs; never during DRAGGING, so the native
        // hidden placeholder keeps tracking the finger.
        listOfNotNull(baseStub, fallbackStub).forEach { method ->
            ctx.hook(method).intercept { chain ->
                if (state.shouldBlockStub(chain.thisObject, chain.args.getOrNull(0))) false else chain.proceed()
            }
        }

        // Hook 5: main closure point. After the native page transition finishes (mCurrentPage is
        // the new page and the scroller is finished), silently remove the home view and re-anchor
        // with zero pixel jump.
        ctx.hook(baseOnPageEnd).intercept { chain ->
            chain.proceed()
            state.onPageEnd(chain.thisObject)
            null
        }

        // Hook 6: fallback closure when no snapToPage happened (0 background tasks / already in
        // place) and onPageEndTransition never fires; if the scroll is still running, keep
        // SETTLING and let onPageEndTransition finish it.
        fallbackGestureEnd?.let { method ->
            ctx.hook(method).intercept { chain ->
                chain.proceed()
                state.afterGestureEnd(chain.thisObject)
                null
            }
        }

        // Hook 7: leaving Recents / going home clears any stale phase and never replays a plan.
        recentsReset?.let { method ->
            ctx.hook(method).intercept { chain ->
                state.resetState(chain.thisObject)
                chain.proceed()
            }
        }

        // Hook 8: baseline pool hygiene so no recycled TaskView enters mTaskViewPool with an
        // INVISIBLE/GONE snapshot view.
        if (taskViewOnRecycle != null && taskViewSetThumbnailVisibility != null) {
            ctx.hook(taskViewOnRecycle).intercept { chain ->
                chain.proceed()
                runCatching { taskViewSetThumbnailVisibility.invoke(chain.thisObject, View.VISIBLE, -1) }
                null
            }
        }
    }

    private enum class GesturePhase { IDLE, DRAGGING, SETTLING }

    /** Reflection handles used by the re-anchor; nullable so a missing target degrades safely. */
    private class Refs(
        val getHomeTaskView: Method?,
        val getTaskViewByTaskId: Method?,
        val setCurrentTask: Method?,
        val setRunningTaskHiddenBase: Method?,
        val setSnapshotViewVisible: Method?,
        val setThumbnailVisibility: Method?,
        val updateEmptyMessage: Method?,
        val updateScrollSynchronously: Method?,
        val updateTaskSize: Method?,
        val setCurrentPage: Method?,
        val getTaskViewCount: Method?,
        val fallbackApply: Method?,
    )

    private class ViewState {
        var phase: GesturePhase = GesturePhase.IDLE
        var pendingPlan: List<*>? = null
        var homeTaskId: Int? = null
    }

    /** Per-view gesture state plus the per-thread applyLoadPlan marker and reflection cache. */
    private class PluginState(private val refs: Refs) {
        private val lock = Any()
        private val views = WeakHashMap<Any, ViewState>()
        private val listMethods = HashMap<Class<*>, Method?>()
        private val applyLoadPlanDepth = ThreadLocal<Int>()

        @Volatile
        private var disposed = false

        @Volatile
        private var cachedHome: ComponentName? = null

        @Volatile
        private var cachedHomeAt = 0L

        @Volatile
        private var loggedError = false

        val inApplyLoadPlan: Boolean
            get() = (applyLoadPlanDepth.get() ?: 0) > 0

        fun dispose() {
            disposed = true
            synchronized(lock) {
                views.clear()
                listMethods.clear()
            }
        }

        fun peek(owner: Any?): ViewState? {
            if (disposed || owner == null) return null
            return synchronized(lock) { views[owner] }
        }

        private fun stateFor(owner: Any?): ViewState? {
            if (disposed || owner == null) return null
            return synchronized(lock) { views.getOrPut(owner) { ViewState() } }
        }

        fun phaseOf(owner: Any?): GesturePhase = peek(owner)?.phase ?: GesturePhase.IDLE

        fun beginDragging(owner: Any?) {
            stateFor(owner)?.let {
                it.phase = GesturePhase.DRAGGING
                it.pendingPlan = null
                it.homeTaskId = null
            }
        }

        fun recordHomeTaskId(owner: Any?, id: Int?) {
            if (id == null) return
            stateFor(owner)?.homeTaskId = id
        }

        fun currentHomeTaskId(owner: Any?): Int? =
            peek(owner)?.homeTaskId ?: readHomeTaskId(owner)

        fun isGuardingHome(owner: Any?): Boolean {
            val phase = phaseOf(owner)
            return phase == GesturePhase.SETTLING ||
                (phase == GesturePhase.DRAGGING && currentHomeTaskId(owner) != null)
        }

        fun hideHomeAttachAlpha(owner: Any?) {
            val target = owner ?: return
            val homeView = findHomeView(target, currentHomeTaskId(target)) ?: return
            invokeOne(homeView, "setAttachAlpha", 0f)
        }

        fun hideHomeTitle(owner: Any?) {
            val target = owner ?: return
            val homeView = findHomeView(target, currentHomeTaskId(target)) ?: return
            cancelTitleAnimator(homeView)
            invokeOne(homeView, "setTitleHidden", true)
            invokeOne(homeView, "setTitleAlpha", 0f)
        }

        fun markSettling(owner: Any?, id: Int?) {
            stateFor(owner)?.let {
                it.phase = GesturePhase.SETTLING
                if (id != null) it.homeTaskId = id
            }
        }

        fun deferPlan(owner: Any?, plan: List<*>?) {
            stateFor(owner)?.pendingPlan = plan
        }

        fun resetState(owner: Any?) {
            if (disposed || owner == null) return
            synchronized(lock) { views.remove(owner) }
        }

        fun beginApplyLoadPlan() {
            applyLoadPlanDepth.set((applyLoadPlanDepth.get() ?: 0) + 1)
        }

        fun endApplyLoadPlan() {
            val depth = (applyLoadPlanDepth.get() ?: 1) - 1
            if (depth <= 0) applyLoadPlanDepth.remove() else applyLoadPlanDepth.set(depth)
        }

        /** Hook 6 closure: finish now if the scroll already settled, else let onPageEndTransition win. */
        fun afterGestureEnd(owner: Any?) {
            val view = peek(owner) ?: return
            when (view.phase) {
                GesturePhase.SETTLING -> if (scrollSettled(owner)) finishSettling(owner)
                GesturePhase.DRAGGING -> resetState(owner)
                GesturePhase.IDLE -> {}
            }
        }

        /** Hook 5 closure. */
        fun onPageEnd(owner: Any?) {
            if (phaseOf(owner) == GesturePhase.SETTLING) finishSettling(owner)
        }

        private fun scrollSettled(owner: Any?): Boolean {
            val scroller = HookHelpers.getField(owner, "mScroller")
            val finished = runCatching {
                scroller?.javaClass?.getMethod("isFinished")?.invoke(scroller) as? Boolean
            }.getOrNull() ?: true
            val nextPage = (HookHelpers.getField(owner, "mNextPage") as? Int) ?: -2
            return finished && nextPage == -2
        }

        /**
         * Remove the home view and re-anchor the currently centred card without a pixel jump.
         * Mirrors RecentsView.AnonymousClass23#onEnd non-grid cleanup: remove -> re-layout ->
         * setCurrentPage(shifted page), all before the next frame.
         */
        private fun finishSettling(owner: Any?) {
            val target = owner ?: return
            val view = peek(target) ?: return
            if (view.phase != GesturePhase.SETTLING) return

            val pendingPlan = view.pendingPlan
            // Go IDLE first so any re-entrant onPageEndTransition / setCurrentTask call passes
            // straight through instead of recursing into this cleanup.
            view.phase = GesturePhase.IDLE
            view.pendingPlan = null

            try {
                val group = target as? ViewGroup
                val homeView = findHomeView(target, view.homeTaskId)
                if (homeView != null && group != null) {
                    val homeIndex = group.indexOfChild(homeView)
                    val oldPage = (HookHelpers.getField(target, "mCurrentPage") as? Int) ?: 0
                    val newPage = if (homeIndex in 0..oldPage) maxOf(0, oldPage - 1) else oldPage

                    // Restore visuals, title, and snapshot visibility before recycling so the
                    // TaskViewPool is not polluted with an invisible/hidden view.
                    restoreHomeViewVisuals(target, homeView)

                    // removeViewInLayout -> onViewRemoved -> clearAndRecycleTaskView (count--, pool).
                    runCatching { group.removeViewInLayout(homeView) }
                    removeFromTopRowSet(target, homeView)

                    // Re-layout the remaining children (page indices shift) and recompute scrolls,
                    // then re-anchor to the shifted page: the centred card does not move.
                    runCatching { refs.updateTaskSize?.invoke(target) }
                    runCatching { refs.updateScrollSynchronously?.invoke(target) }
                    runCatching { refs.setCurrentPage?.invoke(target, newPage) }
                }

                // Clear the home task and release the running-task visibility.
                HookHelpers.setField(target, "mHomeTask", null)
                runCatching { refs.setCurrentTask?.invoke(target, -1) }
                runCatching { refs.setRunningTaskHiddenBase?.invoke(target, false) }
                if (((refs.getTaskViewCount?.invoke(target) as? Int) ?: 0) == 0) {
                    runCatching { refs.updateEmptyMessage?.invoke(target) }
                }
            } catch (t: Throwable) {
                logUnexpected("finishSettling", t)
            } finally {
                view.homeTaskId = null
                if (pendingPlan != null) replay(target, pendingPlan)
            }
        }

        private fun restoreHomeViewVisuals(owner: Any, homeView: View) {
            cancelTitleAnimator(homeView)
            runCatching { homeView.alpha = 1f }
            runCatching { homeView.visibility = View.VISIBLE }
            invokeOne(homeView, "setAttachAlpha", 1f)
            invokeOne(homeView, "setTitleHidden", false)
            invokeOne(homeView, "setTitleAlpha", 1f)
            runCatching { refs.setSnapshotViewVisible?.invoke(owner, homeView, View.VISIBLE) }
            runCatching { refs.setThumbnailVisibility?.invoke(homeView, View.VISIBLE, -1) }
        }

        private fun cancelTitleAnimator(homeView: View) {
            runCatching { (HookHelpers.getField(homeView, "mTitleAnimator") as? Animator)?.cancel() }
        }

        private fun findHomeView(owner: Any, homeTaskId: Int?): View? {
            if (homeTaskId != null) {
                (runCatching { refs.getTaskViewByTaskId?.invoke(owner, homeTaskId) }.getOrNull() as? View)?.let { return it }
            }
            return runCatching { refs.getHomeTaskView?.invoke(owner) }.getOrNull() as? View
        }

        private fun removeFromTopRowSet(owner: Any, homeView: View) {
            runCatching {
                val topRow = HookHelpers.getField(owner, "mTopRowIdSet") ?: return
                val taskViewId = invokeZeroArg(homeView, "getTaskViewId") as? Int ?: return
                topRow.javaClass.getMethod("remove", Int::class.javaPrimitiveType!!).invoke(topRow, taskViewId)
            }
        }

        private fun replay(owner: Any?, plan: List<*>) {
            val method = refs.fallbackApply ?: return
            runCatching { method.invoke(owner, plan) }
                .onFailure { HookLog.w(id, "replay_applyLoadPlan_failed", it) }
        }

        private fun invokeOne(target: Any, name: String, value: Any?) {
            runCatching {
                val m = target.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 1 } ?: return
                m.isAccessible = true
                m.invoke(target, value)
            }
        }

        fun isRecentsTarget(target: Any?): Boolean {
            val name = (target as? Enum<*>)?.name
            return name == "RECENTS" || target?.toString()?.substringAfterLast('.') == "RECENTS"
        }

        /** Returns a filtered copy when a default-home group was removed, otherwise null. */
        fun filterLoadPlan(owner: Any?, arg: Any?): List<*>? {
            if (disposed) return null
            val list = arg as? List<*> ?: return null
            if (list.isEmpty()) return null
            val context = (owner as? View)?.context
            val homeComponent = defaultHomeComponent(context)
            val homeTaskId = readHomeTaskId(owner)
            val kept = ArrayList<Any?>(list.size)
            var changed = false
            for (item in list) {
                if (item != null && isDefaultHomeGroupTask(item, homeComponent, homeTaskId)) {
                    changed = true
                } else {
                    kept.add(item)
                }
            }
            return if (changed) kept else null
        }

        fun clearHomeTask(owner: Any?) {
            HookHelpers.setField(owner, "mHomeTask", null)
        }

        fun isDefaultHomeGroupInfo(owner: Any?, arg: Any?): Boolean {
            if (disposed) return false
            val taskInfos = taskInfosOf(arg) ?: return false
            if (taskInfos.isEmpty()) return false
            val context = (owner as? View)?.context
            val homeComponent = defaultHomeComponent(context)
            val homeTaskId = readHomeTaskId(owner)
            return taskInfos.all { isHomeTaskInfo(it, homeComponent, homeTaskId) }
        }

        fun safeFilter(owner: Any?, arg: Any?): List<*>? = try {
            filterLoadPlan(owner, arg)
        } catch (t: Throwable) {
            logUnexpected("applyLoadPlan_filter", t)
            null
        }

        fun safeClearHomeTask(owner: Any?) {
            try {
                clearHomeTask(owner)
            } catch (t: Throwable) {
                logUnexpected("applyLoadPlan_clear_home", t)
            }
        }

        fun shouldBlockStub(owner: Any?, arg: Any?): Boolean = try {
            // Only suppress stubs materialised from an IDLE load plan; during a drag the native
            // hidden placeholder must be created so the finger tracks empty space, not the latest task.
            inApplyLoadPlan &&
                peek(owner)?.phase == GesturePhase.IDLE &&
                isDefaultHomeGroupInfo(owner, arg)
        } catch (t: Throwable) {
            logUnexpected("shouldAddStubTaskView", t)
            false
        }

        private fun logUnexpected(stage: String, t: Throwable) {
            if (!loggedError) {
                loggedError = true
                HookLog.w(id, "degrade stage=$stage; skip filtering", t)
            }
        }

        fun readHomeTaskId(owner: Any?): Int? {
            val task = HookHelpers.getField(owner, "mHomeTask") ?: return null
            val key = HookHelpers.getField(task, "key") ?: return null
            return HookHelpers.getField(key, "id") as? Int
        }

        private fun isDefaultHomeGroupTask(groupTask: Any, homeComponent: ComponentName?, homeTaskId: Int?): Boolean {
            val tasks = tasksOf(groupTask)
            return !tasks.isNullOrEmpty() && tasks.all { isHomeTask(it, homeComponent, homeTaskId) }
        }

        private fun tasksOf(groupTask: Any): List<Any>? {
            // GroupTask#getTasks() is unobfuscated; use it first, then fall back to a shape match.
            val viaGetTasks = runCatching {
                groupTask.javaClass.getMethod("getTasks").apply { isAccessible = true }.invoke(groupTask) as? List<*>
            }.getOrNull()
            val result = viaGetTasks ?: listMethod(groupTask.javaClass)?.let { method ->
                runCatching { method.invoke(groupTask) as? List<*> }.getOrNull()
            } ?: return null
            return result.filterNotNull()
        }

        private fun taskInfosOf(info: Any?): List<Any>? {
            if (info == null) return null
            val method = listMethod(info.javaClass) ?: return null
            val result = runCatching { method.invoke(info) as? List<*> }.getOrNull() ?: return null
            return result.filterNotNull()
        }

        /** A grouped info is home when every TaskInfo reports a home id/type/intent/component. */
        private fun isHomeTaskInfo(taskInfo: Any, homeComponent: ComponentName?, homeTaskId: Int?): Boolean {
            val taskId = HookHelpers.getField(taskInfo, "taskId") as? Int
            if (homeTaskId != null && taskId == homeTaskId) return true

            val activityType = (invokeZeroArg(taskInfo, "getActivityType") as? Int)
                ?: (HookHelpers.getField(taskInfo, "topActivityType") as? Int)
                ?: activityTypeFromConfiguration(taskInfo)
            if (activityType == ACTIVITY_TYPE_HOME) return true

            val baseIntent = HookHelpers.getField(taskInfo, "baseIntent") as? Intent
            if (isHomeIntent(baseIntent)) return true
            if (homeComponent != null) {
                if (baseIntent?.component == homeComponent) return true
                if ((HookHelpers.getField(taskInfo, "topActivity") as? ComponentName) == homeComponent) return true
                if ((HookHelpers.getField(taskInfo, "realActivity") as? ComponentName) == homeComponent) return true
            }
            return false
        }

        private fun activityTypeFromConfiguration(taskInfo: Any): Int? {
            val configuration = HookHelpers.getField(taskInfo, "configuration")
            val windowConfiguration = HookHelpers.getField(configuration, "windowConfiguration")
            return windowConfiguration?.let { invokeZeroArg(it, "getActivityType") as? Int }
        }

        /** A Task is home by id, by a HOME base intent, or by matching the resolved default home. */
        private fun isHomeTask(task: Any, homeComponent: ComponentName?, homeTaskId: Int?): Boolean {
            val key = HookHelpers.getField(task, "key") ?: return false
            val id = HookHelpers.getField(key, "id") as? Int
            if (homeTaskId != null && id == homeTaskId) return true
            val baseIntent = HookHelpers.getField(key, "baseIntent") as? Intent
            if (isHomeIntent(baseIntent)) return true
            if (homeComponent != null) {
                if (invokeZeroArg(key, "getComponent") == homeComponent) return true
                if (invokeZeroArg(task, "getTopComponent") == homeComponent) return true
            }
            return false
        }

        private fun isHomeIntent(intent: Intent?): Boolean =
            intent != null &&
                intent.action == Intent.ACTION_MAIN &&
                intent.categories?.contains(Intent.CATEGORY_HOME) == true

        /**
         * Resolves the current default HOME component with a short TTL, ignoring the resolver
         * activity so an unset home never matches everything.
         */
        fun defaultHomeComponent(context: Context?): ComponentName? {
            val now = SystemClock.uptimeMillis()
            if (cachedHomeAt != 0L && now - cachedHomeAt < HOME_TTL_MS) return cachedHome
            cachedHomeAt = now
            if (context == null) return cachedHome
            val resolved = runCatching {
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                val info = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                val activityInfo = info?.activityInfo
                if (activityInfo == null) null else ComponentName(activityInfo.packageName, activityInfo.name)
            }.getOrNull() ?: return cachedHome
            if (resolved.packageName == PKG_ANDROID && resolved.className == RESOLVER_ACTIVITY) return cachedHome
            cachedHome = resolved
            return cachedHome
        }

        private fun listMethod(cls: Class<*>): Method? = synchronized(lock) {
            if (listMethods.containsKey(cls)) return listMethods[cls]
            val method = cls.methods.firstOrNull {
                it.parameterCount == 0 && it.returnType == List::class.java && !it.isBridge && !it.isSynthetic
            }?.apply { isAccessible = true }
            listMethods[cls] = method
            method
        }

        private fun invokeZeroArg(target: Any, name: String): Any? =
            runCatching { target.javaClass.getMethod(name).apply { isAccessible = true }.invoke(target) }.getOrNull()
    }
}
