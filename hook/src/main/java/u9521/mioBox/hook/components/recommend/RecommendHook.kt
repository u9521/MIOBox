package u9521.mioBox.hook.components.recommend

import u9521.mioBox.hook.base.AppHook
import u9521.mioBox.hook.kernel.FeaturePlugin

/** Hooks for `com.zte.recommend` (freeform floating-icon limit). */
object RecommendHook : AppHook {
    override val packages: List<String> = listOf("com.zte.recommend")

    override val plugins: List<FeaturePlugin<*>> = listOf(
        RemoveWindowReplyIconLimit,
    )
}
