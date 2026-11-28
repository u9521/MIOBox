package u9521.mioBox.hook.components.permissioncontroller

import u9521.mioBox.config.deobfuscation.DexQueries
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.ext.resolveMethod
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal

/** com.android.permissioncontroller: allows selecting third-party default launchers. */
object AllowThirdPartyLauncher : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "AllowThirdPartyLauncher"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Other.allowThirdpartyLauncher)
    override val dexQueries: Set<String> = setOf(DexQueries.PERMCTRL_THIRDPARTY_LAUNCHER)

    private const val ROLE_HOME = "android.app.role.HOME"
    private const val DEFAULT_APP_CHILD_FRAGMENT =
        "com.android.permissioncontroller.role.ui.DefaultAppChildFragment"
    private const val REQUEST_ROLE_ACTIVITY =
        "com.android.permissioncontroller.role.ui.RequestRoleActivity"

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Other.allowThirdpartyLauncher]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Other.allowThirdpartyLauncher]) return
        val m = ctx.resolveMethod(DexQueries.PERMCTRL_THIRDPARTY_LAUNCHER) ?: return

        val inHomeList = ThreadLocal<Boolean>()
        val cl = ctx.classLoader
        val fragCls = HookHelpers.clazz(cl, DEFAULT_APP_CHILD_FRAGMENT)
        val mOnAppListChanged = HookHelpers.method(cl, DEFAULT_APP_CHILD_FRAGMENT, "onApplicationListChanged")
        val fRoleName = fragCls?.let {
            runCatching { it.getDeclaredField("mRoleName").apply { isAccessible = true } }
                .onFailure { t -> HookLog.w(id, "field_miss cls=$DEFAULT_APP_CHILD_FRAGMENT field=mRoleName", t) }
                .getOrNull()
        }
        if (mOnAppListChanged == null || fRoleName == null) {
            HookLog.w(id, "target_miss cls=$DEFAULT_APP_CHILD_FRAGMENT method=onApplicationListChanged")
        } else {
            ctx.hook(mOnAppListChanged).intercept { chain ->
                val isHome = runCatching { fRoleName.get(chain.thisObject) == ROLE_HOME }.getOrDefault(false)
                if (!isHome) return@intercept chain.proceed()
                val prev = inHomeList.get()
                inHomeList.set(true)
                try {
                    chain.proceed()
                } finally {
                    if (prev == true) inHomeList.set(true) else inHomeList.remove()
                }
            }
        }

        ctx.hook(m).intercept { chain ->
            if (inHomeList.get() == true) {
                true
            } else {
                val fromRequestRole = Throwable().stackTrace.any { frame ->
                    frame.className == REQUEST_ROLE_ACTIVITY && frame.methodName == "onCreate"
                }
                if (fromRequestRole) true else chain.proceed()
            }
        }
    }
}
