package u9521.mioBox.hook.components.launcher

import u9521.mioBox.hook.base.AppHook
import u9521.mioBox.hook.components.launcher.drawerscrim.DrawerScrimDexQueries
import u9521.mioBox.hook.dex.DexQuery
import u9521.mioBox.hook.dex.ScopeDexQuerySet
import u9521.mioBox.hook.kernel.FeaturePlugin

private const val PKG_LAUNCHER = "com.zte.mifavor.launcher"

/** Hooks for `com.zte.mifavor.launcher` (includes DexKit-backed plugins). */
object LauncherHook : AppHook {
    override val packages: List<String> = listOf(PKG_LAUNCHER)

    override val plugins: List<FeaturePlugin<*>> = listOf(
        UnhideBlacklistApps,
        AllowRemoveMinorsIcon,
        ForceSupportResizeActivity,
        RestoreAssistantGesture,
        FixPredictiveBackHomeScale,
        AddDrawerScrim,
        FixThirdPartyRecentsWallpaper,
        HideDefaultHomeInRecents,
    )
}

/** Deobfuscation contract for `com.zte.mifavor.launcher`. */
object LauncherDexQueries : ScopeDexQuerySet(
    packageName = PKG_LAUNCHER,
    schemaVersion = 6,
) {
    override val queries: List<DexQuery<*>> = listOf(
        LauncherCoreDexQueries.unhideBlacklist,
        LauncherCoreDexQueries.allowRemoveMinors,
        LauncherCoreDexQueries.assistGate,
        DrawerScrimDexQueries.allAppsState,
        DrawerScrimDexQueries.stateManagerGetState,
        DrawerScrimDexQueries.stateManagerGetTargetState,
        DrawerScrimDexQueries.stateManagerGetStableState,
        DrawerScrimDexQueries.allAppsUpdateColors,
        DrawerScrimDexQueries.allAppsAdapterStyle,
        DrawerScrimDexQueries.allAppsAdapterBind,
        DrawerScrimDexQueries.mfvUtilsSysuiFlags,
        DrawerScrimDexQueries.textShadowHelper,
        DrawerScrimDexQueries.bubbleTextColorField,
        DrawerScrimDexQueries.bubbleTextColorListField,
        DrawerScrimDexQueries.bubbleTextAlphaField,
    )
}
