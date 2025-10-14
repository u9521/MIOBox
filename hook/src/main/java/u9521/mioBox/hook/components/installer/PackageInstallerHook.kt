package u9521.mioBox.hook.components.installer

import u9521.mioBox.hook.base.AppHook
import u9521.mioBox.hook.kernel.FeaturePlugin

/** com.android.packageinstaller hooks. */
object PackageInstallerHook : AppHook {
    override val packages: List<String> = listOf("com.android.packageinstaller")

    override val plugins: List<FeaturePlugin<*>> = listOf(
        SkipApkScan,
        HidePurifySwitch,
        HideStoreHint,
        UseCtsActivity,
    )
}
