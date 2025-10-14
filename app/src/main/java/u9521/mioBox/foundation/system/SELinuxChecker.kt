package u9521.mioBox.foundation.system

import java.io.File
import java.io.FileInputStream

/**
 * Returns the raw SELinux status string ("Enforcing", "Permissive", "Disabled", or "Unknown").
 * Directly reads /sys/fs/selinux/enforce.
 * Safe to call from any thread (IO recommended).
 */
fun getSELinuxStatusRaw(): String {
    return try {
        val content = FileInputStream("/sys/fs/selinux/enforce").bufferedReader().use { it.readText() }.trim()
        when (content) {
            "1" -> "Enforcing"
            "0" -> "Permissive"
            else -> "Unknown"
        }
    } catch (e: Throwable) {
        val msg = e.message.orEmpty()
        if (msg.contains("Permission denied", ignoreCase = true) ||
            msg.contains("EACCES", ignoreCase = true) ||
            e is SecurityException
        ) {
            "Enforcing"
        } else if (!File("/sys/fs/selinux").exists()) {
            "Disabled"
        } else {
            "Unknown"
        }
    }
}
