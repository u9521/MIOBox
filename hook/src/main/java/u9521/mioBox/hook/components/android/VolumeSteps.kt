package u9521.mioBox.hook.components.android

import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.ext.hookMethod
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal
import u9521.mioBox.hook.kernel.ReloadPolicy

/** Overrides audio stream volume step counts via SystemProperties.getInt. */
object VolumeSteps : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "VolumeSteps"
    override val reloadPolicy: ReloadPolicy = ReloadPolicy.RESTART_HOST
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(
        Keys.Android.alarmVolumeStepsSwitch,
        Keys.Android.alarmVolumeSteps,
        Keys.Android.mediaVolumeStepsSwitch,
        Keys.Android.mediaVolumeSteps,
        Keys.Android.notifyVolumeStepsSwitch,
        Keys.Android.notifyVolumeSteps,
        Keys.Android.ringVolumeStepsSwitch,
        Keys.Android.ringVolumeSteps,
        Keys.Android.vcCallVolumeStepsSwitch,
        Keys.Android.vcCallVolumeSteps,
    )

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.Android.alarmVolumeStepsSwitch] ||
            config[Keys.Android.mediaVolumeStepsSwitch] ||
            config[Keys.Android.notifyVolumeStepsSwitch] ||
            config[Keys.Android.ringVolumeStepsSwitch] ||
            config[Keys.Android.vcCallVolumeStepsSwitch]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val cl = ctx.classLoader
        val audioCls = HookHelpers.clazz(cl, "com.android.server.audio.AudioService") ?: return
        val ctor = audioCls.constructors.firstOrNull { it.parameterCount == 11 } ?: return
        val propGetInt =
            HookHelpers.method(cl, "android.os.SystemProperties", "getInt", String::class.java, Integer.TYPE) ?: return
        val cfg = config.value
        val alarmSw = cfg[Keys.Android.alarmVolumeStepsSwitch]
        val alarm = cfg[Keys.Android.alarmVolumeSteps]
        val mediaSw = cfg[Keys.Android.mediaVolumeStepsSwitch]
        val media = cfg[Keys.Android.mediaVolumeSteps]
        val notifySw = cfg[Keys.Android.notifyVolumeStepsSwitch]
        val notify = cfg[Keys.Android.notifyVolumeSteps]
        val ringSw = cfg[Keys.Android.ringVolumeStepsSwitch]
        val ring = cfg[Keys.Android.ringVolumeSteps]
        val vcSw = cfg[Keys.Android.vcCallVolumeStepsSwitch]
        val vc = cfg[Keys.Android.vcCallVolumeSteps]
        ctx.hook(ctor).intercept { chain ->
            val temp = ctx.hookMethod(propGetInt) { c2 ->
                when (c2.getArg(0) as? String) {
                    "ro.config.alarm_vol_steps" -> if (alarmSw) alarm else c2.proceed()
                    "ro.config.media_vol_steps" -> if (mediaSw) media * 10 else c2.proceed()
                    "ro.config.notify_vol_steps" -> if (notifySw) notify else c2.proceed()
                    "ro.config.ring_vol_steps" -> if (ringSw) ring else c2.proceed()
                    "ro.config.vc_call_vol_steps" -> if (vcSw) vc else c2.proceed()
                    else -> c2.proceed()
                }
            }
            try {
                chain.proceed()
            } finally {
                temp.dispose()
            }
        }
    }
}
