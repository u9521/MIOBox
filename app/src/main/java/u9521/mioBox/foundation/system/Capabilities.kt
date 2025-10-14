@file:Suppress("unused")

package u9521.mioBox.foundation.system

import android.system.Os
import androidx.compose.runtime.Immutable
import java.math.BigInteger

enum class Capabilities(val id: Int, val cap: String) {
    CAP_CHOWN(id = 0, cap = "CHOWN"),
    CAP_DAC_OVERRIDE(id = 1, cap = "DAC_OVERRIDE"),
    CAP_DAC_READ_SEARCH(id = 2, cap = "DAC_READ_SEARCH"),
    CAP_FOWNER(id = 3, cap = "FOWNER"),
    CAP_FSETID(id = 4, cap = "FSETID"),
    CAP_KILL(id = 5, cap = "KILL"),
    CAP_SETGID(id = 6, cap = "SETGID"),
    CAP_SETUID(id = 7, cap = "SETUID"),
    CAP_SETPCAP(id = 8, cap = "SETPCAP"),
    CAP_LINUX_IMMUTABLE(id = 9, cap = "LINUX_IMMUTABLE"),
    CAP_NET_BIND_SERVICE(id = 10, cap = "NET_BIND_SERVICE"),
    CAP_NET_BROADCAST(id = 11, cap = "NET_BROADCAST"),
    CAP_NET_ADMIN(id = 12, cap = "NET_ADMIN"),
    CAP_NET_RAW(id = 13, cap = "NET_RAW"),
    CAP_IPC_LOCK(id = 14, cap = "IPC_LOCK"),
    CAP_IPC_OWNER(id = 15, cap = "IPC_OWNER"),
    CAP_SYS_MODULE(id = 16, cap = "SYS_MODULE"),
    CAP_SYS_RAWIO(id = 17, cap = "SYS_RAWIO"),
    CAP_SYS_CHROOT(id = 18, cap = "SYS_CHROOT"),
    CAP_SYS_PTRACE(id = 19, cap = "SYS_PTRACE"),
    CAP_SYS_PACCT(id = 20, cap = "SYS_PACCT"),
    CAP_SYS_ADMIN(id = 21, cap = "SYS_ADMIN"),
    CAP_SYS_BOOT(id = 22, cap = "SYS_BOOT"),
    CAP_SYS_NICE(id = 23, cap = "SYS_NICE"),
    CAP_SYS_RESOURCE(id = 24, cap = "SYS_RESOURCE"),
    CAP_SYS_TIME(id = 25, cap = "SYS_TIME"),
    CAP_SYS_TTY_CONFIG(id = 26, cap = "SYS_TTY_CONFIG"),
    CAP_MKNOD(id = 27, cap = "MKNOD"),
    CAP_LEASE(id = 28, cap = "LEASE"),
    CAP_AUDIT_WRITE(id = 29, cap = "AUDIT_WRITE"),
    CAP_AUDIT_CONTROL(id = 30, cap = "AUDIT_CONTROL"),
    CAP_SETFCAP(id = 31, cap = "SETFCAP"),
    CAP_MAC_OVERRIDE(id = 32, cap = "MAC_OVERRIDE"),
    CAP_MAC_ADMIN(id = 33, cap = "MAC_ADMIN"),
    CAP_SYSLOG(id = 34, cap = "SYSLOG"),
    CAP_WAKE_ALARM(id = 35, cap = "WAKE_ALARM"),
    CAP_BLOCK_SUSPEND(id = 36, cap = "BLOCK_SUSPEND"),
    CAP_AUDIT_READ(id = 37, cap = "AUDIT_READ"),
    CAP_PERFMON(id = 38, cap = "PERFMON"),
    CAP_BPF(id = 39, cap = "BPF"),
    CAP_CHECKPOINT_RESTORE(id = 40, cap = "CHECKPOINT_RESTORE");
}

object KernelCapHelper {
    val capLastCap: Int by lazy {
        resolveCapLastCap()
    }

    private fun resolveCapLastCap(): Int {
        try {
            val release = Os.uname().release
            val match = Regex("""^(\d+)\.(\d+)""").find(release)
            if (match != null) {
                val major = match.groupValues[1].toIntOrNull() ?: 5
                val minor = match.groupValues[2].toIntOrNull() ?: 10
                return when {
                    major > 5 || (major == 5 && minor >= 8) -> 40
                    major > 3 || (major == 3 && minor >= 16) -> 37
                    major == 3 && minor >= 5 -> 36
                    major == 3 -> 35
                    major == 2 && minor == 6 -> 34
                    else -> 40
                }
            }
        } catch (_: Throwable) {
            // Ignore
        }

        return 40
    }
}

@Immutable
data class LinuxCapabilities(
    val rawHex: String = "",
) {
    val mask: BigInteger by lazy {
        runCatching { BigInteger(rawHex, 16) }.getOrDefault(BigInteger.ZERO)
    }

    fun has(capability: Capabilities): Boolean = mask.testBit(capability.id)
    fun has(bit: Int): Boolean = mask.testBit(bit)
    fun hasAll(vararg capabilities: Capabilities): Boolean = capabilities.all { has(it) }
    fun hasAny(vararg capabilities: Capabilities): Boolean = capabilities.any { has(it) }
    val isEmpty: Boolean get() = rawHex.isEmpty() || mask == BigInteger.ZERO

    /**
     * Checks if all capabilities are granted, bounded by the running kernel's CAP_LAST_CAP.
     */
    val isFull: Boolean
        get() = isFull(KernelCapHelper.capLastCap)

    fun isFull(lastCap: Int = KernelCapHelper.capLastCap): Boolean {
        return !isEmpty && (0..lastCap).all { mask.testBit(it) }
    }

    fun formatDisplay(
        fullText: String,
        noneText: String,
        lastCap: Int = KernelCapHelper.capLastCap,
    ): String {
        if (isEmpty) return noneText
        if (isFull(lastCap)) return fullText
        val items = mutableListOf<String>()
        if (has(Capabilities.CAP_KILL)) items.add(Capabilities.CAP_KILL.cap)
        if (has(Capabilities.CAP_SYS_PTRACE)) items.add(Capabilities.CAP_SYS_PTRACE.cap)
        val hasOthers = (0..lastCap).any {
            it != Capabilities.CAP_KILL.id && it != Capabilities.CAP_SYS_PTRACE.id && mask.testBit(it)
        }
        if (hasOthers) items.add("...")
        return if (items.isEmpty()) noneText else items.joinToString(", ")
    }
}
