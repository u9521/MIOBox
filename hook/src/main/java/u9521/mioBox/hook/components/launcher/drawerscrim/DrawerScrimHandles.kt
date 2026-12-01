package u9521.mioBox.hook.components.launcher.drawerscrim

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.util.Pair
import android.view.MotionEvent
import u9521.mioBox.config.deobfuscation.DexQueries
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.resolveClass
import u9521.mioBox.hook.ext.resolveField
import u9521.mioBox.hook.ext.resolveMethod
import u9521.mioBox.hook.kernel.FeatureContext
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal const val CLASS_SHELF_SCRIM_VIEW = "com.android.quickstep.views.ShelfScrimView"
private const val CLASS_SCRIM_VIEW = "com.android.launcher3.views.ScrimView"
private const val CLASS_BASE_DEPTH_CONTROLLER = "com.android.quickstep.util.BaseDepthController"
private const val CLASS_BUBBLE_TEXT_VIEW = "com.android.launcher3.BubbleTextView"
private const val CLASS_ALPHABETICAL_SCROLLER =
    "com.android.launcher3.allappsfastscroller.AlphabeticalScroller"
private const val CLASS_WORK_PAUSED_CARD = "com.android.launcher3.allapps.WorkPausedCard"
private const val CLASS_ALL_APPS_MENU_BAR = "com.android.launcher3.allappsmenu.AllAppsMenuBarLayout"

/** Reflected Launcher methods and fields required by the drawer scrim feature. */
internal class DrawerScrimHandles(
    val allAppsStateCls: Class<*>,
    val launcherStateBaseCls: Class<*>,
    val stateManagerGetState: Method,
    val stateManagerGetTargetState: Method,
    val stateManagerGetStableState: Method,
    val stateManagerGetAnimPair: Method?,
    val allAppsUpdateColors: Method,
    val adapterStyleMethod: Method,
    val adapterBindMethod: Method,
    val mfvUtilsSysuiFlags: Method,
    val textShadowHelper: Method,
    val bubbleTextColorField: Field,
    val bubbleTextColorListField: Field,
    val bubbleTextAlphaField: Field,
    val baseDepthControllerCls: Class<*>,
    val maxBlurRadiusField: Field?,
    val pauseBlursField: Field?,
    val blurDisabledField: Field?,
    val depthLauncherField: Field?,
    val depthSetCrossWindowBlur: Method?,
    val depthPauseBlurs: Method?,
    val depthAccessor: HookHelpers.MemberAccessor?,
    val scrimLauncherField: Field,
    val scrimProgressField: Field,
    val scrimIsVisibleField: Field?,
    val scrimShelfColorField: Field,
    val scrimFlatColorField: Field,
    val scrimDrawingFlatField: Field,
    val scrimShelfTopField: Field?,
    val scrimShiftRangeField: Field?,
    val scrimTopOffsetField: Field?,
    val scrimRadiusField: Field?,
    val scrimIsBluredField: Field?,
    val scrimRemainingColorField: Field?,
    val scrimUpdateColors: Method,
    val scrimUpdateSysUiColors: Method,
    val scrimOnDraw: Method?,
    val scrimReInitUi: Method?,
    val scrimIsFullyOpaque: Method,
    val scrimDispatchVisibility: Method?,
    val launcherGetStateManager: Method?,
    val launcherGetAppsView: Method?,
    val launcherGetScrimView: Method?,
    val launcherGetSysUiController: Method?,
    val launcherGetDragLayer: Method?,
    val dragLayerCls: Class<*>?,
    val sysUiSetSlotInt: Method?,
    val sysUiSetStateBool: Method?,
    val bubbleCls: Class<*>?,
    val bubbleCtor3: Constructor<*>?,
    val bubbleGetIconDisplay: Method?,
    val bubbleSetDisplay: Method?,
    val bubbleSetTextColorInt: Method?,
    val bubbleSetTextAlpha: Method?,
    val scrollerOnDraw: Method?,
    val scrollerPaintField: Field?,
    val viewHolderItemViewField: Field?,
    val viewHolderGetType: Method?,
    val workPausedApply: Method?,
    val allAppsMenuBarSetInsets: Method?,
    val allAppsShouldContainerScroll: Method?,
)

