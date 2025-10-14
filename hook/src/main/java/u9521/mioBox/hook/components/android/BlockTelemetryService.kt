package u9521.mioBox.hook.components.android

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.ext.hookAllMethods
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal
import u9521.mioBox.hook.kernel.ReloadPolicy
import java.lang.reflect.Field

/** Blocks OEM telemetry managers, game status reporting, and telemetry service/persistent launches. */
object BlockTelemetryService : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "BlockTelemetryService"
    override val reloadPolicy: ReloadPolicy = ReloadPolicy.RESTART_HOST
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Android.blockTelemetryService)

    private val BLOCKED_PACKAGES = setOf(
        "com.zte.analytics",
        "com.zte.device.state",
        "cn.nubia.healthy",
    )

    private data class TrackManagerSpec(
        val className: String,
        val callers: List<String>,
    )

    private val TRACK_MANAGERS = listOf(
        TrackManagerSpec(
            className = "com.android.server.redmagic.trackclient.ZteTrackManager",
            callers = listOf(
                "com.android.server.redmagic.game.GameProbeCtrl",
                "com.android.server.redmagic.game.GameModeController",
                "com.android.server.redmagic.game.GameStrengthenModeCtrl",
            ),
        ),
        TrackManagerSpec(
            className = "com.android.server.datacollection.ZteTrackManager",
            callers = listOf(
                "com.android.server.datacollection.DataCollectionController",
                "com.android.server.am.BackgroundRunPolicy",
            ),
        ),
        TrackManagerSpec(
            className = "com.zte.eventreport.ZteTrackManager",
            callers = listOf(
                "com.android.server.zte.game.keymap.KeyMapTracker",
                "com.android.server.display.DisplayMirrorTracker",
            ),
        ),
    )

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Android.blockTelemetryService]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Android.blockTelemetryService]) return
        val cl = ctx.classLoader
        hookTrackManagers(ctx, cl)
        hookSysStateProducer(ctx, cl)
        hookPersistentApplications(ctx, cl)
        hookRetrieveService(ctx, cl)
    }

    private fun hookTrackManagers(ctx: FeatureContext, cl: ClassLoader) {
        TRACK_MANAGERS.forEach { spec ->
            runCatching {
                val cls = HookHelpers.clazz(cl, spec.className) ?: return@forEach
                HookHelpers.method(cl, spec.className, "init", Context::class.java)?.let { m ->
                    ctx.hook(m).intercept { null }
                }
                if (HookHelpers.methodsNamed(cl, spec.className, "sendEvent").isNotEmpty()) {
                    ctx.hookAllMethods(cls, "sendEvent") { null }
                }
                HookHelpers.method(cl, spec.className, "bindServiceInvoked")?.let { m ->
                    ctx.hook(m).intercept { null }
                }
                Deopt.all(ctx.module, cl, *spec.callers.toTypedArray())
            }.onFailure { t ->
                HookLog.w(id, "track_manager_hook_failed target=${spec.className}", t)
            }
        }
    }

    private fun hookSysStateProducer(ctx: FeatureContext, cl: ClassLoader) {
        val clsName = "com.android.server.scene.SysStateProducer"
        val m = HookHelpers.method(cl, clsName, "note2GameStatusService", String::class.java) ?: return
        ctx.hook(m).intercept { null }
        Deopt.methods(ctx.module, cl, clsName, "checkResumingGame", "checkStoppingGame")
    }

    private fun hookPersistentApplications(ctx: FeatureContext, cl: ClassLoader) {
        val m = HookHelpers.method(
            cl,
            "com.android.server.pm.ComputerEngine",
            "getPersistentApplications",
            java.lang.Boolean.TYPE,
            Integer.TYPE,
        ) ?: return
        ctx.hook(m).intercept { chain ->
            val res = chain.proceed()
            runCatching {
                when (res) {
                    is MutableList<*> -> {
                        res.removeAll { (it as? ApplicationInfo)?.packageName in BLOCKED_PACKAGES }
                        res
                    }

                    is List<*> -> res.filterNotTo(ArrayList()) {
                        (it as? ApplicationInfo)?.packageName in BLOCKED_PACKAGES
                    }

                    else -> res
                }
            }.getOrElse { t ->
                HookLog.w(id, "filter_persistent_apps_failed", t)
                res
            }
        }
        Deopt.method(ctx.module, cl, "com.android.server.pm.IPackageManagerBase", "getPersistentApplications")
    }

    private fun hookRetrieveService(ctx: FeatureContext, cl: ClassLoader) {
        val retrieveService =
            HookHelpers.methodsNamed(cl, "com.android.server.am.ActiveServices", "retrieveServiceLocked")
                .firstOrNull { m ->
                    val params = m.parameterTypes
                    params.size == 16 && params[0] == Intent::class.java
                } ?: return
        val resultCls = HookHelpers.clazz(cl, $$"com.android.server.am.ActiveServices$ServiceLookupResult")
        val serviceRecordCls = HookHelpers.clazz(cl, "com.android.server.am.ServiceRecord")
        val recordField = resultCls?.let { findField(it, "record") }
        val packageNameField = serviceRecordCls?.let { findField(it, "packageName") }
        if (recordField == null || packageNameField == null) {
            HookLog.w(id, "retrieve_service_hook_skipped reason=missing_fields")
            return
        }
        ctx.hook(retrieveService).intercept { chain ->
            val res = chain.proceed() ?: return@intercept null
            val pkg = runCatching {
                recordField.get(res)?.let { packageNameField.get(it) as? String }
            }.getOrNull()
            if (pkg in BLOCKED_PACKAGES) null else res
        }
    }

    private fun findField(clazz: Class<*>, name: String): Field? {
        var current: Class<*>? = clazz
        while (current != null) {
            val field = runCatching { current.getDeclaredField(name).apply { isAccessible = true } }.getOrNull()
            if (field != null) return field
            current = current.superclass
        }
        return null
    }
}
