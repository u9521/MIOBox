package u9521.mioBox.hook.components.systemupdate

import u9521.mioBox.hook.base.AppHook
import u9521.mioBox.hook.dex.DexQuery
import u9521.mioBox.hook.dex.ScopeDexQuerySet
import u9521.mioBox.hook.kernel.FeaturePlugin

private const val PKG_ZDM = "com.zte.zdm"

/** com.zte.zdm hooks (DexKit-table driven + UpdateEngine/update log). */
object SystemUpdaterHook : AppHook {
    override val packages: List<String> = listOf(PKG_ZDM)

    override val plugins: List<FeaturePlugin<*>> = listOf(BlockUpdate, LogUpdate, MockDeviceInfo)
}

/** Deobfuscation contract for `com.zte.zdm`. */
object SystemUpdateDexQueries : ScopeDexQuerySet(
    packageName = PKG_ZDM,
    schemaVersion = 2,
) {
    override val queries: List<DexQuery<*>> = listOf(
        ZdmDexQueries.logHttpExec,
        ZdmDexQueries.moDispatch,
        ZdmDexQueries.legacySyncmlSend,
    )
}
