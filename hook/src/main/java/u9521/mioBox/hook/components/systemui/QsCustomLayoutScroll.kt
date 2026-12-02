package u9521.mioBox.hook.components.systemui

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ScrollView
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.FeatureContext
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.abs

private const val QUICK_SETTINGS_CONTROLLER_CLASS = "com.android.systemui.shade.QuickSettingsControllerImpl"
private const val NON_INTERCEPTING_SCROLL_VIEW_CLASS = "com.android.systemui.qs.NonInterceptingScrollView"

/**
 * Fixes Redmagic/ZTE SystemUI Quick Settings scroll interception when QS tiles overflow.
 *
 * Enforces a 3-way vertical gesture boundary on expanded classic QS:
 * 1. `scrollY > 0` (`canScrollVertically(-1)`): downward swipes scroll back toward top without parent interception.
 * 2. `scrollY == 0` (`!canScrollVertically(-1)`): downward swipes hand off to `QuickSettingsController` for overscroll & jelly spring-back.
 * 3. Bottom (`!canScrollVertically(1)`): upward swipes hand off to `QuickSettingsController` to collapse QS.
 */
internal fun installQsScrollHooks(ctx: FeatureContext, scope: String) {
    QsScrollHookSession(scope).install(ctx)
}

private class QsScrollHookSession(private val scope: String) {
    private class TouchState {
        var activePointerId: Int = MotionEvent.INVALID_POINTER_ID
        var downX: Float = 0f
        var downY: Float = 0f
        var initialScrollY: Int = 0
        var scrolledInGesture: Boolean = false
        var releasedForParent: Boolean = false
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val touchStates = WeakHashMap<ScrollView, TouchState>()
    private val qsScrollFieldCache = HashMap<Class<*>, Field?>()
    private val controlCenterMethodCache = HashMap<Class<*>, Method?>()
    private val panelLoc = ThreadLocal.withInitial { IntArray(2) }
    private val scrollLoc = ThreadLocal.withInitial { IntArray(2) }

    @Volatile
    private var expandedQsScrollViewId: Int = View.NO_ID

    private var qscExpandedMethod: Method? = null
    private var qscExpandedField: Field? = null
    private var qscSplitShadeField: Field? = null
    private var qscControlPanelField: Field? = null
    private var qscQsField: Field? = null
    private var qscPanelViewField: Field? = null

    private var svDownYField: Field? = null
    private var svPreventingInterceptField: Field? = null
    private var svTouchSlopField: Field? = null

    fun install(ctx: FeatureContext) {
        ctx.onDispose {
            postOrRunOnMain(mainHandler) { touchStates.clear() }
            synchronized(qsScrollFieldCache) { qsScrollFieldCache.clear() }
            synchronized(controlCenterMethodCache) { controlCenterMethodCache.clear() }
        }
        installQuickSettingsControllerHooks(ctx)
        installScrollViewHooks(ctx)
    }

