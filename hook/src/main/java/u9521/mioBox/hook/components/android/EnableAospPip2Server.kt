package u9521.mioBox.hook.components.android

import android.annotation.SuppressLint
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.components.android.EnableAospPip2Server.ATMS
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal
import u9521.mioBox.hook.kernel.ReloadPolicy

/**
 * WM server half of the dual-process AOSP PiP2 activation.
 *
 * The ROM compiles [ATMS.isPip2ExperimentEnabled] to a constant false, so enabling only the
 * SystemUI flag makes PiP2 shell run against legacy PiP1 server transitions. This plugin flips the
 * server gate (field + method) so both processes agree.
 */
object EnableAospPip2Server : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "EnableAospPip2Server"
    override val reloadPolicy: ReloadPolicy = ReloadPolicy.RESTART_HOST
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.SystemUI.enableAospPip2)

    private const val ATMS = "com.android.server.wm.ActivityTaskManagerService"
    private const val FLAG_FIELD = "sIsPip2ExperimentEnabled"

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.SystemUI.enableAospPip2]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val cl = ctx.classLoader
        deoptGateCallers(ctx, cl)
        forceFlagField(cl)
        hookGate(ctx, cl)
    }

    // Deopt the exact WM methods that branch on the gate; core types are not Deopt.all-ed.
    private fun deoptGateCallers(ctx: FeatureContext, cl: ClassLoader) {
        Deopt.method(ctx.module, cl, ATMS, "isPip2ExperimentEnabled")
        Deopt.methods(ctx.module, cl, ATMS, "enterPictureInPictureMode")
        Deopt.methods(
            ctx.module,
            cl,
            "com.android.server.wm.WindowOrganizerController",
            "applyTransaction",
            "applyTaskChanges",
        )
        Deopt.method(
            ctx.module,
            cl,
            "com.android.server.wm.ActivityTaskSupervisor",
            "removePinnedRootTaskInSurfaceTransaction",
        )
        Deopt.methods(
            ctx.module,
            cl,
            "com.android.server.wm.ActivityRecord",
            "updatePictureInPictureMode",
            "shouldStartChangeTransition",
            "stopIfPossible",
            "isSyncFinished",
        )
        Deopt.methods(
            ctx.module,
            cl,
            "com.android.server.wm.Task",
            "setWindowingModeInner",
            "startActivityLocked",
        )
        Deopt.method(
            ctx.module,
            cl,
            "com.android.server.wm.RootWindowContainer",
            "moveActivityToPinnedRootTaskInner",
        )
        Deopt.method(ctx.module, cl, "com.android.server.wm.Transition", "setEndFixedRotationIfNeeded")
        Deopt.method(ctx.module, cl, "com.android.server.wm.TaskFragment", "startPausing")
        Deopt.method(ctx.module, cl, "com.android.server.wm.WindowContainer", "canStartChangeTransition")
        Deopt.method(ctx.module, cl, "com.android.server.wm.WindowToken", "getOrCreateFixedRotationLeash")
    }

    // The field feeds inlined copies that read it directly; set it before any gate evaluation.
    @SuppressLint("PrivateApi")
    private fun forceFlagField(cl: ClassLoader) {
        runCatching {
            val cls = Class.forName(ATMS, false, cl)
            val field = cls.getDeclaredField(FLAG_FIELD).apply { isAccessible = true }
            field.set(null, java.lang.Boolean.TRUE)
            HookLog.d(id, "server_pip2_flag_set field=$FLAG_FIELD")
        }.onFailure {
            HookLog.w(id, "server_pip2_flag_set_failed field=$FLAG_FIELD", it)
        }
    }

    private fun hookGate(ctx: FeatureContext, cl: ClassLoader) {
        val method = HookHelpers.method(cl, ATMS, "isPip2ExperimentEnabled")
        if (method == null) {
            HookLog.w(id, "target_method_miss target=$ATMS#isPip2ExperimentEnabled")
            return
        }
        ctx.hook(method).intercept { true }
    }
}
