package u9521.mioBox.config

/** RemotePreferences group names shared between the UI app and the hooked processes. */
object PrefsGroups {
    /** Module configuration values. */
    const val CONFIG = "miobox_config"

    /** Precomputed deobfuscation tables (one JSON string per target package). */
    const val DEX_TABLE = "miobox_dexkit"
}
