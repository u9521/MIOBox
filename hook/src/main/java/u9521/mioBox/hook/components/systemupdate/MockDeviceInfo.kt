package u9521.mioBox.hook.components.systemupdate

import u9521.mioBox.config.deobfuscation.DexQueries
import u9521.mioBox.config.model.BoolKey
import u9521.mioBox.config.model.Keys
import u9521.mioBox.config.model.StringKey
import u9521.mioBox.hook.base.DexResolve
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.components.systemupdate.LegacySyncMlSupport.MOCK_HOOK_PRIORITY
import u9521.mioBox.hook.components.systemupdate.LegacySyncMlSupport.formatFieldForLog
import u9521.mioBox.hook.components.systemupdate.LegacySyncMlSupport.invokeNoArg
import u9521.mioBox.hook.components.systemupdate.LegacySyncMlSupport.invokeOneArg
import u9521.mioBox.hook.components.systemupdate.LegacySyncMlSupport.maskImeiValue
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.ext.query
import u9521.mioBox.hook.ext.resolveMethod
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.ReadOnlySignal
import java.lang.reflect.Method
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger

/**
 * com.zte.zdm: spoofs device metadata at MO read dispatch (by LocURI tail) and in-place on
 * legacy SyncML DOM payloads before serialization, Content-Length, and HMAC signing.
 *
 * `InnerV` and `SwV` are overridden verbatim because servers match them as complete strings.
 */
object MockDeviceInfo : FeaturePlugin<MockDeviceInfo.Config> {
    data class Config(
        val overrides: Map<String, String>,
    )

    override val id: String = "MockDeviceInfo"
    override val dexQueries: Set<String> = setOf(
        DexQueries.ZDM_MO_DISPATCH,
        DexQueries.ZDM_LEGACY_SYNCML_SEND,
    )

    private class Fld(val sw: BoolKey, val vk: StringKey)

    // LocURI tail -> key pair
    private val direct: Map<String, Fld> = mapOf(
        "Mod" to Fld(Keys.SystemUpdate.mockModelSw, Keys.SystemUpdate.mockModel),
        "Man" to Fld(Keys.SystemUpdate.mockManufactureSw, Keys.SystemUpdate.mockManufacture),
        "Lang" to Fld(Keys.SystemUpdate.mockLocalSw, Keys.SystemUpdate.mockLocal),
        "DevId" to Fld(Keys.SystemUpdate.mockImeiSw, Keys.SystemUpdate.mockImei),
        "AppVersion" to Fld(Keys.SystemUpdate.mockSignSw, Keys.SystemUpdate.mockSign),
        "CompileT" to Fld(Keys.SystemUpdate.mockFingerprintSw, Keys.SystemUpdate.mockFingerprint),
        "InnerV" to Fld(Keys.SystemUpdate.mockInnerVSw, Keys.SystemUpdate.mockInnerV),
        "SwV" to Fld(Keys.SystemUpdate.mockSwvSw, Keys.SystemUpdate.mockSwv),
        "Correlator" to Fld(Keys.SystemUpdate.mockCorrelatorSw, Keys.SystemUpdate.mockCorrelator),
        "ErrCode" to Fld(Keys.SystemUpdate.mockErrcodeSw, Keys.SystemUpdate.mockErrcode),
        "AutoUpdate" to Fld(Keys.SystemUpdate.mockAutoUpdateSw, Keys.SystemUpdate.mockAutoUpdate),
        "DownloadTime" to Fld(Keys.SystemUpdate.mockDownloadTimeSw, Keys.SystemUpdate.mockDownloadTime),
        "UpdateTime" to Fld(Keys.SystemUpdate.mockUpdateTimeSw, Keys.SystemUpdate.mockUpdateTime),
        "AutoUpdateTime" to Fld(Keys.SystemUpdate.mockAutoUpdateTimeSw, Keys.SystemUpdate.mockAutoUpdateTime),
    )

    override val configSpec: ConfigSpec<Config> = object : ConfigSpec<Config> {
        override fun project(snapshot: ConfigSnapshot): Config {
            val overrides = LinkedHashMap<String, String>()
            for ((tail, field) in direct) {
                if (snapshot[field.sw]) {
                    overrides[tail] = withPrefix(tail, snapshot[field.vk])
                }
            }
            return Config(overrides)
        }

        override fun needsRemount(oldConfig: Config, newConfig: Config): Boolean = false
    }

