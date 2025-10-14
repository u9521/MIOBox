package u9521.mioBox.hook.components.permissioncontroller

import u9521.mioBox.hook.base.AppHook
import u9521.mioBox.hook.kernel.FeaturePlugin

/** com.android.permissioncontroller: allow third-party launcher (DexKit-table driven). */
object PermissionControllerHook : AppHook {
    override val packages: List<String> = listOf("com.android.permissioncontroller")

    override val plugins: List<FeaturePlugin<*>> = listOf(AllowThirdPartyLauncher)
}