    private fun installQuickSettingsControllerHooks(ctx: FeatureContext) {
        val cl = ctx.classLoader
        val qscCls = HookHelpers.clazz(cl, QUICK_SETTINGS_CONTROLLER_CLASS)
        if (qscCls == null) {
            HookLog.w(scope, "missing_class name=$QUICK_SETTINGS_CONTROLLER_CLASS")
            return
        }

        qscExpandedMethod = findMethod(qscCls, "getExpanded")
        qscExpandedField = findField(qscCls, "mExpanded")
        if (qscExpandedMethod == null && qscExpandedField == null) {
            HookLog.w(scope, "missing_member target=$QUICK_SETTINGS_CONTROLLER_CLASS#getExpanded/mExpanded")
            return
        }

        qscSplitShadeField = findField(qscCls, "mSplitShadeEnabled")
        qscControlPanelField = findField(qscCls, "mControlPanelController")
        qscQsField = findField(qscCls, "mQs")
        if (qscQsField == null) {
            HookLog.w(scope, "missing_field target=$QUICK_SETTINGS_CONTROLLER_CLASS#mQs")
            return
        }
        qscPanelViewField = findField(qscCls, "mPanelView")
        if (qscPanelViewField == null) {
            HookLog.w(scope, "missing_field target=$QUICK_SETTINGS_CONTROLLER_CLASS#mPanelView")
            return
        }

        val shouldIntercept = findMethod(
            qscCls,
            "shouldQuickSettingsIntercept",
            java.lang.Float.TYPE,
            java.lang.Float.TYPE,
            java.lang.Float.TYPE,
        )
        if (shouldIntercept == null) {
            HookLog.w(scope, "missing_method target=$QUICK_SETTINGS_CONTROLLER_CLASS#shouldQuickSettingsIntercept")
            return
        }

        ctx.hook(shouldIntercept).intercept { chain ->
            val skipIntercept = runCatching {
                val qsc = chain.thisObject ?: return@runCatching false
                val touchX = chain.getArg(0) as? Float ?: return@runCatching false
                val touchY = chain.getArg(1) as? Float ?: return@runCatching false
                val yDiff = chain.getArg(2) as? Float ?: return@runCatching false
                if (yDiff == 0f) return@runCatching false

                if (!isQsExpanded(qsc) || isSplitShade(qsc) || isControlCenterActive(qsc)) {
                    return@runCatching false
                }
                val scrollView = resolveQsScrollView(qsc) ?: return@runCatching false
                if (!scrollView.isAttachedToWindow || !scrollView.isShown) {
                    return@runCatching false
                }
                val panelView = qscPanelViewField?.get(qsc) as? View ?: return@runCatching false
                if (!isTouchInsideView(panelView, scrollView, touchX, touchY)) {
                    return@runCatching false
                }

                if (yDiff > 0f) {
                    scrollView.canScrollVertically(-1)
                } else {
                    scrollView.canScrollVertically(1)
                }
            }.onFailure {
                HookLog.w(scope, "qsc_should_intercept_failed", it)
            }.getOrDefault(false)

            if (skipIntercept) false else chain.proceed()
        }
    }

    private fun installScrollViewHooks(ctx: FeatureContext) {
        val cl = ctx.classLoader
        val svCls = HookHelpers.clazz(cl, NON_INTERCEPTING_SCROLL_VIEW_CLASS)
        if (svCls == null) {
            HookLog.w(scope, "missing_class name=$NON_INTERCEPTING_SCROLL_VIEW_CLASS")
            return
        }

        svDownYField = findField(svCls, "mDownY")
        svPreventingInterceptField = findField(svCls, "mPreventingIntercept")
        svTouchSlopField = findField(svCls, "mTouchSlop")

        val onIntercept = findMethod(svCls, "onInterceptTouchEvent", MotionEvent::class.java)
        if (onIntercept == null) {
            HookLog.w(scope, "missing_method target=$NON_INTERCEPTING_SCROLL_VIEW_CLASS#onInterceptTouchEvent")
        } else {
            ctx.hook(onIntercept).intercept { chain ->
                val view = chain.thisObject as? ScrollView
                val ev = chain.getArg(0) as? MotionEvent
                if (view == null || ev == null || !isTargetScrollView(view)) {
                    return@intercept chain.proceed()
                }
                handleScrollViewMotion(view, ev, isIntercept = true) { chain.proceed() }
            }
        }

        val onTouch = findMethod(svCls, "onTouchEvent", MotionEvent::class.java)
        if (onTouch == null) {
            HookLog.w(scope, "missing_method target=$NON_INTERCEPTING_SCROLL_VIEW_CLASS#onTouchEvent")
        } else {
            ctx.hook(onTouch).intercept { chain ->
                val view = chain.thisObject as? ScrollView
                val ev = chain.getArg(0) as? MotionEvent
                if (view == null || ev == null || !isTargetScrollView(view)) {
                    return@intercept chain.proceed()
                }
                handleScrollViewMotion(view, ev, isIntercept = false) { chain.proceed() }
            }
        }
    }

