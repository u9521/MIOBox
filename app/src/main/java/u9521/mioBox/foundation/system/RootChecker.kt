package u9521.mioBox.foundation.system

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

@Immutable
data class RootInfo(
    val hasSu: Boolean = false,
    val suUser: String = "",
    val suUid: Int = -1,
    val suGroup: String = "",
    val suGid: Int = -1,
    val groupIds: Set<Int> = emptySet(),
    val selinuxContext: String = "",
    val capabilities: LinuxCapabilities = LinuxCapabilities(),
    val seccompStatus: Int = -1, // 0: disabled, 1: strict, 2: filter, -1: unknown
) {
    val inReadprocGroup: Boolean
        get() = groupIds.contains(3009)

    val hasKillCapability: Boolean
        get() = capabilities.has(Capabilities.CAP_KILL)

    val hasPtraceCapability: Boolean
        get() = capabilities.has(Capabilities.CAP_SYS_PTRACE)

    /**
     * am force-stop execution requires UID to be 0 (root), 1000 (system), or 2000 (shell).
     */
    val isUidValidForForceStop: Boolean
        get() = suUid in ALLOWED_FORCE_STOP_UIDS

    val hasProcReadPermission: Boolean
        get() = hasPtraceCapability || inReadprocGroup

    /**
     * Checks if the SU process has all core privileges:
     * 1. Has SU
     * 2. UID is 0, 1000, or 2000 for am force-stop
     * 3. Has CAP_KILL
     * 4. Has PTRACE or in readproc (3009) group
     */
    val isComplete: Boolean
        get() = hasSu && isUidValidForForceStop && hasKillCapability && hasProcReadPermission

    /**
     * Supplementary groups display:
     * Only displays readproc. If other supplementary groups exist, append "...".
     */
    fun formatSupplementaryGroups(): String {
        val supp = groupIds - suGid
        if (supp.isEmpty()) return ""
        val hasReadproc = supp.contains(3009)
        val hasOthers = supp.any { it != 3009 }
        val items = mutableListOf<String>()
        if (hasReadproc) items.add("readproc")
        if (hasOthers) items.add("...")
        return items.joinToString(", ")
    }

    companion object {
        val ALLOWED_FORCE_STOP_UIDS = setOf(0, 1000, 2000)
    }
}

private val UID_REGEX = Regex("""uid=(\d+)(?:\(([^)]+)\))?""")
private val GID_REGEX = Regex("""gid=(\d+)(?:\(([^)]+)\))?""")
private val GROUPS_REGEX = Regex("""groups=(\S+)""")
private val NUMBER_REGEX = Regex("""\b(\d+)\b""")
private val CONTEXT_REGEX = Regex("""context=(\S+)""")
private val CAP_EFF_REGEX = Regex("""CapEff:\s*([0-9a-fA-F]+)""")
private val SECCOMP_REGEX = Regex("""Seccomp:\s*(\d+)""")
private val STATUS_UID_REGEX = Regex("""Uid:\s*(\d+)""")
private val STATUS_GID_REGEX = Regex("""Gid:\s*(\d+)""")
private val STATUS_GROUPS_REGEX = Regex("""Groups:\s*(.*)""")
private val WHITESPACE_REGEX = Regex("""\s+""")

object RootChecker {
    private const val ID = "===ID==="
    private const val ATTR = "===ATTR==="
    private const val STATUS = "===STATUS==="
    private const val END = "===END==="
    private const val SCRIPT =
        "echo '$ID'; id 2>/dev/null; echo '$ATTR'; cat /proc/self/attr/current 2>/dev/null; echo '$STATUS'; cat /proc/self/status 2>/dev/null; echo '$END'"

    @Volatile
    var cachedRootInfo: RootInfo? = null
        private set

    suspend fun queryRootInfo(force: Boolean = false): RootInfo = withContext(Dispatchers.IO) {
        if (!force && cachedRootInfo != null) {
            return@withContext cachedRootInfo!!
        }

        var process: Process? = null
        try {
            val output = withTimeoutOrNull(4000L.milliseconds) {
                val p = ProcessBuilder("su", "-c", SCRIPT).redirectErrorStream(true).start()
                process = p
                val text = p.inputStream.bufferedReader().use { it.readText() }
                val exitCode = p.waitFor()

                if (exitCode == 0) text else null
            }
            val result = if (output != null) {
                parseOutput(output)
            } else {
                process?.destroyForcibly()
                RootInfo(hasSu = false)
            }
            cachedRootInfo = result
            result
        } catch (_: Throwable) {
            process?.destroyForcibly()
            val result = RootInfo(hasSu = false)
            cachedRootInfo = result
            result
        }
    }

