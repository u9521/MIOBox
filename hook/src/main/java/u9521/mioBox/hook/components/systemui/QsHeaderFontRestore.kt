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

/** Restores font styling in the quick settings header. */
object QsHeaderFontRestore : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "QsHeaderFontRestore"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.SystemUI.statusbarFontRestore)

    private const val CC_HEADER_VIEW = "com.zte.controlcenter.widget.CCHeaderView"

    private val BOLD_SPEC = FontOverrideSpec(bold = true)
    private val CLOCK_SPEC = FontOverrideSpec(bold = false, clearFontFeature = true)

    private val tracker = FontRestoreTracker(id)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.SystemUI.statusbarFontRestore]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.SystemUI.statusbarFontRestore]) return

        val activeGen = tracker.nextGeneration()
        ctx.onDispose { tracker.dispose() }

        val cl = ctx.classLoader
        HookHelpers.method(cl, CC_HEADER_VIEW, "updateHeaderResources")?.let { m ->
            ctx.hook(m).intercept { chain ->
                if (!tracker.isActive(activeGen)) return@intercept chain.proceed()
                val header = chain.thisObject
                val preTargets = headerTargets(header)
                tracker.wrapResourceRefresh(
                    views = preTargets.map { it.first },
                    proceed = { chain.proceed() },
                    reapply = {
                        if (!tracker.isActive(activeGen)) return@wrapResourceRefresh
                        headerTargets(header).forEach { (tv, spec) -> tracker.applyTo(tv, spec) }
                    },
                )
            }
        }

        tracker.runOnMain {
            if (!tracker.isActive(activeGen)) return@runOnMain
            tracker.scanWindowRoots(cl, setOf(CC_HEADER_VIEW)) { _, view ->
                runCatching {
                    headerTargets(view).forEach { (tv, spec) -> tracker.applyTo(tv, spec) }
                }.onFailure { HookLog.w(id, "apply_scan_failed", it) }
            }
        }
    }

    private fun headerTargets(headerView: Any?): List<Pair<TextView, FontOverrideSpec>> {
        if (headerView == null) return emptyList()
        return buildList(3) {
            (HookHelpers.getField(headerView, "mDateView") as? TextView)?.let { add(it to BOLD_SPEC) }
            (HookHelpers.getField(headerView, "mClockView") as? TextView)?.let { add(it to CLOCK_SPEC) }
            ((HookHelpers.getField(headerView, "carrierText") ?: HookHelpers.getField(
                headerView,
                "mCarrierText",
            )) as? TextView)?.let { add(it to BOLD_SPEC) }
        }
    }
}
