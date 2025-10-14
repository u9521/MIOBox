package u9521.mioBox.hook.components.android

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal
import java.util.concurrent.atomic.AtomicReference

/** Mutes notification sounds while the screen is on and unlocked. */
object BlockNotificationSoundScreenOn : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "BlockNotificationSoundScreenOn"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Android.blockNotifySoundScreenOn)

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Android.blockNotifySoundScreenOn]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val cl = ctx.classLoader
        val nms = HookHelpers.clazz(cl, "com.android.server.notification.NotificationManagerService") ?: return
        val nr = HookHelpers.clazz(cl, "com.android.server.notification.NotificationRecord") ?: return
        val shouldMute = HookHelpers.method(cl, nms.name, "shouldMuteNotificationLocked", nr) ?: return
        val mPowerManager =
            runCatching { nms.getDeclaredField("mPowerManager").apply { isAccessible = true } }.getOrNull()
        val mScreenOn = runCatching { nms.getDeclaredField("mScreenOn").apply { isAccessible = true } }.getOrNull()
        if (mPowerManager == null && mScreenOn == null) return
        val getContext =
            runCatching { nms.superclass?.getDeclaredMethod("getContext")?.apply { isAccessible = true } }.getOrNull()
                ?: return
        val cachedKm = AtomicReference<KeyguardManager?>(null)
        ctx.hook(shouldMute).intercept { chain ->
            if (!config.value[Keys.Android.blockNotifySoundScreenOn]) return@intercept chain.proceed()
            val t = chain.thisObject ?: return@intercept chain.proceed()
            val interactive =
                (mPowerManager?.get(t) as? PowerManager)?.isInteractive ?: (mScreenOn?.getBoolean(t) == true)
            if (!interactive) return@intercept chain.proceed()
            val km = cachedKm.get()
                ?: ((getContext.invoke(t) as? Context)?.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)
                    ?.also { cachedKm.compareAndSet(null, it) }
            if (km != null && !km.isKeyguardLocked) true else chain.proceed()
        }
        Deopt.method(ctx.module, cl, nms.name, "buzzBeepBlinkLocked")
    }
}