    private fun extractSection(output: String, startTag: String, endTag: String): String {
        return output.substringAfter(startTag, "").substringBefore(endTag, "").trim()
    }

    internal fun parseOutput(output: String): RootInfo {
        var user = ""
        var uid = -1
        var group = ""
        var gid = -1
        val groupIds = mutableSetOf<Int>()
        var selinuxContext = ""
        var capHex = ""
        var seccomp = -1

        val idSection = extractSection(output, ID, ATTR)
        val attrSection = extractSection(output, ATTR, STATUS)
        val statusSection = extractSection(output, STATUS, END)

        // 1. Parse id section
        if (idSection.isNotEmpty()) {
            val uidMatch = UID_REGEX.find(idSection)
            if (uidMatch != null) {
                uid = uidMatch.groupValues[1].toIntOrNull() ?: -1
                val name = uidMatch.groupValues[2]
                user = if (name.isNotEmpty()) name else if (uid == 0) "root" else if (uid >= 0) "uid:$uid" else ""
            }

            val gidMatch = GID_REGEX.find(idSection)
            if (gidMatch != null) {
                gid = gidMatch.groupValues[1].toIntOrNull() ?: -1
                val gName = gidMatch.groupValues[2]
                group = if (gName.isNotEmpty()) gName else if (gid == 0) "root" else if (gid >= 0) "gid:$gid" else ""
                if (gid >= 0) groupIds.add(gid)
            }

            val groupsMatch = GROUPS_REGEX.find(idSection)
            if (groupsMatch != null) {
                val raw = groupsMatch.groupValues[1]
                NUMBER_REGEX.findAll(raw).forEach { match ->
                    match.value.toIntOrNull()?.let { groupIds.add(it) }
                }
            }

            val ctxMatch = CONTEXT_REGEX.find(idSection)
            if (ctxMatch != null) {
                selinuxContext = ctxMatch.groupValues[1].trim()
            }
        }

        // 2. Fallback: parse attr section if context not present in id
        if (selinuxContext.isEmpty() || selinuxContext == "unknown") {
            val trimmedAttr = attrSection.lines().firstOrNull()?.trim().orEmpty()
            if (trimmedAttr.isNotEmpty() && trimmedAttr.contains(":")) {
                selinuxContext = trimmedAttr
            }
        }

        // 3. Parse status section
        if (statusSection.isNotEmpty()) {
            val capMatch = CAP_EFF_REGEX.find(statusSection)
            if (capMatch != null) {
                capHex = capMatch.groupValues[1].trim()
            }

            val seccompMatch = SECCOMP_REGEX.find(statusSection)
            if (seccompMatch != null) {
                seccomp = seccompMatch.groupValues[1].toIntOrNull() ?: -1
            }

            if (uid == -1) {
                val uidStatusMatch = STATUS_UID_REGEX.find(statusSection)
                if (uidStatusMatch != null) {
                    uid = uidStatusMatch.groupValues[1].toIntOrNull() ?: -1
                    if (user.isEmpty() && uid >= 0) {
                        user = if (uid == 0) "root" else "uid:$uid"
                    }
                }
            }

            if (gid == -1) {
                val gidStatusMatch = STATUS_GID_REGEX.find(statusSection)
                if (gidStatusMatch != null) {
                    gid = gidStatusMatch.groupValues[1].toIntOrNull() ?: -1
                    if (group.isEmpty() && gid >= 0) {
                        group = if (gid == 0) "root" else "gid:$gid"
                    }
                    if (gid >= 0) groupIds.add(gid)
                }
            }

            val groupsStatusMatch = STATUS_GROUPS_REGEX.find(statusSection)
            if (groupsStatusMatch != null) {
                val raw = groupsStatusMatch.groupValues[1]
                raw.trim().split(WHITESPACE_REGEX).forEach { token ->
                    token.toIntOrNull()?.let { groupIds.add(it) }
                }
            }
        }

        return RootInfo(
            hasSu = true,
            suUser = user,
            suUid = uid,
            suGroup = group,
            suGid = gid,
            groupIds = groupIds,
            selinuxContext = selinuxContext,
            capabilities = LinuxCapabilities(capHex),
            seccompStatus = seccomp,
        )
    }
}
