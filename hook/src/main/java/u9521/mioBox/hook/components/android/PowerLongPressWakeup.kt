package u9521.mioBox.hook.components.android

import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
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
import java.lang.reflect.Field

/** Maps long-press power behavior to the configured assistant when available. */
object PowerLongPressWakeup : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "PowerLongPressWakeup"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Android.longPowerKeyWakeupAssist)

    private const val PWM_CLASS = "com.android.server.policy.PhoneWindowManager"
    private const val POWER_KEY_RULE_CLASS = "com.android.server.policy.PhoneWindowManager\$PowerKeyRule"
    private const val SINGLE_KEY_GESTURE_DETECTOR_CLASS = "com.android.server.policy.SingleKeyGestureDetector"
    private const val SETTINGS_SECURE_CLASS = "android.provider.Settings\$Secure"
    private const val SETTING_ASSISTANT = "assistant"

    private const val LONG_PRESS_POWER_GLOBAL_ACTIONS = 1
    private const val LONG_PRESS_POWER_GO_TO_VOICE_ASSIST = 4
    private const val LONG_PRESS_POWER_ASSISTANT = 5

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Android.longPowerKeyWakeupAssist]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val cl = ctx.classLoader
        val pwmClass = HookHelpers.clazz(cl, PWM_CLASS) ?: return
        val getBehaviorMethod = HookHelpers.method(cl, PWM_CLASS, "getResolvedLongPressOnPowerBehavior") ?: return
        val mContextField = findField(pwmClass, "mContext") ?: return
        val mCurrentUserIdField = findField(pwmClass, "mCurrentUserId")
        val getStringForUserMethod = HookHelpers.method(
            cl,
            SETTINGS_SECURE_CLASS,
            "getStringForUser",
            ContentResolver::class.java,
            String::class.java,
            Integer.TYPE,
        ) ?: return

        ctx.hook(getBehaviorMethod).intercept { chain ->
            val raw = chain.proceed()
            val behavior = raw as? Int ?: return@intercept raw
            if (!config.value[Keys.Android.longPowerKeyWakeupAssist] || behavior != LONG_PRESS_POWER_GO_TO_VOICE_ASSIST) {
                return@intercept behavior
            }
            val target = chain.thisObject ?: return@intercept behavior
            runCatching {
                val context = mContextField.get(target) as? Context ?: return@runCatching behavior
                val userId = runCatching { mCurrentUserIdField?.getInt(target) }.getOrNull() ?: 0
                val assistant = getStringForUserMethod.invoke(
                    null,
                    context.contentResolver,
                    SETTING_ASSISTANT,
                    userId,
                ) as? String
                val hasAssistant = !assistant.isNullOrEmpty() && ComponentName.unflattenFromString(assistant) != null
                if (hasAssistant) LONG_PRESS_POWER_ASSISTANT else LONG_PRESS_POWER_GLOBAL_ACTIONS
            }.getOrElse { t ->
                HookLog.w(id, "resolve_power_behavior_failed", t)
                behavior
            }
        }

        Deopt.methods(
            ctx.module,
            cl,
            PWM_CLASS,
            "powerLongPress",
            "hasLongPressOnPowerBehavior",
            "-\$\$Nest\$mgetResolvedLongPressOnPowerBehavior",
            "-\$\$Nest\$mhasLongPressOnPowerBehavior",
            "interceptPowerKeyDown",
        )
        Deopt.methods(
            ctx.module,
            cl,
            POWER_KEY_RULE_CLASS,
            "supportLongPress",
            "getLongPressTimeoutMs",
        )
        Deopt.methods(
            ctx.module,
            cl,
            SINGLE_KEY_GESTURE_DETECTOR_CLASS,
            "interceptKeyDown",
        )
    }

    private fun findField(clazz: Class<*>, name: String): Field? {
        var current: Class<*>? = clazz
        while (current != null) {
            val field = runCatching { current.getDeclaredField(name).apply { isAccessible = true } }.getOrNull()
            if (field != null) return field
            current = current.superclass
        }
        HookLog.d("reflect", "field_miss cls=${clazz.name} field=$name")
        return null
    }
}
