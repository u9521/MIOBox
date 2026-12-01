package u9521.mioBox.hook.components.launcher

import u9521.mioBox.hook.base.AppHook
import u9521.mioBox.hook.kernel.FeaturePlugin

/** Hooks for `com.zte.mifavor.launcher` (includes DexKit-backed plugins). */
object LauncherHook : AppHook {
    override val packages: List<String> = listOf("com.zte.mifavor.launcher")

    override val plugins: List<FeaturePlugin<*>> = listOf(
        UnhideBlacklistApps,
        AllowRemoveMinorsIcon,
        ForceSupportResizeActivity,
        RestoreAssistantGesture,
        FixPredictiveBackHomeScale,
        AddDrawerScrim,
    )
}
