package u9521.mioBox.foundation.dexkit

import androidx.core.content.edit
import io.github.libxposed.service.XposedService
import u9521.mioBox.config.PrefsGroups
import u9521.mioBox.config.deobfuscation.DexTable

/** Reads/writes deobfuscation tables through the framework RemotePreferences group. */
class DexTableStore(private val service: XposedService) {
    private val prefs get() = service.getRemotePreferences(PrefsGroups.DEX_TABLE)

    fun get(pkg: String): DexTable? = runCatching { DexTable.fromJson(prefs.getString(pkg, null)) }.getOrNull()

    fun put(table: DexTable) {
        runCatching { prefs.edit { putString(table.packageName, table.toJson()) } }
    }

    @Suppress("unused")
    fun remove(pkg: String) {
        runCatching { prefs.edit { remove(pkg) } }
    }
}
