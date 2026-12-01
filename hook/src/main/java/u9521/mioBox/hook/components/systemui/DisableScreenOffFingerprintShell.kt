package u9521.mioBox.hook.components.systemui

import android.content.Context
import android.os.PowerManager
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal
import u9521.mioBox.hook.kernel.ReloadPolicy
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicReference

/**
 * Disables screen-off fingerprint. While `!isDeviceInteractive() || isDreaming()` it stops KUM's
 * fingerprint listening (KUM#shouldListenForFingerprint -> false cancels the authentication client)
 * and gates BiometricUnlockControllerAdapt's screen-off bouncer/wake exits; updateDozing(8, 0) also
 * removes the sensor float window as a supplement. Lit-screen behavior is untouched.
 */
object DisableScreenOffFingerprintShell : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "DisableScreenOffFingerprintShell"
    override val reloadPolicy: ReloadPolicy = ReloadPolicy.HOT
    override val configSpec: ConfigSpec<ConfigSnapshot> =
        KeyedConfigSpec(Keys.SystemUI.disableScreenOffFingerprint)

    private const val CLAZZ = "com.zte.feature.fingerprintlcd.FingerprintUnderLcdFeature"
    private const val KUM = "com.android.keyguard.KeyguardUpdateMonitor"
    private const val UDFPS = "com.android.systemui.biometrics.UdfpsController"
    private const val KIC_ADAPT = "com.zte.adapt.mifavor.keyguard.KeyguardIndicationControllerAdapt"
    private const val BIO_ADAPT = "com.zte.adapt.mifavor.keyguard.BiometricUnlockControllerAdapt"
    private const val BIO_ADAPT_OBSERVER = "com.zte.adapt.mifavor.keyguard.BiometricUnlockControllerAdapt$1"
    private const val DEPENDENCY = "com.android.systemui.Dependency"
    private const val SYSTEMUI_APP = "com.android.systemui.SystemUIApplication"
    // A16 dex name of FingerprintUnderLcdFeature#handleTap (invoked by mHandleTapRunnable).
    private val HANDLE_TAP: String = "lambda" + '$' + "new" + '$' + "2"
    // Synthetic method backing FingerprintUnderLcdFeature#mHandleBouncerRunnable.
    private val HANDLE_SHOW_BOUNCER_IN_UI: String = "lambda" + '$' + "new" + '$' + "1"
    private const val MSG_HIDE_FINGERPRINT = 8

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.SystemUI.disableScreenOffFingerprint]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val cl = ctx.classLoader
        deopt(ctx, cl)

        fun enabledNow(): Boolean = config.value[Keys.SystemUI.disableScreenOffFingerprint]

        val kumClass = HookHelpers.clazz(cl, KUM)
        val isInteractiveMethod = HookHelpers.method(cl, KUM, "isDeviceInteractive")
        val isDreamingMethod = HookHelpers.method(cl, KUM, "isDreaming")
        val interactiveField: Field? = kumClass?.let {
            runCatching { it.getDeclaredField("mDeviceInteractive").apply { isAccessible = true } }.getOrNull()
        }
        val dreamingField: Field? = kumClass?.let {
            runCatching { it.getDeclaredField("mIsDreaming").apply { isAccessible = true } }.getOrNull()
        }
        val dependencyGet: Method? = HookHelpers.clazz(cl, DEPENDENCY)?.let {
            runCatching { it.getMethod("get", Class::class.java) }.getOrNull()
        }
        val systemUiContext: Method? = HookHelpers.clazz(cl, SYSTEMUI_APP)?.let {
            runCatching { it.getMethod("getContext") }.getOrNull()
        }
        val kumCache = AtomicReference<Any?>(null)

        fun readBool(method: Method?, field: Field?, target: Any): Boolean? {
            if (method != null) {
                val v = runCatching { method.invoke(target) as? Boolean }.getOrNull()
                if (v != null) return v
            }
            if (field != null) {
                return runCatching { field.getBoolean(target) }.getOrNull()
            }
            return null
        }

        fun kumInstance(): Any? {
            kumCache.get()?.let { return it }
            val depGet = dependencyGet ?: return null
            val kcls = kumClass ?: return null
            val inst = runCatching { depGet.invoke(null, kcls) }.getOrNull() ?: return null
            kumCache.set(inst)
            return inst
        }

        // !isDeviceInteractive() || isDreaming(), with PowerManager.isInteractive as fallback.
        fun isSleeping(): Boolean {
            val kum = kumInstance()
            if (kum != null) {
                val interactive = readBool(isInteractiveMethod, interactiveField, kum)
                val dreaming = readBool(isDreamingMethod, dreamingField, kum)
                if (interactive != null) return !interactive || (dreaming == true)
            }
            val context = runCatching {
                systemUiContext?.invoke(null) as? Context
            }.getOrNull()
            val pm = context?.getSystemService(PowerManager::class.java)
            return pm != null && !pm.isInteractive
        }

        val shouldListen = HookHelpers.method(cl, KUM, "shouldListenForFingerprint", java.lang.Boolean.TYPE)
        if (shouldListen != null && kumClass != null) {
            ctx.hook(shouldListen).intercept { chain ->
                if (!enabledNow()) return@intercept chain.proceed()
                val orig = chain.proceed() as? Boolean ?: false
                if (!orig) return@intercept false
                val kum = chain.thisObject ?: return@intercept true
                val interactive = readBool(isInteractiveMethod, interactiveField, kum) ?: return@intercept true
                val dreaming = readBool(isDreamingMethod, dreamingField, kum) ?: false
                if (!interactive || dreaming) {
                    HookLog.d(id, "shouldListenForFingerprint blocked interactive=$interactive dreaming=$dreaming")
                    return@intercept false
                }
                true
            }
        } else {
            HookLog.w(id, "target_method_miss target=$KUM#shouldListenForFingerprint")
        }

        // i==0 (BIOMETRIC_ACTION_STOP) ignores stop; force a real stop while sleeping.
        HookHelpers.method(cl, KUM, "updateFingerprintListeningState", Integer.TYPE)?.let { m ->
            ctx.hook(m).intercept { chain ->
                if (enabledNow() && isSleeping() && (chain.getArg(0) as? Int) == 0) {
                    val args = chain.args.toMutableList()
                    if (args.isNotEmpty()) args[0] = 2
                    chain.proceed(args.toTypedArray())
                } else {
                    chain.proceed()
                }
            }
        } ?: HookLog.w(id, "target_method_miss target=$KUM#updateFingerprintListeningState")

        // Gate sleeping bouncer/wake exits; the lit-screen path must keep working.
        val bioClass = HookHelpers.clazz(cl, BIO_ADAPT)
        if (bioClass != null) {
            HookHelpers.method(cl, BIO_ADAPT, "wakeUpAndShowBouncer")?.let { m ->
                ctx.hook(m).intercept { chain ->
                    if (enabledNow() && isSleeping()) {
                        HookLog.d(id, "wakeUpAndShowBouncer blocked (screen off)")
                        null
                    } else {
                        chain.proceed()
                    }
                }
            } ?: HookLog.w(id, "target_method_miss target=$BIO_ADAPT#wakeUpAndShowBouncer")

            HookHelpers.method(cl, BIO_ADAPT, "onAuthFailedShowBounce", java.lang.Boolean.TYPE)?.let { m ->
                ctx.hook(m).intercept { chain ->
                    if (enabledNow() && isSleeping()) {
                        HookLog.d(id, "onAuthFailedShowBounce blocked (screen off)")
                        null
                    } else {
                        chain.proceed()
                    }
                }
            } ?: HookLog.w(id, "target_method_miss target=$BIO_ADAPT#onAuthFailedShowBounce")

            if (kumClass != null) {
                HookHelpers.method(
                    cl, BIO_ADAPT, "handleFingerprintNormalWhenScreenOff",
                    java.lang.Boolean.TYPE, kumClass, PowerManager::class.java,
                )?.let { m ->
                    ctx.hook(m).intercept { chain ->
                        if (enabledNow() && isSleeping()) {
                            HookLog.d(id, "handleFingerprintNormalWhenScreenOff blocked (screen off)")
                            null
                        } else {
                            chain.proceed()
                        }
                    }
                } ?: HookLog.w(id, "target_method_miss target=$BIO_ADAPT#handleFingerprintNormalWhenScreenOff")
            }
        }

        val featureClass = HookHelpers.clazz(cl, CLAZZ)
        val getMEnabled = runCatching { featureClass?.getMethod("getMEnabled") }.getOrNull()
        val callSend = HookHelpers.method(cl, CLAZZ, "callFingerprintManagerSemdMessageInfo", Integer.TYPE, Integer.TYPE)
        val statusBarField: Field? = featureClass?.let {
            runCatching { it.getDeclaredField("mStatusBar").apply { isAccessible = true } }.getOrNull()
        }

        fun featureEnabled(self: Any?): Boolean {
            val m = getMEnabled ?: return true
            if (self == null) return false
            return runCatching { m.invoke(self) as? Boolean ?: false }.getOrDefault(false)
        }

        if (featureClass != null) {
            // Do not force isFingerprintDiabled/isFingerStateModeOffDisabled: that dispatches a
            // bouncer on areameet_up. Listening cancellation + exit gates cover the screen-off case.
            HookHelpers.method(cl, CLAZZ, "updateDozing", java.lang.Boolean.TYPE)?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val self = chain.thisObject
                    val dozing = chain.getArg(0) as? Boolean ?: false
                    val statusBar = statusBarField?.let { f -> runCatching { f.get(self) }.getOrNull() }
                    if (enabledNow() && dozing && self != null && featureEnabled(self) &&
                        statusBar != null && callSend != null
                    ) {
                        // A14 remove/hide instead of A16 msg 12 invisible sensor window.
                        runCatching { callSend.invoke(self, MSG_HIDE_FINGERPRINT, 0) }
                            .onFailure { HookLog.w(id, "call_send_msg_failed", it) }
                        HookLog.d(id, "updateDozing hidden via msg 8,0")
                        null
                    } else {
                        // Lit screen: original re-shows the fingerprint icon.
                        chain.proceed()
                    }
                }
            } ?: HookLog.w(id, "target_method_miss target=$CLAZZ#updateDozing")
        }

        HookHelpers.method(cl, UDFPS, "isScreenOffUnlockEnabled")?.let { m ->
            ctx.hook(m).intercept { chain -> if (enabledNow()) false else chain.proceed() }
        } ?: HookLog.w(id, "target_method_miss target=$UDFPS#isScreenOffUnlockEnabled")

        HookLog.d(id, "shell_hooks_installed")
    }

    private fun deopt(ctx: FeatureContext, cl: ClassLoader) {
        // updateDozing, handleAodAreameetDownCmd, obfuscated handleTap, and the handleShowBouncerInUI synthetic.
        Deopt.methods(
            ctx.module, cl, CLAZZ,
            "updateDozing", "handleAodAreameetDownCmd", HANDLE_TAP, HANDLE_SHOW_BOUNCER_IN_UI,
        )
        Deopt.methods(ctx.module, cl, KIC_ADAPT, "handleOnFingerprintError")
        Deopt.methods(
            ctx.module, cl, KUM,
            "shouldListenForFingerprint",
            "updateFingerprintListeningState",
            "updateFingerprintListeningStatePublic",
            "handleStartedGoingToSleep",
            "handleFinishedGoingToSleep",
            "handleStartedWakingUp",
            "handleDreamingStateChanged",
        )
        // Bouncer/wake exits and their screen-off/screen-on callers.
        Deopt.methods(
            ctx.module, cl, BIO_ADAPT,
            "wakeUpAndShowBouncer",
            "onAuthFailedShowBounce",
            "handleFingerprintNormalWhenScreenOff",
            "handleFingerprintNormalWhenScreenOn",
        )
        Deopt.methods(ctx.module, cl, BIO_ADAPT_OBSERVER, "onFinishedWakingUp")
    }
}
