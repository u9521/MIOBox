package u9521.mioBox.hook.components.systemupdate

import io.github.libxposed.api.XposedInterface
import u9521.mioBox.hook.base.HookLog
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * Shared helpers for the com.zte.zdm legacy SyncML (Funambol/JiBX) hooks and IMEI log masking.
 *
 * MockDeviceInfo must run before LogUpdate on d1.b.c(SyncML, c1.a); libxposed executes hooks
 * with higher integer priority first on entry.
 */
internal object LegacySyncMlSupport {
    const val MOCK_HOOK_PRIORITY: Int = XposedInterface.PRIORITY_DEFAULT + 100
    const val LOG_HOOK_PRIORITY: Int = XposedInterface.PRIORITY_DEFAULT - 100

    private val methodCache = ConcurrentHashMap<MethodKey, Method>()
    private val sentinelMissingMethod: Method = Any::class.java.getMethod("toString")

    private val imeiTokenRegex = Regex("""(?i)IMEI:([0-9A-Za-z*]{1,32})""")
    private val syncHdrBlockRegex = Regex("""<SyncHdr\b[^>]*>.*?</SyncHdr>""", RegexOption.DOT_MATCHES_ALL)
    private val sourceLocUriRegex = Regex(
        """(<Source>\s*<LocURI>(?:<!\[CDATA\[)?)([^<\]]+?)((?:\]\]>)?</LocURI>\s*</Source>)""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val targetNumericLocUriRegex = Regex(
        """(<Target>\s*<LocURI>(?:<!\[CDATA\[)?)([0-9]{10,20})((?:\]\]>)?</LocURI>\s*</Target>)""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val refNumericRegex = Regex(
        """(<(?:TargetRef|SourceRef)>\s*(?:<!\[CDATA\[)?)([0-9]{10,20})((?:]]>)?\s*</(?:TargetRef|SourceRef)>)""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val itemBlockRegex = Regex("""<Item\b[^>]*>.*?</Item>""", RegexOption.DOT_MATCHES_ALL)
    private val dataTagRegex =
        Regex("""(<Data\b[^>]*>(?:<!\[CDATA\[)?)([^<\]]+?)((?:\]\]>)?</Data>)""", RegexOption.DOT_MATCHES_ALL)

    private data class MethodKey(
        val cls: Class<*>,
        val name: String,
        val param: Class<*>?,
    )

    /** Masks the middle portion of an IMEI / DevId value with '*' placeholders. */
    fun maskImeiValue(raw: String?): String {
        if (raw == null) return "null"
        if (raw.isEmpty()) return ""
        val hasPrefix = raw.regionMatches(0, "IMEI:", 0, 5, ignoreCase = true)
        val prefix = if (hasPrefix) raw.substring(0, 5) else ""
        val body = raw.substring(prefix.length)
        val len = body.length
        if (len == 0) return prefix
        val masked = when {
            len <= 2 -> "*".repeat(len)
            len <= 5 -> "${body.first()}${"*".repeat(len - 2)}${body.last()}"
            len <= 9 -> "${body.take(2)}${"*".repeat(len - 4)}${body.takeLast(2)}"
            else -> "${body.take(4)}${"*".repeat(len - 8)}${body.takeLast(4)}"
        }
        return prefix + masked
    }

    /** Formats a MO or SyncML field value for logging, masking IMEI when tail is DevId. */
    fun formatFieldForLog(tail: String?, value: String?): String =
        if (tail == "DevId") maskImeiValue(value) else (value ?: "null")

    /** Masks IMEI tokens and DevId / SyncHdr device identifiers inside SyncML XML or summaries. */
    fun sanitizeSyncMlPayload(payload: String?): String {
        if (payload == null) return "null"
        if (payload.isEmpty()) return ""
        var out = imeiTokenRegex.replace(payload) { m -> maskImeiValue(m.value) }
        out = syncHdrBlockRegex.replace(out) { hdrMatch ->
            var hdr = sourceLocUriRegex.replace(hdrMatch.value) { m ->
                val inner = m.groupValues[2]
                val safe = if (inner.startsWith("./") || inner.startsWith("http", ignoreCase = true)) {
                    inner
                } else {
                    maskImeiValue(inner)
                }
                m.groupValues[1] + safe + m.groupValues[3]
            }
            hdr = targetNumericLocUriRegex.replace(hdr) { m ->
                m.groupValues[1] + maskImeiValue(m.groupValues[2]) + m.groupValues[3]
            }
            hdr
        }
        out = refNumericRegex.replace(out) { m ->
            m.groupValues[1] + maskImeiValue(m.groupValues[2]) + m.groupValues[3]
        }
        out = itemBlockRegex.replace(out) { itemMatch ->
            val block = itemMatch.value
            if (!block.contains("/DevId")) {
                block
            } else {
                dataTagRegex.replace(block) { m ->
                    m.groupValues[1] + maskImeiValue(m.groupValues[2]) + m.groupValues[3]
                }
            }
        }
        return out
    }

    fun invokeNoArg(target: Any?, methodName: String): Any? {
        if (target == null) return null
        val m = findMethod(target.javaClass, methodName, null) ?: return null
        return runCatching { m.invoke(target) }
            .onFailure {
                HookLog.d(
                    "LegacySyncMl",
                    "invoke_failed cls=${target.javaClass.name} method=$methodName err=${it.javaClass.simpleName}",
                )
            }
            .getOrNull()
    }

    fun invokeOneArg(target: Any?, methodName: String, paramType: Class<*>, arg: Any?): Boolean {
        if (target == null) return false
        val m = findMethod(target.javaClass, methodName, paramType) ?: return false
        return runCatching { m.invoke(target, arg) }
            .onFailure {
                HookLog.w(
                    "LegacySyncMl",
                    "invoke_failed cls=${target.javaClass.name} method=$methodName",
                    it,
                )
            }
            .isSuccess
    }

    /** Marshals a Funambol SyncML object to XML via com.funambol.framework.core.Util.toXML(SyncML). */
    fun marshalSyncMlXml(syncMl: Any): String? = runCatching {
        val loader = syncMl.javaClass.classLoader
        val utilCls = Class.forName("com.funambol.framework.core.Util", false, loader)
        val toXml = findMethod(utilCls, "toXML", syncMl.javaClass) ?: return null
        toXml.invoke(null, syncMl) as? String
    }.getOrNull()

    /** Builds a compact, IMEI-masked DOM summary when XML marshaling is unavailable. */
    fun summarizeSyncMl(syncMl: Any): String {
        val hdr = invokeNoArg(syncMl, "getSyncHdr")
        val sessionId = invokeNoArg(invokeNoArg(hdr, "getSessionID"), "getSessionID") as? String
        val msgId = invokeNoArg(hdr, "getMsgID") as? String
        val targetUri = invokeNoArg(invokeNoArg(hdr, "getTarget"), "getLocURI") as? String
        val sourceUri = maskImeiValue(invokeNoArg(invokeNoArg(hdr, "getSource"), "getLocURI") as? String)
        val body = invokeNoArg(syncMl, "getSyncBody")
        val cmds = invokeNoArg(body, "getCommands") as? List<*>
        val cmdSummaries = ArrayList<String>()
        if (cmds != null) {
            appendCommandSummaries(cmds, cmdSummaries)
        }
        return "SyncML(hdr=[sid=$sessionId,msg=$msgId,target=$targetUri,source=$sourceUri],cmds=[${
            cmdSummaries.joinToString(
                "; ",
            )
        }])"
    }

    private fun appendCommandSummaries(cmds: List<*>, out: MutableList<String>) {
        for (cmd in cmds) {
            if (cmd == null) continue
            val nested = invokeNoArg(cmd, "getCommands") as? List<*>
            if (nested != null) {
                appendCommandSummaries(nested, out)
            }
            val name = invokeNoArg(cmd, "getName") as? String ?: cmd.javaClass.simpleName
            val items = invokeNoArg(cmd, "getItems") as? List<*>
            val parts = ArrayList<String>()
            if (name == "Alert") {
                val alertData = invokeNoArg(cmd, "getData")
                val correlator = invokeNoArg(cmd, "getCorrelator") as? String
                parts.add("data=$alertData")
                if (correlator != null) parts.add("correlator=$correlator")
            } else if (name == "Status") {
                val statusCmd = invokeNoArg(cmd, "getCmd") as? String
                val statusCode = invokeNoArg(invokeNoArg(cmd, "getData"), "getData") as? String
                parts.add("cmd=$statusCmd,code=$statusCode")
            }
            if (items != null) {
                for (item in items) {
                    if (item == null) continue
                    val locUri = invokeNoArg(invokeNoArg(item, "getSource"), "getLocURI") as? String
                        ?: invokeNoArg(invokeNoArg(item, "getTarget"), "getLocURI") as? String
                    val tail = locUri?.substringAfterLast('/')
                    val rawVal = invokeNoArg(invokeNoArg(item, "getData"), "getData") as? String
                    val safeVal = formatFieldForLog(tail, rawVal)
                    parts.add("${locUri ?: "item"}=$safeVal")
                }
            }
            out.add("$name(${parts.joinToString(",")})")
        }
    }

    private fun findMethod(cls: Class<*>, name: String, paramType: Class<*>?): Method? {
        val key = MethodKey(cls, name, paramType)
        val cached = methodCache[key]
        if (cached != null) {
            return if (cached === sentinelMissingMethod) null else cached
        }
        val resolved = runCatching {
            if (paramType == null) cls.getMethod(name) else cls.getMethod(name, paramType)
        }.getOrNull()
        methodCache[key] = resolved ?: sentinelMissingMethod
        return resolved
    }
}
