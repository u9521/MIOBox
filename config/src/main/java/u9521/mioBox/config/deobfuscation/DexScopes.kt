package u9521.mioBox.config.deobfuscation

/** Per-package deobfuscation schema version and expected query IDs. */
data class DexPackageSpec(
    val packageName: String,
    /** Bump only this package's version when its query matchers change. */
    val schemaVersion: Int,
    val queryIds: Set<String>,
)

/** Packages whose hooks depend on a precomputed DexKit table. */
object DexScopes {
    val SPECS: List<DexPackageSpec> = listOf(
        DexPackageSpec(
            packageName = "com.zte.mifavor.launcher",
            schemaVersion = 5,
            queryIds = setOf(
                DexQueries.LAUNCHER_UNHIDE_BLACKLIST,
                DexQueries.LAUNCHER_ALLOW_REMOVE_MINORS,
                DexQueries.LAUNCHER_ASSIST_GATE,
                DexQueries.LAUNCHER_ALL_APPS_STATE,
                DexQueries.LAUNCHER_STATE_MANAGER_GET_STATE,
                DexQueries.LAUNCHER_STATE_MANAGER_GET_TARGET_STATE,
                DexQueries.LAUNCHER_STATE_MANAGER_GET_STABLE_STATE,
                DexQueries.LAUNCHER_ALL_APPS_UPDATE_COLORS,
                DexQueries.LAUNCHER_ALL_APPS_ADAPTER_STYLE,
                DexQueries.LAUNCHER_ALL_APPS_ADAPTER_BIND,
                DexQueries.LAUNCHER_MFV_UTILS_SYSUI_FLAGS,
                DexQueries.LAUNCHER_TEXT_SHADOW_HELPER,
                DexQueries.LAUNCHER_BUBBLE_TEXT_COLOR_FIELD,
                DexQueries.LAUNCHER_BUBBLE_TEXT_COLOR_LIST_FIELD,
                DexQueries.LAUNCHER_BUBBLE_TEXT_ALPHA_FIELD,
            ),
        ),
        DexPackageSpec(
            packageName = "com.android.permissioncontroller",
            schemaVersion = 2,
            queryIds = setOf(DexQueries.PERMCTRL_THIRDPARTY_LAUNCHER),
        ),
        DexPackageSpec(
            packageName = "com.android.systemui",
            schemaVersion = 1,
            queryIds = setOf(DexQueries.SYSTEMUI_NETSPEED_RUNNER),
        ),
        DexPackageSpec(
            packageName = "com.zte.zdm",
            schemaVersion = 1,
            queryIds = setOf(
                DexQueries.ZDM_LOG_HTTP_EXEC,
                DexQueries.ZDM_MO_DISPATCH,
                DexQueries.ZDM_LEGACY_SYNCML_SEND,
            ),
        ),
        DexPackageSpec(
            packageName = "com.zte.recommend",
            schemaVersion = 1,
            queryIds = setOf(DexQueries.RECOMMEND_WR_ICON_LIMIT),
        ),
    )

    private val byPackage: Map<String, DexPackageSpec> = SPECS.associateBy { it.packageName }

    private val packageByQuery: Map<String, String> = buildMap {
        for (spec in SPECS) {
            for (id in spec.queryIds) put(id, spec.packageName)
        }
    }

    val REQUIRING: List<String> = SPECS.map { it.packageName }

    fun specOf(packageName: String): DexPackageSpec? = byPackage[packageName]

    fun schemaVersionOf(packageName: String): Int? = byPackage[packageName]?.schemaVersion

    fun expectedQueriesOf(packageName: String): Set<String> = byPackage[packageName]?.queryIds.orEmpty()

    fun packageOfQuery(queryId: String): String? = packageByQuery[queryId]
}
