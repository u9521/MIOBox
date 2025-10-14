package u9521.mioBox.hook.components.systemupdate

import u9521.mioBox.config.deobfuscation.DexQueries
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.components.systemupdate.LegacySyncMlSupport.LOG_HOOK_PRIORITY
import u9521.mioBox.hook.components.systemupdate.LegacySyncMlSupport.marshalSyncMlXml
import u9521.mioBox.hook.components.systemupdate.LegacySyncMlSupport.sanitizeSyncMlPayload
import u9521.mioBox.hook.components.systemupdate.LegacySyncMlSupport.summarizeSyncMl
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.ext.resolveMethod
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.ReadOnlySignal
import java.lang.reflect.Method

/** com.zte.zdm: logs OTA HTTP execution results and legacy SyncML payloads. */
object LogUpdate : FeaturePlugin<LogUpdate.Config> {
    data class Config(val enabled: Boolean)

    override val id: String = "LogUpdate"
    override val dexQueries: Set<String> = setOf(
        DexQueries.ZDM_LOG_HTTP_EXEC,
        DexQueries.ZDM_LEGACY_SYNCML_SEND,
    )
    override val configSpec: ConfigSpec<Config> = object : ConfigSpec<Config> {
        override fun project(snapshot: ConfigSnapshot): Config =
            Config(enabled = snapshot[Keys.SystemUpdate.logInfo])
    }

    override fun isEnabled(config: Config): Boolean = config.enabled

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<Config>) {
        if (!config.value.enabled) return

        val httpExec = ctx.resolveMethod(DexQueries.ZDM_LOG_HTTP_EXEC)
        if (httpExec == null) {
            HookLog.w("LogUpdate", "target_missing query=${DexQueries.ZDM_LOG_HTTP_EXEC}")
        } else {
            ctx.hook(httpExec).intercept { chain ->
                val r = chain.proceed()
                HookLog.i("LogUpdate", "http_exec result=$r")
                r
            }
        }

        val legacySend = ctx.resolveMethod(DexQueries.ZDM_LEGACY_SYNCML_SEND)
        if (legacySend == null) {
            HookLog.w("LogUpdate", "target_missing query=${DexQueries.ZDM_LEGACY_SYNCML_SEND}")
        } else {
            hookLegacySyncMl(ctx, legacySend)
        }
    }

    private fun hookLegacySyncMl(ctx: FeatureContext, method: Method) {
        ctx.hook(method)
            .setPriority(LOG_HOOK_PRIORITY)
            .intercept { chain ->
                val syncMl = chain.getArg(0)
                if (syncMl != null) {
                    runCatching {
                        val rawReq = marshalSyncMlXml(syncMl) ?: summarizeSyncMl(syncMl)
                        val safeReq = sanitizeSyncMlPayload(rawReq)
                        HookLog.i("LogUpdate", "legacy_syncml_req payload=$safeReq")
                    }.onFailure {
                        HookLog.w("LogUpdate", "legacy_syncml_req_log_failed", it)
                    }
                }
                val resp = chain.proceed()
                runCatching {
                    val safeResp = when (resp) {
                        is String -> sanitizeSyncMlPayload(resp)
                        null -> "null"
                        else -> sanitizeSyncMlPayload(resp.toString())
                    }
                    HookLog.i("LogUpdate", "legacy_syncml_resp payload=$safeResp")
                }.onFailure {
                    HookLog.w("LogUpdate", "legacy_syncml_resp_log_failed", it)
                }
                resp
            }
    }
}

