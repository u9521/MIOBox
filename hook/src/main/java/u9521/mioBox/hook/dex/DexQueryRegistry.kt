package u9521.mioBox.hook.dex

import u9521.mioBox.config.deobfuscation.DexPackageSpec
import u9521.mioBox.config.model.PrefKey
import u9521.mioBox.hook.components.launcher.LauncherDexQueries
import u9521.mioBox.hook.components.permissioncontroller.PermissionControllerDexQueries
import u9521.mioBox.hook.components.recommend.RecommendDexQueries
import u9521.mioBox.hook.components.systemui.SystemUIDexQueries
import u9521.mioBox.hook.components.systemupdate.SystemUpdateDexQueries

/** Package-scoped reference to a declared [DexQuery]. */
data class DexQueryRef(
    val packageName: String,
    val queryId: String,
)

/** Central catalog of all package [ScopeDexQuerySet] and derived spec / feature indices. */
object DexQueryRegistry {
    val SCOPES: List<ScopeDexQuerySet> = listOf(
        LauncherDexQueries,
        PermissionControllerDexQueries,
        SystemUIDexQueries,
        SystemUpdateDexQueries,
        RecommendDexQueries,
    )

    private val scopeByPackage: Map<String, ScopeDexQuerySet>
    private val specByPackage: Map<String, DexPackageSpec>
    private val featureToQueries: Map<String, List<DexQueryRef>>

    val SPECS: List<DexPackageSpec>
    val REQUIRING: List<String>

    init {
        val scopesMap = LinkedHashMap<String, ScopeDexQuerySet>(SCOPES.size)
        val specsList = ArrayList<DexPackageSpec>(SCOPES.size)
        val specsMap = LinkedHashMap<String, DexPackageSpec>(SCOPES.size)
        val featToQ = LinkedHashMap<String, LinkedHashSet<DexQueryRef>>()

        for (scope in SCOPES) {
            check(scopesMap.put(scope.packageName, scope) == null) {
                "Duplicate ScopeDexQuerySet packageName '${scope.packageName}'"
            }
            scope.validateContract()

            val spec = scope.toSpec()
            specsList.add(spec)
            specsMap[scope.packageName] = spec

            for (q in scope.allQueries) {
                val ref = DexQueryRef(scope.packageName, q.id)
                for (feature in q.features) {
                    featToQ.getOrPut(feature.name) { LinkedHashSet() }.add(ref)
                }
            }
        }

        scopeByPackage = scopesMap
        SPECS = specsList.toList()
        specByPackage = specsMap
        REQUIRING = specsList.map { it.packageName }
        featureToQueries = featToQ.mapValues { (_, refs) -> refs.toList() }
    }

    fun specOf(packageName: String): DexPackageSpec? = specByPackage[packageName]

    fun scopeOf(packageName: String): ScopeDexQuerySet? = scopeByPackage[packageName]

    fun queriesFor(key: PrefKey<*>): List<DexQueryRef> = featureToQueries[key.name].orEmpty()

    fun queriesFor(keyName: String): List<DexQueryRef> = featureToQueries[keyName].orEmpty()
}
