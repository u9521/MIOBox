package u9521.mioBox.hook.components.systemui

import android.annotation.SuppressLint
import android.view.View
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
    private const val PHONE_STATUS_BAR_VIEW_ADAPT = "com.zte.adapt.mifavor.statusbar.PhoneStatusBarViewAdapt"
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

        HookHelpers.method(cl, PHONE_STATUS_BAR_VIEW_ADAPT, "updateClockView")?.let { m ->
            ctx.hook(m).intercept { chain ->
                val owner = runCatching { HookHelpers.getField(chain.thisObject, "mOwner") as? View }.getOrNull()
                val views = listOfNotNull(owner?.let(::findClockView))
                tracker.wrapResourceRefresh(
                    views = views,
                    proceed = { chain.proceed() },
                    reapply = {
                        if (!tracker.isActive(activeGen)) return@wrapResourceRefresh
                        runCatching { applyToInstance(PHONE_STATUS_BAR_VIEW, owner) }
                            .onFailure {
                                HookLog.w(
                                    id,
                                    "apply_hook_failed target=$PHONE_STATUS_BAR_VIEW_ADAPT#updateClockView",
                                    it,
                                )
                            }
                    },
                )
            }
        }

        HookHelpers.method(cl, BATTERY_VIEW, "updateParamLayout")?.let { m ->
            ctx.hook(m).intercept { chain ->
                val instance = chain.thisObject
                val views = batteryLevelViews(instance)
                tracker.wrapResourceRefresh(
                    views = views,
                    proceed = { chain.proceed() },
                    reapply = {
                        if (!tracker.isActive(activeGen)) return@wrapResourceRefresh
                        runCatching { applyToInstance(BATTERY_VIEW, instance) }
                            .onFailure { HookLog.w(id, "apply_hook_failed target=$BATTERY_VIEW#updateParamLayout", it) }
                    },
                )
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
                (instance as? View)?.let(::findClockView)?.let { tracker.applyTo(it, CLOCK_SPEC) }
            }

            NET_SPEED_VIEW -> {
                (HookHelpers.getField(instance, "mSpeedText") as? TextView)?.let { tracker.applyTo(it, BOLD_SPEC) }
                (HookHelpers.getField(instance, "mSpeedUnit") as? TextView)?.let { tracker.applyTo(it, BOLD_SPEC) }
            }

            BATTERY_VIEW -> {
                batteryLevelViews(instance).forEach { tracker.applyTo(it, BOLD_SPEC) }
            }
        }
    }

    private fun batteryLevelViews(instance: Any?): List<TextView> {
        if (instance == null) return emptyList()
        return listOfNotNull(
            HookHelpers.getField(instance, "mBatteryLevelInsideView") as? TextView,
            HookHelpers.getField(instance, "mBatteryLevelOutsideView") as? TextView,
        )
    }

    @SuppressLint("DiscouragedApi")
    private fun findClockView(statusBarView: View): TextView? {
        val res = statusBarView.context.resources
        var idRes = res.getIdentifier("clock", "id", statusBarView.context.packageName)
        if (idRes == 0) {
            idRes = res.getIdentifier("clock", "id", "com.android.systemui")
        }
        return if (idRes != 0) statusBarView.findViewById(idRes) else null
    }
}
