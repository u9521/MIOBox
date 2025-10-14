package u9521.mioBox.hook.components.systemui

import android.widget.TextView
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

/** Restores font styling in the status bar. */
object StatusBarFontRestore : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "StatusBarFontRestore"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.SystemUI.statusbarFontRestore)

    private const val PHONE_STATUS_BAR_VIEW = "com.android.systemui.statusbar.phone.PhoneStatusBarView"
    private const val NET_SPEED_VIEW = "com.zte.feature.speed.StatusBarNetSpeedMFV"
    private const val BATTERY_VIEW = "com.zte.mifavor.views.MFVBatteryViewLayout"

    private val CLOCK_SPEC = FontOverrideSpec(bold = true, clearFontFeature = true, wrapContentWidth = true)
    private val BOLD_SPEC = FontOverrideSpec(bold = true)

    private val tracker = FontRestoreTracker(id)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.SystemUI.statusbarFontRestore]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.SystemUI.statusbarFontRestore]) return

        val activeGen = tracker.nextGeneration()
        ctx.onDispose { tracker.dispose() }

        val cl = ctx.classLoader
        listOf(
            PHONE_STATUS_BAR_VIEW to "onFinishInflate",
            NET_SPEED_VIEW to "init",
            BATTERY_VIEW to "onFinishInflate",
        ).forEach { (className, methodName) ->
            HookHelpers.method(cl, className, methodName)?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val r = chain.proceed()
                    tracker.runOnMain {
                        if (!tracker.isActive(activeGen)) return@runOnMain
                        runCatching { applyToInstance(className, chain.thisObject) }
                            .onFailure { HookLog.w(id, "apply_hook_failed target=$className#$methodName", it) }
                    }
                    r
                }
            }
        }

        tracker.runOnMain {
            if (!tracker.isActive(activeGen)) return@runOnMain
            tracker.scanWindowRoots(cl, setOf(PHONE_STATUS_BAR_VIEW, NET_SPEED_VIEW, BATTERY_VIEW)) { className, view ->
                runCatching { applyToInstance(className, view) }
                    .onFailure { HookLog.w(id, "apply_scan_failed target=$className", it) }
            }
        }
    }

    private fun applyToInstance(className: String, instance: Any?) {
        if (instance == null) return
        when (className) {
            PHONE_STATUS_BAR_VIEW -> {
                (HookHelpers.getField(instance, "mClock") as? TextView)?.let { tracker.applyTo(it, CLOCK_SPEC) }
            }

            NET_SPEED_VIEW -> {
                (HookHelpers.getField(instance, "mSpeedText") as? TextView)?.let { tracker.applyTo(it, BOLD_SPEC) }
                (HookHelpers.getField(instance, "mSpeedUnit") as? TextView)?.let { tracker.applyTo(it, BOLD_SPEC) }
            }

            BATTERY_VIEW -> {
                (HookHelpers.getField(instance, "mBatteryLevelInsideView") as? TextView)?.let {
                    tracker.applyTo(
                        it,
                        BOLD_SPEC,
                    )
                }
                (HookHelpers.getField(instance, "mBatteryLevelOutsideView") as? TextView)?.let {
                    tracker.applyTo(
                        it,
                        BOLD_SPEC,
                    )
                }
            }
        }
    }
}
