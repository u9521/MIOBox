package u9521.mioBox.config.deobfuscation

import java.io.File
import java.util.zip.ZipFile

/** CRC of one dex entry inside an APK (from the zip central directory, no content read). */
data class DexEntryCrc(val dexName: String, val crc: Long)

/** Reads/compares the CRC32 of every classes*.dex entry in an APK. */
object DexCrc {
    private val DEX_NAME = Regex("^classes\\d*\\.dex$")

    /** Returns the sorted per-dex CRC list, or null when the APK cannot be read. */
    fun read(apkPath: String): List<DexEntryCrc>? = runCatching {
        ZipFile(File(apkPath)).use { zf ->
            val list = mutableListOf<DexEntryCrc>()
            val e = zf.entries()
            while (e.hasMoreElements()) {
                val en = e.nextElement()
                if (DEX_NAME.matches(en.name)) list.add(DexEntryCrc(en.name, en.crc))
            }
            list.sortBy { it.dexName }
            list
        }
    }.getOrNull()

    /** True only when both lists are non-empty and identical. */
    fun matches(stored: List<DexEntryCrc>?, current: List<DexEntryCrc>?): Boolean {
        return !(stored.isNullOrEmpty() || current.isNullOrEmpty()) && stored == current
    }
}
