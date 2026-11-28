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

/** Restores carrier label font styling in the keyguard status bar. */
object KeyguardStatusBarFontRestore : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "KeyguardStatusBarFontRestore"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.SystemUI.statusbarFontRestore)

    private const val KEYGUARD_STATUS_BAR_VIEW = "com.android.systemui.statusbar.phone.KeyguardStatusBarView"
    private const val KEYGUARD_STATUS_BAR_VIEW_ADAPT = "com.zte.adapt.mifavor.statusbar.KeyguardStatusBarViewAdapt"
    private val BOLD_SPEC = FontOverrideSpec(bold = true)

    private val tracker = FontRestoreTracker(id)

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.SystemUI.statusbarFontRestore]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.SystemUI.statusbarFontRestore]) return

        val activeGen = tracker.nextGeneration()
        ctx.onDispose { tracker.dispose() }

        val cl = ctx.classLoader
        HookHelpers.method(cl, KEYGUARD_STATUS_BAR_VIEW, "onFinishInflate")?.let { m ->
            ctx.hook(m).intercept { chain ->
                val r = chain.proceed()
                tracker.runOnMain {
                    if (!tracker.isActive(activeGen)) return@runOnMain
                    runCatching { applyToInstance(chain.thisObject) }
                        .onFailure { HookLog.w(id, "apply_hook_failed", it) }
                }
                r
            }
        }

        HookHelpers.method(
            cl,
            KEYGUARD_STATUS_BAR_VIEW_ADAPT,
            "handKeyguardCarrierTextLayout",
            TextView::class.java,
        )?.let { m ->
            ctx.hook(m).intercept { chain ->
                val tv = chain.getArg(0) as? TextView
                tracker.wrapResourceRefresh(
                    views = listOfNotNull(tv),
                    proceed = { chain.proceed() },
                    reapply = {
                        if (!tracker.isActive(activeGen)) return@wrapResourceRefresh
                        if (tv != null) {
                            runCatching { tracker.applyTo(tv, BOLD_SPEC) }
                                .onFailure { HookLog.w(id, "apply_adapt_hook_failed", it) }
                        }
                    },
                )
            }
        }

        tracker.runOnMain {
            if (!tracker.isActive(activeGen)) return@runOnMain
            tracker.scanWindowRoots(cl, setOf(KEYGUARD_STATUS_BAR_VIEW)) { _, view ->
                runCatching { applyToInstance(view) }
                    .onFailure { HookLog.w(id, "apply_scan_failed", it) }
            }
        }
    }

    private fun applyToInstance(instance: Any?) {
        if (instance == null) return
        (HookHelpers.getField(instance, "mCarrierLabel") as? TextView)?.let { tracker.applyTo(it, BOLD_SPEC) }
    }
}
