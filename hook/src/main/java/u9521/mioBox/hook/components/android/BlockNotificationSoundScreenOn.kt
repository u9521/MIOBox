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

/** Mutes notification sounds and vibration while the screen is on and unlocked. */
object BlockNotificationSoundScreenOn : FeaturePlugin<ConfigSnapshot> {
    private const val HELPER_CLASS = "com.android.server.notification.NotificationAttentionHelper"

    /** Bitmask returned by NotificationAttentionHelper#shouldMuteNotificationLocked for disabled effects. */
    private const val MUTE_REASON_DISABLE_EFFECTS = 256

    override val id: String = "BlockNotificationSoundScreenOn"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Android.blockNotifySoundScreenOn)

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Android.blockNotifySoundScreenOn]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val cl = ctx.classLoader
        val helperCls = HookHelpers.clazz(cl, HELPER_CLASS) ?: return
        val recordCls = HookHelpers.clazz(cl, "com.android.server.notification.NotificationRecord") ?: return
        val signalsCls = HookHelpers.clazz(cl, $$"$$HELPER_CLASS$Signals") ?: return
        val shouldMute = HookHelpers.method(
            cl,
            helperCls.name,
            "shouldMuteNotificationLocked",
            recordCls,
            signalsCls,
            java.lang.Boolean.TYPE,
        ) ?: return

        val mContext = runCatching { helperCls.getDeclaredField("mContext").apply { isAccessible = true } }.getOrNull()
        val mKeyguardManager =
            runCatching { helperCls.getDeclaredField("mKeyguardManager").apply { isAccessible = true } }.getOrNull()
        val mScreenOn =
            runCatching { helperCls.getDeclaredField("mScreenOn").apply { isAccessible = true } }.getOrNull()
        if (mScreenOn == null && mContext == null) return

        val cachedKm = AtomicReference<KeyguardManager?>(null)
        ctx.hook(shouldMute).intercept { chain ->
            if (!config.value[Keys.Android.blockNotifySoundScreenOn]) return@intercept chain.proceed()
            val helper = chain.thisObject ?: return@intercept chain.proceed()
            val context = mContext?.get(helper) as? Context
            val screenOn = mScreenOn?.let { runCatching { it.getBoolean(helper) }.getOrNull() }
                ?: context?.getSystemService(PowerManager::class.java)?.isInteractive
                ?: false
            if (!screenOn) return@intercept chain.proceed()

            val km = (mKeyguardManager?.get(helper) as? KeyguardManager)
                ?: cachedKm.get()
                ?: (context?.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)
                    ?.also { cachedKm.compareAndSet(null, it) }
            if (km != null && !km.isKeyguardLocked) MUTE_REASON_DISABLE_EFFECTS else chain.proceed()
        }
        Deopt.method(ctx.module, cl, helperCls.name, "buzzBeepBlinkLocked")
    }
}