    private inline fun handleScrollViewMotion(
        view: ScrollView,
        ev: MotionEvent,
        isIntercept: Boolean,
        proceed: () -> Any?,
    ): Any? {
        val action = ev.actionMasked
        var releasedInTouch = false
        val overrideResult = runCatching {
            when (action) {
                MotionEvent.ACTION_DOWN -> {
                    if (isIntercept || touchStates[view] == null) {
                        resetStateOnDown(view, ev)
                    }
                    null
                }

                MotionEvent.ACTION_POINTER_UP -> {
                    touchStates[view]?.let { updatePointerUp(view, ev, it) }
                    null
                }

                MotionEvent.ACTION_MOVE -> handleMove(view, ev, fromIntercept = isIntercept)

                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL,
                    -> {
                    releasedInTouch = !isIntercept && touchStates.remove(view)?.releasedForParent == true
                    null
                }

                else -> null
            }
        }.onFailure {
            HookLog.w(scope, "scroll_view_touch_failed intercept=$isIntercept action=$action", it)
        }.getOrNull()

        if (overrideResult != null) return overrideResult

        val result = proceed()
        if (releasedInTouch && action == MotionEvent.ACTION_UP && result == false) {
            return true
        }
        if (action == MotionEvent.ACTION_MOVE) {
            runCatching {
                touchStates[view]?.let { state ->
                    if (view.scrollY != state.initialScrollY) {
                        state.scrolledInGesture = true
                    }
                }
            }
        }
        return result
    }

    private fun resetStateOnDown(view: ScrollView, ev: MotionEvent) {
        if (ev.pointerCount <= 0) return
        val state = TouchState().apply {
            activePointerId = ev.getPointerId(0)
            downX = ev.getX(0)
            downY = ev.getY(0)
            initialScrollY = view.scrollY
        }
        touchStates[view] = state
    }

    private fun updatePointerUp(view: ScrollView, ev: MotionEvent, state: TouchState) {
        val actionIndex = ev.actionIndex
        val pointerId = ev.getPointerId(actionIndex)
        if (pointerId != state.activePointerId || ev.pointerCount <= 1) return
        val newIndex = if (actionIndex == 0) 1 else 0
        state.activePointerId = ev.getPointerId(newIndex)
        state.downX = ev.getX(newIndex)
        state.downY = ev.getY(newIndex)
        setDownY(view, state.downY)
    }

    private fun handleMove(view: ScrollView, ev: MotionEvent, fromIntercept: Boolean): Boolean? {
        val state = touchStates[view] ?: return null
        if (view.scrollY != state.initialScrollY) {
            state.scrolledInGesture = true
        }
        // Consume empty-space MOVE in onTouchEvent so it does not bubble to NotificationPanelView
        // without DOWN; next frame's onInterceptTouchEvent sees FLAG_DISALLOW_INTERCEPT == false.
        val releaseReturn = !fromIntercept
        if (state.releasedForParent) {
            return releaseReturn
        }
        if (ev.pointerCount <= 0) return null

        val pointerIndex = ev.findPointerIndex(state.activePointerId)
        if (pointerIndex < 0) {
            state.activePointerId = ev.getPointerId(0)
            state.downX = ev.getX(0)
            state.downY = ev.getY(0)
            setDownY(view, state.downY)
            return null
        }

        val dx = ev.getX(pointerIndex) - state.downX
        val dy = ev.getY(pointerIndex) - state.downY
        val slop = touchSlopOf(view)
        if (abs(dy) <= slop || abs(dy) <= abs(dx)) {
            return null
        }

        if (dy > 0f) {
            if (view.canScrollVertically(-1)) {
                setPreventingIntercept(view, true)
                view.parent?.requestDisallowInterceptTouchEvent(true)
                state.scrolledInGesture = true
            } else if (!state.scrolledInGesture) {
                setPreventingIntercept(view, false)
                view.parent?.requestDisallowInterceptTouchEvent(false)
                state.releasedForParent = true
                return releaseReturn
            }
        } else {
            if (!view.canScrollVertically(1) && !state.scrolledInGesture) {
                setPreventingIntercept(view, false)
                view.parent?.requestDisallowInterceptTouchEvent(false)
                state.releasedForParent = true
                return releaseReturn
            } else if (view.canScrollVertically(1)) {
                setPreventingIntercept(view, true)
                view.parent?.requestDisallowInterceptTouchEvent(true)
                state.scrolledInGesture = true
            }
        }
        return null
    }

