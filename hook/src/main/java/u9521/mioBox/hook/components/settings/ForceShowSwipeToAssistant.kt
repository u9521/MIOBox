package u9521.mioBox.hook.components.settings

import android.content.ContentResolver
import android.provider.Settings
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

/**
 * com.android.settings: re-shows the OEM-hidden "swipe to invoke assistant" switch.
 *
 * On this ROM ro.vendor.feature.zte_feature_aiassistant_replace_halo=true makes
 * NewNavigationGestureSettings#updatePreferenceState hide the gesture_trigger_voice_assistant switch
 * (title "滑动即可调用助理") and show the long-press-home row instead. That switch writes
 * Settings.Secure.assist_touch_gesture_enabled, which Launcher's RecentsAnimationDeviceState reads to
 * gate AssistantInputConsumer (bottom-corner swipe -> startAssistant). We re-show it after the OEM
 * visibility pass so the gesture can be configured again.
 */
object ForceShowSwipeToAssistant : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "ForceShowSwipeToAssistant"
    override val configSpec: ConfigSpec<ConfigSnapshot> =
        KeyedConfigSpec(Keys.Settings.forceShowSwipeToAssistantSwitch)

    private const val CLS_NEW = "com.zte.settings.utility.navigation.NewNavigationGestureSettings"
    private const val CLS_OLD = "com.zte.settings.utility.navigation.ZteGestureNavigationSettings"
    private const val METHOD_STATE = "updatePreferenceState"
    private const val FIELD_SWITCH = "mGestureVoiceAssistantSwitch"
    private const val SETTING_TRIGGER = "gesture_trigger_voice_assistant"

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Settings.forceShowSwipeToAssistantSwitch]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.Settings.forceShowSwipeToAssistantSwitch]) return
        val cl = ctx.classLoader
        var hooked = false
        for (clsName in listOf(CLS_NEW, CLS_OLD)) {
            val methods = HookHelpers.methodsNamed(cl, clsName, METHOD_STATE)
            if (methods.isEmpty()) continue
            hooked = true
            methods.forEach { m ->
                ctx.hook(m).intercept { chain ->
                    val result = chain.proceed()
                    revealSwipeSwitch(chain.thisObject)
                    result
                }
            }
        }
        if (!hooked) HookLog.w(id, "target_class_miss target=$CLS_NEW")
    }

    private fun revealSwipeSwitch(fragment: Any?) {
        if (fragment == null) return
        runCatching {
            val switch = HookHelpers.getField(fragment, FIELD_SWITCH) ?: return
            switch.javaClass.getMethod("setVisible", java.lang.Boolean.TYPE).invoke(switch, true)
            val resolver = HookHelpers.getField(fragment, "mContentResolver") as? ContentResolver
            if (resolver != null) {
                val open = Settings.System.getInt(resolver, SETTING_TRIGGER, 0) == 0
                runCatching {
                    switch.javaClass.getMethod("setChecked", java.lang.Boolean.TYPE).invoke(switch, open)
                }
            }
        }.onFailure { HookLog.w(id, "reveal_swipe_switch_failed", it) }
    }
}
