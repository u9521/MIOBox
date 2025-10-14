package u9521.mioBox.hook.components.filebrowser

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

/** cn.nubia.filebrowser: renames the root MTP storage volume description. */
object RenameMtpStorageRootName : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "RenameMtpStorageRootName"
    override val configSpec: ConfigSpec<ConfigSnapshot> =
        KeyedConfigSpec(Keys.Other.renameMtpStorageRootNameSw, Keys.Other.mtpStorageRootName)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Other.renameMtpStorageRootNameSw]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val cl = ctx.classLoader
        val storageCls = HookHelpers.clazz(cl, "cn.nubia.filebrowser.mtpserver.mtp.MtpStorage") ?: return
        val addStorage = HookHelpers.method(
            cl, "cn.nubia.filebrowser.mtpserver.mtp.MtpServer", "addStorage", storageCls,
        )
        if (addStorage != null) {
            val mDesc =
                runCatching { storageCls.getDeclaredField("mDescription").apply { isAccessible = true } }.getOrNull()
            val mId =
                runCatching { storageCls.getDeclaredField("mStorageId").apply { isAccessible = true } }.getOrNull()
            if (mDesc != null && mId != null) {
                ctx.hook(addStorage).intercept { chain ->
                    if (config.value[Keys.Other.renameMtpStorageRootNameSw]) {
                        val vol = chain.getArg(0)
                        runCatching {
                            if (mId.getInt(vol) <= 65537) {
                                val desc = config.value[Keys.Other.mtpStorageRootName]
                                mDesc.set(vol, desc)
                            }
                        }.onFailure { t -> HookLog.w(id, "rename_storage_failed", t) }
                    }
                    chain.proceed()
                }
            }
        }
    }
}