    private fun isQsExpanded(qsc: Any): Boolean =
        runCatching {
            qscExpandedMethod?.invoke(qsc) as? Boolean
                ?: qscExpandedField?.getBoolean(qsc)
                ?: false
        }.getOrDefault(false)

    private fun isSplitShade(qsc: Any): Boolean =
        runCatching { qscSplitShadeField?.getBoolean(qsc) ?: false }.getOrDefault(false)

    private fun isControlCenterActive(qsc: Any): Boolean {
        val controller = runCatching { qscControlPanelField?.get(qsc) }.getOrNull() ?: return false
        val cls = controller.javaClass
        val method = synchronized(controlCenterMethodCache) {
            if (controlCenterMethodCache.containsKey(cls)) {
                controlCenterMethodCache[cls]
            } else {
                (findMethod(cls, "getIsUseControlCenter") ?: findMethod(
                    cls,
                    "isUseControlCenter",
                )).also { controlCenterMethodCache[cls] = it }
            }
        } ?: return false
        return runCatching { method.invoke(controller) as? Boolean ?: false }.getOrDefault(false)
    }

    private fun resolveQsScrollView(qsc: Any): View? {
        val qs = runCatching { qscQsField?.get(qsc) }.getOrNull() ?: return null
        val cls = qs.javaClass
        val field = synchronized(qsScrollFieldCache) {
            if (qsScrollFieldCache.containsKey(cls)) {
                qsScrollFieldCache[cls]
            } else {
                findField(cls, "mQSPanelScrollView").also { qsScrollFieldCache[cls] = it }
            }
        } ?: return null
        return runCatching { field.get(qs) as? View }.getOrNull()
    }

    private fun isTouchInsideView(panelView: View, target: View, x: Float, y: Float): Boolean {
        if (target.width <= 0 || target.height <= 0) return false
        val pLoc = panelLoc.get() ?: return false
        val sLoc = scrollLoc.get() ?: return false
        panelView.getLocationInWindow(pLoc)
        target.getLocationInWindow(sLoc)
        val winX = pLoc[0] + x
        val winY = pLoc[1] + y
        return winX >= sLoc[0] &&
            winX < sLoc[0] + target.width &&
            winY >= sLoc[1] &&
            winY < sLoc[1] + target.height
    }

    private fun isTargetScrollView(view: ScrollView): Boolean {
        val id = resolveExpandedQsScrollViewId(view)
        return id != View.NO_ID && view.id == id && view.isAttachedToWindow && view.isShown
    }

    @SuppressLint("DiscouragedApi")
    private fun resolveExpandedQsScrollViewId(view: View): Int {
        val cached = expandedQsScrollViewId
        if (cached != View.NO_ID) return cached
        val resolved = view.resources.getIdentifier("expanded_qs_scroll_view", "id", view.context.packageName)
        if (resolved != 0) {
            expandedQsScrollViewId = resolved
            return resolved
        }
        return View.NO_ID
    }

    private fun touchSlopOf(view: ScrollView): Int =
        runCatching { svTouchSlopField?.getInt(view) }
            .getOrNull()
            ?: ViewConfiguration.get(view.context).scaledTouchSlop

    private fun setDownY(view: ScrollView, downY: Float) {
        runCatching { svDownYField?.setFloat(view, downY) }
    }

    private fun setPreventingIntercept(view: ScrollView, preventing: Boolean) {
        runCatching { svPreventingInterceptField?.setBoolean(view, preventing) }
    }

    private fun findMethod(cls: Class<*>, name: String, vararg params: Class<*>): Method? {
        var cur: Class<*>? = cls
        while (cur != null) {
            val found = runCatching {
                cur.getDeclaredMethod(name, *params).apply { isAccessible = true }
            }.getOrNull()
            if (found != null) return found
            cur = cur.superclass
        }
        return null
    }

    private fun findField(cls: Class<*>, name: String): Field? {
        var cur: Class<*>? = cls
        while (cur != null) {
            val found = runCatching {
                cur.getDeclaredField(name).apply { isAccessible = true }
            }.getOrNull()
            if (found != null) return found
            cur = cur.superclass
        }
        return null
    }
}
