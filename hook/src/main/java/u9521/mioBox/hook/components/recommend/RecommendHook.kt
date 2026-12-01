package u9521.mioBox.hook.components.recommend

import u9521.mioBox.hook.base.AppHook
import u9521.mioBox.hook.dex.DexQuery
import u9521.mioBox.hook.dex.ScopeDexQuerySet
import u9521.mioBox.hook.kernel.FeaturePlugin

private const val PKG_RECOMMEND = "com.zte.recommend"

/** Hooks for `com.zte.recommend` (freeform floating-icon limit). */
object RecommendHook : AppHook {
    override val packages: List<String> = listOf(PKG_RECOMMEND)

    override val plugins: List<FeaturePlugin<*>> = listOf(
        RemoveWindowReplyIconLimit,
    )
}

/** Deobfuscation contract for `com.zte.recommend`. */
object RecommendDexQueries : ScopeDexQuerySet(
    packageName = PKG_RECOMMEND,
    schemaVersion = 2,
) {
    override val queries: List<DexQuery<*>> = listOf(WindowReplyIconLimitDexQueries.wrIconLimit)
}
