package u9521.mioBox.hook.components.filebrowser

import u9521.mioBox.hook.base.AppHook
import u9521.mioBox.hook.kernel.FeaturePlugin

/** cn.nubia.filebrowser: hide MTP category browse, rename root storage name. */
object MtpHook : AppHook {
    override val packages: List<String> = listOf("cn.nubia.filebrowser")
    override val processes: List<String> = listOf("android.process.media")

    override val plugins: List<FeaturePlugin<*>> = listOf(HideMtpCategoryBrowse, RenameMtpStorageRootName)
}