    override fun isEnabled(config: Config): Boolean = config.overrides.isNotEmpty()

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<Config>) {
        val moQuery = ctx.query(DexQueries.ZDM_MO_DISPATCH)
        if (moQuery == null) {
            HookLog.w("MockDeviceInfo", "query_missing id=${DexQueries.ZDM_MO_DISPATCH}")
        } else {
            HookLog.d(
                "MockDeviceInfo",
                "query_loaded id=${DexQueries.ZDM_MO_DISPATCH} descriptors=${moQuery.descriptors.size}",
            )
            moQuery.descriptors.forEach { desc ->
                val m = DexResolve.method(ctx, desc)
                if (m != null) {
                    HookLog.d("MockDeviceInfo", "hook_target target=$desc")
                    hookMo(ctx, config, m)
                } else {
                    HookLog.w("MockDeviceInfo", "hook_target_missing target=$desc")
                }
            }
        }

        val legacySend = ctx.resolveMethod(DexQueries.ZDM_LEGACY_SYNCML_SEND)
        if (legacySend == null) {
            HookLog.w("MockDeviceInfo", "query_missing id=${DexQueries.ZDM_LEGACY_SYNCML_SEND}")
        } else {
            HookLog.d(
                "MockDeviceInfo",
                "hook_target query=${DexQueries.ZDM_LEGACY_SYNCML_SEND} target=${legacySend.declaringClass.name}#${legacySend.name}",
            )
            hookLegacySyncMl(ctx, config, legacySend)
        }
    }

    private val seen = AtomicInteger(0)

    private fun hookMo(ctx: FeatureContext, config: ReadOnlySignal<Config>, method: Method) {
        ctx.hook(method).intercept { chain ->
            val uri = chain.getArg(0) as? String
            val offset = (chain.getArg(1) as? Int) ?: 0
            val buf = chain.getArg(2) as? ByteArray
            val tail = uri?.substringAfterLast('/')
            val text = if (tail != null) config.value.overrides[tail] else null
            if (text == null) {
                val ret = chain.proceed()
                if (seen.getAndIncrement() < 80) {
                    HookLog.d("MockDeviceInfo", "mo_read uri=$uri tail=$tail spoof=false write=0/0 ret=$ret")
                }
                ret
            } else if (buf == null) {
                val origLen = runCatching { chain.proceed() as? Int }.getOrNull()
                if (origLen != null && origLen < 0) {
                    return@intercept origLen
                }
                val spoofLen = text.toByteArray(Charsets.UTF_8).size
                seen.getAndIncrement()
                HookLog.d("MockDeviceInfo", "mo_len uri=$uri tail=$tail spoof=true origLen=$origLen spoofLen=$spoofLen")
                spoofLen
            } else {
                val probe = ByteArray(maxOf(buf.size, 4096))
                val origRet = runCatching { chain.proceed(arrayOf(uri, offset, probe)) as? Int }.getOrNull()
                if (origRet != null && origRet < 0) {
                    return@intercept origRet
                }
                val origValue = if (origRet != null) extractMoString(probe, offset, origRet) else null
                val bytes = text.toByteArray(Charsets.UTF_8)
                val ok = runCatching { ByteBuffer.wrap(buf).put(bytes) }
                    .onFailure {
                        HookLog.w(
                            "MockDeviceInfo",
                            "buf_write_failed uri=$uri bufLen=${buf.size} dataLen=${bytes.size}",
                            it,
                        )
                    }
                    .isSuccess
                val written = if (ok) bytes.size else 0
                val ret = if (ok) 0 else (origRet ?: 0)
                seen.getAndIncrement()
                HookLog.d(
                    "MockDeviceInfo",
                    "mo_spoof uri=$uri tail=$tail before=${
                        formatFieldForLog(
                            tail,
                            origValue,
                        )
                    } after=${formatFieldForLog(tail, text)} write=$written/${bytes.size} ret=$ret",
                )
                ret
            }
        }
    }

    private fun hookLegacySyncMl(ctx: FeatureContext, config: ReadOnlySignal<Config>, method: Method) {
        ctx.hook(method)
            .setPriority(MOCK_HOOK_PRIORITY)
            .intercept { chain ->
                val syncMl = chain.getArg(0)
                val overrides = config.value.overrides
                if (syncMl != null && overrides.isNotEmpty()) {
                    runCatching { applyLegacyOverrides(syncMl, overrides) }
                        .onFailure { HookLog.w("MockDeviceInfo", "legacy_syncml_spoof_failed", it) }
                }
                chain.proceed()
            }
    }

    private fun applyLegacyOverrides(syncMl: Any, overrides: Map<String, String>) {
        val devIdOverride = overrides["DevId"]
        if (devIdOverride != null) {
            val hdr = invokeNoArg(syncMl, "getSyncHdr")
            val hdrSource = invokeNoArg(hdr, "getSource")
            if (hdrSource != null) {
                val origSource = invokeNoArg(hdrSource, "getLocURI") as? String
                val nextSource = formatDevIdForValue(origSource, devIdOverride)
                if (invokeOneArg(hdrSource, "setLocURI", String::class.java, nextSource)) {
                    HookLog.d(
                        "MockDeviceInfo",
                        "legacy_spoof path=SyncHdr.Source.LocURI before=${maskImeiValue(origSource)} after=${
                            maskImeiValue(
                                nextSource,
                            )
                        }",
                    )
                }
            }
        }

        val body = invokeNoArg(syncMl, "getSyncBody") ?: return
        val commands = invokeNoArg(body, "getCommands") as? List<*> ?: return
        mutateCommands(commands, overrides)
    }

    private fun mutateCommands(commands: List<*>, overrides: Map<String, String>) {
        val devIdOverride = overrides["DevId"]
        val correlatorOverride = overrides["Correlator"]
        for (cmd in commands) {
            if (cmd == null) continue
            val nested = invokeNoArg(cmd, "getCommands") as? List<*>
            if (nested != null) {
                mutateCommands(nested, overrides)
            }

            if (devIdOverride != null && cmd.javaClass.name == "com.funambol.framework.core.Status") {
                val statusCmd = invokeNoArg(cmd, "getCmd") as? String
                if (statusCmd == "SyncHdr") {
                    val targetRefs = invokeNoArg(cmd, "getTargetRef") as? List<*>
                    if (targetRefs != null) {
                        for (ref in targetRefs) {
                            if (ref == null) continue
                            val origRef = invokeNoArg(ref, "getValue") as? String
                            if (!origRef.isNullOrEmpty()) {
                                val nextRef = formatDevIdForValue(origRef, devIdOverride)
                                if (invokeOneArg(ref, "setValue", String::class.java, nextRef)) {
                                    HookLog.d(
                                        "MockDeviceInfo",
                                        "legacy_spoof path=Status(SyncHdr).TargetRef before=${maskImeiValue(origRef)} after=${
                                            maskImeiValue(
                                                nextRef,
                                            )
                                        }",
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (correlatorOverride != null && cmd.javaClass.name == "com.funambol.framework.core.Alert") {
                val origCorrelator = invokeNoArg(cmd, "getCorrelator") as? String
                if (origCorrelator != null && invokeOneArg(
                        cmd,
                        "setCorrelator",
                        String::class.java,
                        correlatorOverride,
                    )
                ) {
                    HookLog.d(
                        "MockDeviceInfo",
                        "legacy_spoof path=Alert.Correlator before=$origCorrelator after=$correlatorOverride",
                    )
                }
            }

            val items = invokeNoArg(cmd, "getItems") as? List<*> ?: continue
            val cmdName = invokeNoArg(cmd, "getName") as? String ?: cmd.javaClass.simpleName
            for (item in items) {
                if (item == null) continue
                val locUri = invokeNoArg(invokeNoArg(item, "getSource"), "getLocURI") as? String ?: continue
                val tail = locUri.substringAfterLast('/')
                val overrideVal = overrides[tail] ?: continue
                val dataObj = invokeNoArg(item, "getData")
                val origData = if (dataObj != null) invokeNoArg(dataObj, "getData") as? String else null
                val nextData = if (tail == "DevId") formatDevIdForValue(origData, overrideVal) else overrideVal
                if (setItemDataValue(item, dataObj, nextData)) {
                    HookLog.d(
                        "MockDeviceInfo",
                        "legacy_spoof cmd=$cmdName uri=$locUri tail=$tail before=${
                            formatFieldForLog(
                                tail,
                                origData,
                            )
                        } after=${formatFieldForLog(tail, nextData)}",
                    )
                }
            }
        }
    }

    private fun setItemDataValue(item: Any, dataObj: Any?, value: String): Boolean {
        if (dataObj != null) {
            return invokeOneArg(dataObj, "setData", String::class.java, value)
        }
        return runCatching {
            val complexDataCls =
                Class.forName("com.funambol.framework.core.ComplexData", false, item.javaClass.classLoader)
            val created = complexDataCls.getConstructor(String::class.java).newInstance(value)
            invokeOneArg(item, "setData", complexDataCls, created)
        }.getOrDefault(false)
    }

    private fun extractMoString(probe: ByteArray, offset: Int, ret: Int): String {
        if (probe.isEmpty()) return ""
        val start = if (offset in 1 until probe.size && probe[0] == 0.toByte()) offset else 0
        val end = if (ret > 0) {
            (start + ret).coerceIn(start, probe.size)
        } else {
            var i = start
            while (i < probe.size && probe[i] != 0.toByte()) i++
            i
        }
        return String(probe, start, end - start, Charsets.UTF_8).trimEnd('\u0000')
    }

    private fun formatDevIdForValue(orig: String?, spoofedWithPrefix: String): String {
        val raw = if (spoofedWithPrefix.startsWith("IMEI:", ignoreCase = true)) {
            spoofedWithPrefix.substring(5)
        } else {
            spoofedWithPrefix
        }
        return when {
            orig != null && orig.startsWith("IMEI:", ignoreCase = true) -> "IMEI:$raw"
            !orig.isNullOrEmpty() -> raw
            else -> spoofedWithPrefix
        }
    }

    private fun withPrefix(tail: String, v: String): String =
        if (tail == "DevId" && !v.startsWith("IMEI:", ignoreCase = true)) "IMEI:$v" else v
}

