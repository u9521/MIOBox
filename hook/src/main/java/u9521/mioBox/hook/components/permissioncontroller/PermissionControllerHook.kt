package u9521.mioBox.hook.components.permissioncontroller

import u9521.mioBox.hook.base.AppHook
import u9521.mioBox.hook.dex.DexQuery
import u9521.mioBox.hook.dex.ScopeDexQuerySet
import u9521.mioBox.hook.kernel.FeaturePlugin

private const val PKG_PERMISSION_CONTROLLER = "com.android.permissioncontroller"

/** com.android.permissioncontroller: allow third-party launcher (DexKit-table driven). */
object PermissionControllerHook : AppHook {
    override val packages: List<String> = listOf(PKG_PERMISSION_CONTROLLER)

    override val plugins: List<FeaturePlugin<*>> = listOf(AllowThirdPartyLauncher)
}

/** Deobfuscation contract for `com.android.permissioncontroller`. */
object PermissionControllerDexQueries : ScopeDexQuerySet(
    packageName = PKG_PERMISSION_CONTROLLER,
    schemaVersion = 3,
) {
    override val queries: List<DexQuery<*>> = listOf(ThirdPartyLauncherDexQueries.thirdPartyLauncher)
}
