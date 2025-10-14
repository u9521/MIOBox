package u9521.mioBox.hook.components.filebrowser

import android.os.storage.StorageVolume
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** cn.nubia.filebrowser: hides emulated MTP category browsing folders. */
object HideMtpCategoryBrowse : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "HideMtpCategoryBrowse"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Other.hideMtpCategoryBrowse)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Other.hideMtpCategoryBrowse]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val addEmulated = HookHelpers.method(
            ctx.classLoader,
            "cn.nubia.filebrowser.mtpserver.mtp.MtpDatabase",
            "addEmulatedStorage",
            StorageVolume::class.java,
        )
        if (addEmulated != null) {
            ctx.hook(addEmulated).intercept { chain ->
                if (!config.value[Keys.Other.hideMtpCategoryBrowse]) return@intercept chain.proceed()
                HookLog.d(id, "hide_category_browse")
                null
            }
        }
    }
}
