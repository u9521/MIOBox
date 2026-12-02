package u9521.mioBox.hook.components.systemui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.util.Size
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

/**
 * SystemUI half of the dual-process AOSP PiP2 activation.
 *
 * Forces the PiP2 shell path and compensates the ROM's 24dp pip_action_size for the PiP2 menu.
 * The matching server gate is flipped by [u9521.mioBox.hook.components.android.EnableAospPip2Server].
 */
object EnableAospPip2Shell : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "EnableAospPip2Shell"
    override val reloadPolicy: ReloadPolicy = ReloadPolicy.RESTART_HOST
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.SystemUI.enableAospPip2)

    private const val PKG = "com.android.systemui"
    private const val FLAGS = "com.android.wm.shell.Flags"
    private const val FLAGS_IMPL = "com.android.wm.shell.FeatureFlagsImpl"
    private const val PIP_UTILS = "com.android.wm.shell.common.pip.PipUtils"
    private const val PIP_MENU_VIEW2 = "com.android.wm.shell.pip2.phone.PipMenuView"
    private const val PIP2_DISMISS = "com.android.wm.shell.pip2.phone.PipDismissTargetHandler"
    private const val PIP2_DISMISS_INNER = $$"com.android.wm.shell.pip2.phone.PipDismissTargetHandler$1"
    private const val PIP2_TOUCH = "com.android.wm.shell.pip2.phone.PipTouchHandler"
    private const val PIP2_TOUCH_GESTURE = $$"com.android.wm.shell.pip2.phone.PipTouchHandler$DefaultPipTouchGesture"
    private const val AOSP_PIP_ACTION_SIZE_DP = 48

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.SystemUI.enableAospPip2]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val cl = ctx.classLoader
        deoptGateCallers(ctx, cl)
        hookGates(ctx, cl)
        resetPipUtilsCache(cl)
        adjustPip2Menu(ctx, cl)
        restorePip2DismissDrag(ctx, cl)
        logPip2Config(cl)
    }

    private fun deoptGateCallers(ctx: FeatureContext, cl: ClassLoader) {
        Deopt.methods(ctx.module, cl, FLAGS_IMPL, "enablePip2")
        Deopt.methods(ctx.module, cl, FLAGS, "enablePip2")
        Deopt.methods(ctx.module, cl, PIP_UTILS, "isPip2ExperimentEnabled")
        Deopt.methods(
            ctx.module,
            cl,
            "com.android.wm.shell.dagger.pip.PipModule",
            "providePip",
            "providePipTransitionController",
        )
        Deopt.methods(
            ctx.module,
            cl,
            "com.android.wm.shell.dagger.pip.Pip2Module",
            "providePipController",
            "providePip2",
        )
        Deopt.methods(ctx.module, cl, "com.android.wm.shell.pip.PipTransition", "onInit")
        Deopt.methods(ctx.module, cl, "com.android.wm.shell.pip2.phone.PipTransition", "onInit")
        Deopt.methods(ctx.module, cl, "com.android.wm.shell.splitscreen.StageCoordinator", "requestImpliesSplitToPip")
        Deopt.methods(
            ctx.module,
            cl,
            "com.android.wm.shell.transition.MixedTransitionHelper",
            "animateEnterPipFromSplit",
        )
        Deopt.methods(
            ctx.module,
            cl,
            "com.android.wm.shell.common.pip.PipDesktopState",
            "isConnectedDisplaysPipEnabled",
        )
        Deopt.method(
            ctx.module,
            cl,
            $$"com.android.wm.shell.recents.RecentsTransitionHandler$RecentsController",
            "finishInner",
        )
        Deopt.all(ctx.module, cl, PIP2_DISMISS, PIP2_DISMISS_INNER)
        Deopt.methods(
            ctx.module,
            cl,
            PIP2_TOUCH,
            "onInit",
            "reloadResources",
            "onActivityPinned",
            "onActivityUnpinned",
            "onConfigurationChanged",
            "onRegistrationChanged",
            "handleTouchEvent",
            "updateMovementBounds",
        )
        Deopt.methods(ctx.module, cl, PIP2_TOUCH_GESTURE, "onDown", "onMove", "onUp")
        listOf(
            "com.android.wm.shell.pip.phone.PipController",
            "com.android.wm.shell.pip.PipTaskOrganizer",
            "com.android.wm.shell.pip.phone.PipTouchHandler",
            "com.android.wm.shell.pip2.phone.PipController",
            "com.android.wm.shell.pip2.phone.PipTaskListener",
            "com.android.wm.shell.pip2.phone.PipTouchHandler",
        ).forEach { deoptConstructors(ctx, cl, it) }
    }

    // Deopt constructors only (the gates live in <init>); avoids whole-class deopt of large classes.
    private fun deoptConstructors(ctx: FeatureContext, cl: ClassLoader, className: String) {
        val cls = HookHelpers.clazz(cl, className) ?: return
        cls.declaredConstructors.forEach { ctor ->
            runCatching { ctx.module.deoptimize(ctor) }
                .onFailure { HookLog.w(id, "deopt_ctor_failed target=$className", it) }
        }
    }

    private fun hookGates(ctx: FeatureContext, cl: ClassLoader) {
        hookStaticTrue(ctx, cl, FLAGS_IMPL, "enablePip2")
        hookStaticTrue(ctx, cl, FLAGS, "enablePip2")
        hookStaticTrue(ctx, cl, PIP_UTILS, "isPip2ExperimentEnabled")
    }

    private fun hookStaticTrue(ctx: FeatureContext, cl: ClassLoader, className: String, methodName: String) {
        val method = HookHelpers.method(cl, className, methodName)
        if (method == null) {
            HookLog.w(id, "target_method_miss target=$className#$methodName")
            return
        }
        ctx.hook(method).intercept { true }
    }

    @SuppressLint("PrivateApi")
    private fun resetPipUtilsCache(cl: ClassLoader) {
        runCatching {
            val cls = Class.forName(PIP_UTILS, false, cl)
            val field = cls.getDeclaredField("isPip2ExperimentEnabled").apply { isAccessible = true }
            field.set(null, java.lang.Boolean.TRUE)
            HookLog.d(id, "pip_utils_cache_set field=isPip2ExperimentEnabled")
        }.onFailure {
            HookLog.w(id, "pip_utils_cache_set_failed field=isPip2ExperimentEnabled", it)
        }
    }

    private fun adjustPip2Menu(ctx: FeatureContext, cl: ClassLoader) {
        if (HookHelpers.clazz(cl, PIP_MENU_VIEW2) == null) {
            HookLog.w(id, "target_class_miss target=$PIP_MENU_VIEW2")
            return
        }
        HookHelpers.method(cl, PIP_MENU_VIEW2, "getEstimatedMinMenuSize")?.let { method ->
            ctx.hook(method).intercept { chain ->
                val result = chain.proceed()
                val view = chain.thisObject as? View
                val size = result as? Size
                if (size != null && view != null) {
                    val factor = actionSizeFactor(view)
                    Size((size.width * factor).toInt(), size.height)
                } else {
                    result
                }
            }
        } ?: HookLog.w(id, "target_method_miss target=$PIP_MENU_VIEW2#getEstimatedMinMenuSize")

        HookHelpers.method(cl, PIP_MENU_VIEW2, "updateActionViews", Integer.TYPE, Rect::class.java)?.let { method ->
            ctx.hook(method).intercept { chain ->
                val result = chain.proceed()
                (chain.thisObject as? View)?.let { applyAospActionSize(it) }
                result
            }
        } ?: HookLog.w(id, "target_method_miss target=$PIP_MENU_VIEW2#updateActionViews")
    }

    @SuppressLint("DiscouragedApi")
    private fun actionSizeFactor(view: View): Float {
        val res = view.resources
        val id = res.getIdentifier("pip_action_size", "dimen", PKG)
        val actual = if (id != 0) res.getDimensionPixelSize(id) else 0
        if (actual <= 0) return 1f
        return (AOSP_PIP_ACTION_SIZE_DP * res.displayMetrics.density) / actual
    }

    @SuppressLint("DiscouragedApi")
    private fun applyAospActionSize(root: View) {
        val res = root.resources
        val size = (AOSP_PIP_ACTION_SIZE_DP * res.displayMetrics.density).toInt()
        // settings/dismiss use pip_action_size for both width and height; actions_container only height.
        resizeById(root, "settings", size, size, size)
        resizeById(root, "dismiss", size, size, size)
        resizeById(root, "actions_container", -1, size, 0)
        val groupId = res.getIdentifier("actions_group", "id", PKG)
        if (groupId != 0) {
            val group = root.findViewById<ViewGroup>(groupId)
            if (group != null) {
                for (i in 0 until group.childCount) {
                    val child = group.getChildAt(i)
                    val lp = child.layoutParams ?: continue
                    lp.width = size
                    lp.height = size
                    child.layoutParams = lp
                }
            }
        }
        root.requestLayout()
    }

    @SuppressLint("DiscouragedApi")
    private fun resizeById(root: View, name: String, width: Int, height: Int, minWidth: Int) {
        val id = root.resources.getIdentifier(name, "id", PKG)
        if (id == 0) return
        val view = root.findViewById<View>(id) ?: return
        val lp = view.layoutParams ?: return
        if (width > 0) lp.width = width else if (minWidth > 0) lp.width = minWidth
        if (height > 0) lp.height = height
        view.layoutParams = lp
    }

    // ROM sets config_pipEnableDismissDragToEdge=false but PiP2 still adds the magnetic target;
    // force the instance flag true after init() so the gated dismiss ring/animation/dismiss run.
    private fun restorePip2DismissDrag(ctx: FeatureContext, cl: ClassLoader) {
        val method = HookHelpers.method(cl, PIP2_DISMISS, "init")
        if (method == null) {
            HookLog.w(id, "target_method_miss target=$PIP2_DISMISS#init")
            return
        }
        ctx.hook(method).intercept { chain ->
            val result = chain.proceed()
            val self = chain.thisObject
            if (self != null) {
                val field = HookHelpers.fieldOf(self, "mEnableDismissDragToEdge")
                if (field == null) {
                    HookLog.w(id, "pip2_dismiss_drag_field_miss field=mEnableDismissDragToEdge")
                } else {
                    runCatching { field.setBoolean(self, true) }
                        .onSuccess { HookLog.d(id, "pip2_dismiss_drag_restored mEnableDismissDragToEdge=true") }
                        .onFailure { HookLog.w(id, "pip2_dismiss_drag_restore_failed", it) }
                }
            }
            result
        }
    }

    @SuppressLint("DiscouragedApi", "PrivateApi")
    private fun logPip2Config(cl: ClassLoader) {
        val dismissDrag = runCatching {
            val activityThread = Class.forName("android.app.ActivityThread", false, cl)
            val app = activityThread.getMethod("currentApplication").invoke(null) as? Context
            val id = app?.resources?.getIdentifier("config_pipEnableDismissDragToEdge", "bool", PKG) ?: 0
            if (id != 0) app?.resources?.getBoolean(id) else null
        }.getOrNull()
        HookLog.d(
            id,
            "pip2_config pip_action_size=24dp->48dp adjusted in PipMenuView; " +
                "mEnableDismissDragToEdge forced true (ROM config=$dismissDrag) to restore AOSP drag-to-dismiss",
        )
    }
}
