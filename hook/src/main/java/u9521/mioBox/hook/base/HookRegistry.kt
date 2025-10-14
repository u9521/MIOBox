package u9521.mioBox.hook.base

import u9521.mioBox.hook.components.android.AndroidHook
import u9521.mioBox.hook.components.doubleapp.DoubleAppHook
import u9521.mioBox.hook.components.filebrowser.MtpHook
import u9521.mioBox.hook.components.installer.PackageInstallerHook
import u9521.mioBox.hook.components.launcher.LauncherHook
import u9521.mioBox.hook.components.nfc.NfcHook
import u9521.mioBox.hook.components.permissioncontroller.PermissionControllerHook
import u9521.mioBox.hook.components.recommend.RecommendHook
import u9521.mioBox.hook.components.settings.SettingsHook
import u9521.mioBox.hook.components.systemui.SystemUIHook
import u9521.mioBox.hook.components.systemupdate.SystemUpdaterHook

/** Central registry of target-process hooks. */
object HookRegistry {
    val hooks: List<AppHook> = listOf(
        AndroidHook,
        NfcHook,
        DoubleAppHook,
        MtpHook,
        PackageInstallerHook,
        SettingsHook,
        SystemUIHook,
        SystemUpdaterHook,
        PermissionControllerHook,
        LauncherHook,
        RecommendHook,
    )

    fun forPackage(
        pkg: String,
        processName: String = "",
        isFirstPackage: Boolean = true,
    ): List<AppHook> = hooks.filter { hook ->
        pkg in hook.packages &&
            if (hook.processes.isNotEmpty()) processName in hook.processes else isFirstPackage
    }
}