/** Resolves all DexKit and fixed Launcher reflection handles; returns null on required misses. */
internal fun resolveDrawerScrimHandles(ctx: FeatureContext, logTag: String): DrawerScrimHandles? {
    val cl = ctx.classLoader
    val allAppsStateCls = ctx.resolveClass(DexQueries.LAUNCHER_ALL_APPS_STATE)
        ?: return miss(logTag, DexQueries.LAUNCHER_ALL_APPS_STATE)
    val stateManagerGetState = ctx.resolveMethod(DexQueries.LAUNCHER_STATE_MANAGER_GET_STATE)
        ?: return miss(logTag, DexQueries.LAUNCHER_STATE_MANAGER_GET_STATE)
    val stateManagerGetTargetState = ctx.resolveMethod(DexQueries.LAUNCHER_STATE_MANAGER_GET_TARGET_STATE)
        ?: return miss(logTag, DexQueries.LAUNCHER_STATE_MANAGER_GET_TARGET_STATE)
    val stateManagerGetStableState = ctx.resolveMethod(DexQueries.LAUNCHER_STATE_MANAGER_GET_STABLE_STATE)
        ?: return miss(logTag, DexQueries.LAUNCHER_STATE_MANAGER_GET_STABLE_STATE)
    val allAppsUpdateColors = ctx.resolveMethod(DexQueries.LAUNCHER_ALL_APPS_UPDATE_COLORS)
        ?: return miss(logTag, DexQueries.LAUNCHER_ALL_APPS_UPDATE_COLORS)
    val adapterStyleMethod = ctx.resolveMethod(DexQueries.LAUNCHER_ALL_APPS_ADAPTER_STYLE)
        ?: return miss(logTag, DexQueries.LAUNCHER_ALL_APPS_ADAPTER_STYLE)
    val adapterBindMethod = ctx.resolveMethod(DexQueries.LAUNCHER_ALL_APPS_ADAPTER_BIND)
        ?: return miss(logTag, DexQueries.LAUNCHER_ALL_APPS_ADAPTER_BIND)
    val mfvUtilsSysuiFlags = ctx.resolveMethod(DexQueries.LAUNCHER_MFV_UTILS_SYSUI_FLAGS)
        ?: return miss(logTag, DexQueries.LAUNCHER_MFV_UTILS_SYSUI_FLAGS)
    val textShadowHelper = ctx.resolveMethod(DexQueries.LAUNCHER_TEXT_SHADOW_HELPER)
        ?: return miss(logTag, DexQueries.LAUNCHER_TEXT_SHADOW_HELPER)
    val bubbleTextColorField = ctx.resolveField(DexQueries.LAUNCHER_BUBBLE_TEXT_COLOR_FIELD)
        ?: return miss(logTag, DexQueries.LAUNCHER_BUBBLE_TEXT_COLOR_FIELD)
    val bubbleTextColorListField = ctx.resolveField(DexQueries.LAUNCHER_BUBBLE_TEXT_COLOR_LIST_FIELD)
        ?: return miss(logTag, DexQueries.LAUNCHER_BUBBLE_TEXT_COLOR_LIST_FIELD)
    val bubbleTextAlphaField = ctx.resolveField(DexQueries.LAUNCHER_BUBBLE_TEXT_ALPHA_FIELD)
        ?: return miss(logTag, DexQueries.LAUNCHER_BUBBLE_TEXT_ALPHA_FIELD)

    val shelfScrimCls = HookHelpers.clazz(cl, CLASS_SHELF_SCRIM_VIEW)
        ?: return missClass(logTag, CLASS_SHELF_SCRIM_VIEW)
    val scrimCls = HookHelpers.clazz(cl, CLASS_SCRIM_VIEW)
        ?: return missClass(logTag, CLASS_SCRIM_VIEW)
    val baseDepthCls = HookHelpers.clazz(cl, CLASS_BASE_DEPTH_CONTROLLER)
        ?: return missClass(logTag, CLASS_BASE_DEPTH_CONTROLLER)

    val scrimUpdateColors = HookHelpers.findMethod(shelfScrimCls, "updateColors")
        ?: return missMethod(logTag, CLASS_SHELF_SCRIM_VIEW, "updateColors")
    val scrimUpdateSysUiColors = HookHelpers.findMethod(shelfScrimCls, "updateSysUiColors")
        ?: return missMethod(logTag, CLASS_SHELF_SCRIM_VIEW, "updateSysUiColors")
    val scrimIsFullyOpaque = HookHelpers.findMethod(scrimCls, "isFullyOpaque")
        ?: return missMethod(logTag, CLASS_SCRIM_VIEW, "isFullyOpaque")

    val scrimLauncherField = HookHelpers.findField(shelfScrimCls, "mLauncher")
        ?: return missField(logTag, CLASS_SHELF_SCRIM_VIEW, "mLauncher")
    val scrimProgressField = HookHelpers.findField(scrimCls, "mProgress")
        ?: return missField(logTag, CLASS_SCRIM_VIEW, "mProgress")
    val scrimShelfColorField = HookHelpers.findField(shelfScrimCls, "mShelfColor")
        ?: return missField(logTag, CLASS_SHELF_SCRIM_VIEW, "mShelfColor")
    val scrimFlatColorField = HookHelpers.findField(shelfScrimCls, "mCurrentFlatColor")
        ?: return missField(logTag, CLASS_SHELF_SCRIM_VIEW, "mCurrentFlatColor")
    val scrimDrawingFlatField = HookHelpers.findField(shelfScrimCls, "mDrawingFlatColor")
        ?: return missField(logTag, CLASS_SHELF_SCRIM_VIEW, "mDrawingFlatColor")

    val launcherCls = scrimLauncherField.type
    val stateManagerCls = stateManagerGetState.declaringClass
    val stateManagerGetAnimPair = stateManagerCls.declaredMethods.firstOrNull { m ->
        !m.isBridge && !m.isSynthetic && m.parameterCount == 0 && m.returnType == Pair::class.java
    }?.apply { isAccessible = true }

    val bubbleCls = HookHelpers.clazz(cl, CLASS_BUBBLE_TEXT_VIEW)
    val scrollerCls = HookHelpers.clazz(cl, CLASS_ALPHABETICAL_SCROLLER)
    val workPausedCls = HookHelpers.clazz(cl, CLASS_WORK_PAUSED_CARD)
    val menuBarCls = HookHelpers.clazz(cl, CLASS_ALL_APPS_MENU_BAR)
    val allAppsContainerCls = allAppsUpdateColors.declaringClass
    val allAppsShouldContainerScroll = allAppsContainerCls.declaredMethods.singleOrNull { m ->
        !m.isBridge &&
            !m.isSynthetic &&
            Modifier.isPublic(m.modifiers) &&
            !Modifier.isStatic(m.modifiers) &&
            m.returnType == java.lang.Boolean.TYPE &&
            m.parameterCount == 1 &&
            m.parameterTypes[0] == MotionEvent::class.java &&
            m.name != "onInterceptTouchEvent" &&
            m.name != "onTouchEvent"
    }?.apply { isAccessible = true }
    val launcherGetDragLayer = HookHelpers.findMethod(launcherCls, "getDragLayer")

    val viewHolderCls = adapterBindMethod.parameterTypes.firstOrNull()
    val viewHolderItemViewField = viewHolderCls?.let { HookHelpers.findField(it, "itemView") }
    val viewHolderGetType = viewHolderCls?.let { HookHelpers.findMethod(it, "getItemViewType") }

    val sysUiCls = HookHelpers.findMethod(launcherCls, "getSystemUiController")?.returnType
    val sysUiSetSlotInt = sysUiCls?.declaredMethods?.firstOrNull { m ->
        !m.isBridge && !m.isSynthetic && m.returnType == Void.TYPE &&
            m.parameterTypes.contentEquals(arrayOf(Integer.TYPE, Integer.TYPE))
    }?.apply { isAccessible = true }
    val sysUiSetStateBool = sysUiCls?.declaredMethods?.firstOrNull { m ->
        !m.isBridge && !m.isSynthetic && m.returnType == Void.TYPE &&
            m.parameterTypes.contentEquals(arrayOf(Integer.TYPE, java.lang.Boolean.TYPE))
    }?.apply { isAccessible = true }

    return DrawerScrimHandles(
        allAppsStateCls = allAppsStateCls,
        launcherStateBaseCls = allAppsStateCls.superclass ?: Any::class.java,
        stateManagerGetState = stateManagerGetState.apply { isAccessible = true },
        stateManagerGetTargetState = stateManagerGetTargetState.apply { isAccessible = true },
        stateManagerGetStableState = stateManagerGetStableState.apply { isAccessible = true },
        stateManagerGetAnimPair = stateManagerGetAnimPair,
        allAppsUpdateColors = allAppsUpdateColors.apply { isAccessible = true },
        adapterStyleMethod = adapterStyleMethod.apply { isAccessible = true },
        adapterBindMethod = adapterBindMethod.apply { isAccessible = true },
        mfvUtilsSysuiFlags = mfvUtilsSysuiFlags.apply { isAccessible = true },
        textShadowHelper = textShadowHelper.apply { isAccessible = true },
        bubbleTextColorField = bubbleTextColorField.apply { isAccessible = true },
        bubbleTextColorListField = bubbleTextColorListField.apply { isAccessible = true },
        bubbleTextAlphaField = bubbleTextAlphaField.apply { isAccessible = true },
        baseDepthControllerCls = baseDepthCls,
        maxBlurRadiusField = HookHelpers.findField(baseDepthCls, "mMaxBlurRadius"),
        pauseBlursField = HookHelpers.findField(baseDepthCls, "mPauseBlurs"),
        blurDisabledField = HookHelpers.findField(baseDepthCls, "BLUR_DISABLED"),
        depthLauncherField = HookHelpers.findField(baseDepthCls, "mLauncher"),
        depthSetCrossWindowBlur = HookHelpers.findMethod(baseDepthCls, "setCrossWindowBlursEnabled", java.lang.Boolean.TYPE),
        depthPauseBlurs = HookHelpers.findMethod(baseDepthCls, "pauseBlursOnWindows", java.lang.Boolean.TYPE),
        depthAccessor = HookHelpers.findMemberAccessor(launcherCls, baseDepthCls, exactMatch = false, stopAt = Activity::class.java),
        scrimLauncherField = scrimLauncherField,
        scrimProgressField = scrimProgressField,
        scrimIsVisibleField = HookHelpers.findField(scrimCls, "mIsVisible"),
        scrimShelfColorField = scrimShelfColorField,
        scrimFlatColorField = scrimFlatColorField,
        scrimDrawingFlatField = scrimDrawingFlatField,
        scrimShelfTopField = HookHelpers.findField(shelfScrimCls, "mShelfTop"),
        scrimShiftRangeField = HookHelpers.findField(shelfScrimCls, "mShiftRange"),
        scrimTopOffsetField = HookHelpers.findField(shelfScrimCls, "mTopOffset"),
        scrimRadiusField = HookHelpers.findField(shelfScrimCls, "mRadius"),
        scrimIsBluredField = HookHelpers.findField(shelfScrimCls, "mIsBlured"),
        scrimRemainingColorField = HookHelpers.findField(shelfScrimCls, "mRemainingScreenColor"),
        scrimUpdateColors = scrimUpdateColors.apply { isAccessible = true },
        scrimUpdateSysUiColors = scrimUpdateSysUiColors.apply { isAccessible = true },
        scrimOnDraw = HookHelpers.findMethod(shelfScrimCls, "onDraw", Canvas::class.java),
        scrimReInitUi = HookHelpers.findMethod(shelfScrimCls, "reInitUi"),
        scrimIsFullyOpaque = scrimIsFullyOpaque.apply { isAccessible = true },
        scrimDispatchVisibility = HookHelpers.findMethod(scrimCls, "dispatchVisibilityListenersIfNeeded"),
        launcherGetStateManager = HookHelpers.findMethod(launcherCls, "getStateManager"),
        launcherGetAppsView = HookHelpers.findMethod(launcherCls, "getAppsView"),
        launcherGetScrimView = HookHelpers.findMethod(launcherCls, "getScrimView"),
        launcherGetSysUiController = HookHelpers.findMethod(launcherCls, "getSystemUiController"),
        launcherGetDragLayer = launcherGetDragLayer,
        dragLayerCls = launcherGetDragLayer?.returnType,
        sysUiSetSlotInt = sysUiSetSlotInt,
        sysUiSetStateBool = sysUiSetStateBool,
        bubbleCls = bubbleCls,
        bubbleCtor3 = bubbleCls?.let {
            runCatching {
                it.getDeclaredConstructor(Context::class.java, AttributeSet::class.java, Integer.TYPE)
                    .apply { isAccessible = true }
            }.getOrNull()
        },
        bubbleGetIconDisplay = bubbleCls?.let { HookHelpers.findMethod(it, "getIconDisplay") },
        bubbleSetDisplay = bubbleCls?.let { HookHelpers.findMethod(it, "setDisplay", Integer.TYPE) },
        bubbleSetTextColorInt = bubbleCls?.let { HookHelpers.findMethod(it, "setTextColor", Integer.TYPE) },
        bubbleSetTextAlpha = bubbleCls?.let { HookHelpers.findMethod(it, "setTextAlpha", java.lang.Float.TYPE) },
        scrollerOnDraw = scrollerCls?.let { HookHelpers.findMethod(it, "onDraw", Canvas::class.java) },
        scrollerPaintField = scrollerCls?.declaredFields?.singleOrNull {
            !it.isSynthetic && it.type == Paint::class.java
        }?.apply { isAccessible = true },
        viewHolderItemViewField = viewHolderItemViewField,
        viewHolderGetType = viewHolderGetType?.apply { isAccessible = true },
        workPausedApply = workPausedCls?.declaredMethods?.singleOrNull { m ->
            !m.isBridge && !m.isSynthetic && Modifier.isPublic(m.modifiers) &&
                m.parameterCount == 0 && m.returnType == Void.TYPE
        }?.apply { isAccessible = true },
        allAppsMenuBarSetInsets = menuBarCls?.let { HookHelpers.findMethod(it, "setInsets", Rect::class.java) },
        allAppsShouldContainerScroll = allAppsShouldContainerScroll,
    )
}

private fun <T> miss(logTag: String, queryId: String): T? {
    HookLog.w(logTag, "target_miss query=$queryId")
    return null
}

private fun <T> missClass(logTag: String, cls: String): T? {
    HookLog.w(logTag, "target_class_miss class=$cls")
    return null
}

private fun <T> missMethod(logTag: String, cls: String, method: String): T? {
    HookLog.w(logTag, "target_method_miss target=$cls#$method")
    return null
}

private fun <T> missField(logTag: String, cls: String, field: String): T? {
    HookLog.w(logTag, "target_field_miss target=$cls#$field")
    return null
}
