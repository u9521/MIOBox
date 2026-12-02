package u9521.mioBox.hook.components.systemui

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.TextView
import u9521.mioBox.config.model.ChargeIndicatorPosition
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
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/** Hot-reloadable battery meter visibility, charge indicator placement/color, and percentage formatting. */
object BatteryIconAdjust : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "BatteryIconAdjust"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(
        Keys.SystemUI.showBatteryMeter,
        Keys.SystemUI.chargeIndicatorPosition,
        Keys.SystemUI.showChargeIndicatorOnPower,
        Keys.SystemUI.hideBatteryPercent,
        Keys.SystemUI.customChargeIndicatorColor,
        Keys.SystemUI.chargeIndicatorLightColor,
        Keys.SystemUI.chargeIndicatorDarkColor,
    )

    private const val BATTERY_LAYOUT_CLASS = "com.zte.mifavor.views.MFVBatteryViewLayout"
    private const val BATTERY_METER_CLASS = "com.zte.mifavor.views.MFVBatteryMeterView"
    private const val CHARGE_INDICATOR_CLASS = "com.zte.mifavor.views.ChargeIndicator"
    private const val BATTERY_COLORS_CLASS = $$"com.zte.mifavor.views.MFVBatteryViewLayout$BatteryColors"
    private const val VIEW_TYPE_CLASS = "com.zte.mifavor.views.MFVViewType"
    private const val BATTERY_CONTROLLER_IFACE = "com.android.systemui.statusbar.policy.BatteryController"
    private const val BATTERY_CONTROLLER_IMPL = "com.android.systemui.statusbar.policy.BatteryControllerImpl"
    private const val DEPENDENCY_CLASS = "com.android.systemui.Dependency"

    private const val SHOW_MODE_INSIDE = 1
    private const val SHOW_MODE_NONE = 3
    private const val KEYGUARD_DARK_FORE_COLOR = -1728053248 // 0x99000000

    private val mainHandler = Handler(Looper.getMainLooper())
    private val generation = AtomicInteger(0)

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        !config[Keys.SystemUI.showBatteryMeter] ||
            config[Keys.SystemUI.chargeIndicatorPosition] != ChargeIndicatorPosition.DEFAULT ||
            config[Keys.SystemUI.showChargeIndicatorOnPower] ||
            config[Keys.SystemUI.hideBatteryPercent] ||
            (
                config[Keys.SystemUI.customChargeIndicatorColor] &&
                    config[Keys.SystemUI.chargeIndicatorPosition] != ChargeIndicatorPosition.HIDDEN
                )

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val cfg = config.value
        val showMeter = cfg[Keys.SystemUI.showBatteryMeter]
        val position = cfg[Keys.SystemUI.chargeIndicatorPosition]
        val effectiveOnPower = cfg[Keys.SystemUI.showChargeIndicatorOnPower] &&
            position != ChargeIndicatorPosition.HIDDEN
        val hidePercent = cfg[Keys.SystemUI.hideBatteryPercent]
        val effectiveCustomColor = cfg[Keys.SystemUI.customChargeIndicatorColor] &&
            position != ChargeIndicatorPosition.HIDDEN
        val lightColor = cfg[Keys.SystemUI.chargeIndicatorLightColor]
        val darkColor = cfg[Keys.SystemUI.chargeIndicatorDarkColor]

        if (
            showMeter &&
            position == ChargeIndicatorPosition.DEFAULT &&
            !effectiveOnPower &&
            !hidePercent &&
            !effectiveCustomColor
        ) {
            return
        }

        val mountGen = generation.incrementAndGet()
        val cl = ctx.classLoader
        val refs = BatteryReflection(cl)

        // Register cleanup before hooks so EffectScope LIFO unhooks first, then restores views.
        ctx.onDispose {
            val disposeGen = generation.incrementAndGet()
            postOrRunOnMain(mainHandler) {
                if (generation.get() == disposeGen) {
                    refreshAll(cl, refs)
                }
            }
        }

        if (effectiveOnPower) {
            hookPluggedAsCharging(ctx, refs.chargeOnBatteryChanged, CHARGE_INDICATOR_CLASS)
            hookPluggedAsCharging(ctx, refs.meterOnBatteryChanged, BATTERY_METER_CLASS)
        }

        if (effectiveOnPower || position == ChargeIndicatorPosition.INSIDE) {
            val method = refs.layoutOnBatteryChanged
            if (method == null) {
                HookLog.w(id, "target_method_miss target=$BATTERY_LAYOUT_CLASS#onBatteryLevelChanged")
            } else {
                ctx.hook(method).intercept { chain ->
                    val result = if (effectiveOnPower) {
                        val args = chain.args.toMutableList()
                        args[2] = args[1]
                        chain.proceed(args.toTypedArray())
                    } else {
                        chain.proceed()
                    }
                    if (position == ChargeIndicatorPosition.INSIDE) {
                        syncInsideLevelVisibility(chain.thisObject, refs)
                    }
                    result
                }
            }
        }

        if (hidePercent) {
            val method = refs.updateBatteryLevelText
            if (method == null) {
                HookLog.w(id, "target_method_miss target=$BATTERY_LAYOUT_CLASS#updateBatteryLevelText")
            } else {
                ctx.hook(method).intercept { chain ->
                    val target = chain.thisObject ?: return@intercept null
                    val tv = refs.currentUsedLevelView?.get(target) as? TextView ?: return@intercept null
                    val level = refs.batteryLevel?.let { runCatching { it.getInt(target) }.getOrNull() }
                        ?: return@intercept chain.proceed()
                    tv.text = String.format(Locale.getDefault(), "%d", level)
                    null
                }
            }
        }

        if (!showMeter || position != ChargeIndicatorPosition.DEFAULT) {
            val method = refs.updateBatteryLayout
            if (method == null) {
                HookLog.w(id, "target_method_miss target=$BATTERY_LAYOUT_CLASS#updateBatteryLayout")
            } else {
                ctx.hook(method).intercept { chain ->
                    val result = chain.proceed()
                    applyLayoutOverrides(chain.thisObject, refs, showMeter, position)
                    result
                }
            }
        }

        if (effectiveCustomColor) {
            val method = refs.updateChargeViewColor
            if (method != null) {
                ctx.hook(method).intercept { chain ->
                    val result = chain.proceed()
                    applyCustomChargeColor(chain.thisObject, refs, lightColor, darkColor)
                    result
                }
            }
        }

        postOrRunOnMain(mainHandler) {
            if (generation.get() == mountGen) {
                refreshAll(cl, refs)
            }
        }
    }

    private fun hookPluggedAsCharging(ctx: FeatureContext, method: Method?, className: String) {
        if (method == null) {
            HookLog.w(id, "target_method_miss target=$className#onBatteryLevelChanged")
            return
        }
        ctx.hook(method).intercept { chain ->
            val args = chain.args.toMutableList()
            args[2] = args[1]
            chain.proceed(args.toTypedArray())
        }
    }

    private fun applyLayoutOverrides(
        view: Any?,
        refs: BatteryReflection,
        showMeter: Boolean,
        position: String,
    ) {
        if (view == null) return
        runCatching {
            val showMode = refs.showMode?.getInt(view) ?: return@runCatching
            // Mode 3 means system hides the entire battery; never un-hide any views.
            if (showMode == SHOW_MODE_NONE) return@runCatching

            val insideCharge = refs.insideChargeView?.get(view)
            val outsideCharge = refs.outsideChargeView?.get(view)
            val iconView = refs.batteryIconView?.get(view)

            when (position) {
                ChargeIndicatorPosition.HIDDEN -> {
                    insideCharge?.let { refs.chargeUpdateVisibility?.invoke(it, false) }
                    outsideCharge?.let { refs.chargeUpdateVisibility?.invoke(it, false) }
                    refs.chargeViewInside?.setBoolean(view, false)
                    // Leave mCurrentChargeView non-null so updateChargeViewColor() cannot NPE.
                    iconView?.let {
                        refs.meterUpdateContentResId?.invoke(it, false)
                        refs.meterUpdateBattery?.invoke(it)
                    }
                }

                ChargeIndicatorPosition.INSIDE -> {
                    outsideCharge?.let { refs.chargeUpdateVisibility?.invoke(it, false) }
                    refs.chargeViewInside?.setBoolean(view, true)
                    if (insideCharge != null) {
                        refs.currentChargeView?.set(view, insideCharge)
                        refs.chargeUpdatePosition?.invoke(insideCharge, true)
                        refs.chargeUpdateVisibility?.invoke(insideCharge, true)
                    }
                    iconView?.let { refs.meterUpdateContentResId?.invoke(it, true) }
                    refs.layoutUpdateColor?.invoke(view)
                    if (showMode == SHOW_MODE_INSIDE) {
                        syncInsideLevelVisibility(view, refs)
                    }
                }

                ChargeIndicatorPosition.OUTSIDE -> {
                    insideCharge?.let { refs.chargeUpdateVisibility?.invoke(it, false) }
                    refs.chargeViewInside?.setBoolean(view, false)
                    if (outsideCharge != null) {
                        refs.currentChargeView?.set(view, outsideCharge)
                        refs.chargeUpdatePosition?.invoke(outsideCharge, false)
                        refs.chargeUpdateVisibility?.invoke(outsideCharge, true)
                    }
                    iconView?.let { refs.meterUpdateContentResId?.invoke(it, false) }
                    refs.layoutUpdateColor?.invoke(view)
                    if (showMode == SHOW_MODE_INSIDE) {
                        val insideLevel = refs.batteryLevelInsideView?.get(view) as? View
                        if (insideLevel != null && insideLevel.visibility != View.VISIBLE) {
                            insideLevel.visibility = View.VISIBLE
                        }
                    }
                }
            }

            if (!showMeter) {
                val container = refs.batteryContainer?.get(view) as? View
                if (container != null && container.visibility != View.GONE) {
                    container.visibility = View.GONE
                }
            }
        }.onFailure { HookLog.w(id, "apply_layout_overrides_failed", it) }
    }

    private fun syncInsideLevelVisibility(view: Any?, refs: BatteryReflection) {
        if (view == null) return
        runCatching {
            val showMode = refs.showMode?.getInt(view) ?: return@runCatching
            if (showMode != SHOW_MODE_INSIDE) return@runCatching
            val insideLevel = refs.batteryLevelInsideView?.get(view) as? View ?: return@runCatching
            val targetVis = if (isActiveCharging(view, refs)) View.GONE else View.VISIBLE
            if (insideLevel.visibility != targetVis) {
                insideLevel.visibility = targetVis
            }
        }.onFailure { HookLog.w(id, "sync_inside_level_visibility_failed", it) }
    }

    private fun isActiveCharging(view: Any, refs: BatteryReflection): Boolean {
        val charging = refs.isCharing?.let { runCatching { it.getBoolean(view) }.getOrNull() } == true
        val separation = refs.chargingSeparation?.let { runCatching { it.getInt(view) }.getOrNull() } == 1
        return charging || separation
    }

    private fun applyCustomChargeColor(
        view: Any?,
        refs: BatteryReflection,
        lightColor: Int,
        darkColor: Int,
    ) {
        if (view == null) return
        runCatching {
            val showMode = refs.showMode?.getInt(view) ?: return@runCatching
            if (showMode == SHOW_MODE_NONE) return@runCatching

            // Preserve native green color for bypass charging.
            val chargingSeparation = refs.chargingSeparation?.let { runCatching { it.getInt(view) }.getOrNull() } ?: 0
            if (chargingSeparation == 1) return@runCatching

            val chargeView = refs.currentChargeView?.get(view) ?: return@runCatching
            val viewType = refs.viewType?.get(view) ?: return@runCatching
            if (refs.viewTypeIsPhoneCallView?.invoke(viewType) == true) return@runCatching

            val targetColor = when {
                refs.viewTypeIsKeyguardDoze?.invoke(viewType) == true -> lightColor
                refs.viewTypeIsKeyguardStatusBar?.invoke(viewType) == true -> {
                    val tint = readBatteryTint(view, refs) ?: -1
                    if (tint == KEYGUARD_DARK_FORE_COLOR) darkColor else lightColor
                }

                refs.viewTypeIsQuickStatusBar?.invoke(viewType) == true -> {
                    val tint = readBatteryTint(view, refs)
                    if (tint != null && isDarkForeground(tint)) darkColor else lightColor
                }

                else -> {
                    val intensity = refs.darkIntensity?.getFloat(view) ?: 0f
                    lerpArgb(lightColor, darkColor, intensity)
                }
            }
            refs.chargeUpdateColor?.invoke(chargeView, ColorStateList.valueOf(targetColor))
        }.onFailure { HookLog.w(id, "apply_custom_charge_color_failed", it) }
    }

    private fun readBatteryTint(view: Any, refs: BatteryReflection): Int? {
        val colors = refs.batteryColorsField?.get(view) ?: return null
        return (refs.batteryColorsGetTint?.invoke(colors) as? Int)
            ?: refs.batteryColorsTintField?.let { runCatching { it.getInt(colors) }.getOrNull() }
    }

    private fun isDarkForeground(color: Int): Boolean =
        (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) < 128f

    private fun lerpArgb(startColor: Int, endColor: Int, fraction: Float): Int {
        val t = if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f)
        val startA = (startColor ushr 24) and 0xFF
        val startR = (startColor ushr 16) and 0xFF
        val startG = (startColor ushr 8) and 0xFF
        val startB = startColor and 0xFF

        val endA = (endColor ushr 24) and 0xFF
        val endR = (endColor ushr 16) and 0xFF
        val endG = (endColor ushr 8) and 0xFF
        val endB = endColor and 0xFF

        val a = (startA + (endA - startA) * t).roundToInt().coerceIn(0, 255)
        val r = (startR + (endR - startR) * t).roundToInt().coerceIn(0, 255)
        val g = (startG + (endG - startG) * t).roundToInt().coerceIn(0, 255)
        val b = (startB + (endB - startB) * t).roundToInt().coerceIn(0, 255)

        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun refreshAll(cl: ClassLoader, refs: BatteryReflection) {
        fireBatteryLevelChanged(cl)
        scanWindowRoots(id, cl, setOf(BATTERY_LAYOUT_CLASS)) { _, view ->
            runCatching {
                val mode = refs.getLevelDisplayMode?.invoke(view) as? Int
                if (mode != null) {
                    refs.updateBatteryLayout?.invoke(view, mode, true)
                }
                refs.updateBatteryLevelText?.invoke(view)
                refs.updateChargeViewColor?.invoke(view)
                view.requestLayout()
                view.invalidate()
            }.onFailure { HookLog.w(id, "refresh_battery_layout_failed", it) }
        }
    }

    private fun fireBatteryLevelChanged(cl: ClassLoader) {
        runCatching {
            val depCls = HookHelpers.clazz(cl, DEPENDENCY_CLASS) ?: return
            val sDepField = declaredField(depCls, "sDependency") ?: return
            if (sDepField.get(null) == null) return

            val depGet = HookHelpers.method(cl, DEPENDENCY_CLASS, "get", Class::class.java) ?: return
            val bcIface = HookHelpers.clazz(cl, BATTERY_CONTROLLER_IFACE) ?: return
            val bcImpl = HookHelpers.clazz(cl, BATTERY_CONTROLLER_IMPL) ?: return
            val controller = depGet.invoke(null, bcIface) ?: return
            if (!bcImpl.isInstance(controller)) return

            val hasReceived = declaredField(bcImpl, "mHasReceivedBattery")
            if (hasReceived != null && !hasReceived.getBoolean(controller)) return

            val fireMethod = HookHelpers.method(cl, BATTERY_CONTROLLER_IMPL, "fireBatteryLevelChanged")
            if (fireMethod == null) {
                HookLog.w(id, "target_method_miss target=$BATTERY_CONTROLLER_IMPL#fireBatteryLevelChanged")
                return
            }
            fireMethod.invoke(controller)
        }.onFailure { HookLog.w(id, "fire_battery_level_changed_failed", it) }
    }

    private fun requireClass(cl: ClassLoader, name: String): Class<*>? =
        HookHelpers.clazz(cl, name).also {
            if (it == null) HookLog.w(id, "target_class_miss target=$name")
        }

    private fun requireMethod(
        cl: ClassLoader,
        className: String,
        methodName: String,
        vararg params: Class<*>,
    ): Method? =
        HookHelpers.method(cl, className, methodName, *params).also {
            if (it == null) HookLog.w(id, "target_method_miss target=$className#$methodName")
        }

    private fun declaredField(cls: Class<*>, name: String): Field? =
        runCatching { cls.getDeclaredField(name).apply { isAccessible = true } }
            .onFailure { HookLog.w(id, "target_field_miss target=${cls.name}#$name", it) }
            .getOrNull()

    private class BatteryReflection(cl: ClassLoader) {
        private val layoutCls = requireClass(cl, BATTERY_LAYOUT_CLASS)
        private val meterCls = requireClass(cl, BATTERY_METER_CLASS)
        private val chargeCls = requireClass(cl, CHARGE_INDICATOR_CLASS)
        private val batteryColorsCls = HookHelpers.clazz(cl, BATTERY_COLORS_CLASS)
        private val viewTypeCls = requireClass(cl, VIEW_TYPE_CLASS)

        val updateBatteryLayout: Method? = layoutCls?.let {
            HookHelpers.method(cl, it.name, "updateBatteryLayout", Integer.TYPE, java.lang.Boolean.TYPE)
        }
        val getLevelDisplayMode: Method? = layoutCls?.let {
            HookHelpers.method(cl, it.name, "getLevelDisplayMode")
        }
        val updateBatteryLevelText: Method? = layoutCls?.let {
            HookHelpers.method(cl, it.name, "updateBatteryLevelText")
        }
        val layoutUpdateColor: Method? = layoutCls?.let {
            HookHelpers.method(cl, it.name, "updateColor")
        }
        val updateChargeViewColor: Method? = layoutCls?.let {
            requireMethod(cl, it.name, "updateChargeViewColor")
        }
        val layoutOnBatteryChanged: Method? = layoutCls?.let {
            HookHelpers.method(
                cl,
                it.name,
                "onBatteryLevelChanged",
                Integer.TYPE,
                java.lang.Boolean.TYPE,
                java.lang.Boolean.TYPE,
                java.lang.Boolean.TYPE,
                java.lang.Boolean.TYPE,
            )
        }

        val chargeOnBatteryChanged: Method? = chargeCls?.let {
            HookHelpers.method(
                cl,
                it.name,
                "onBatteryLevelChanged",
                Integer.TYPE,
                java.lang.Boolean.TYPE,
                java.lang.Boolean.TYPE,
                java.lang.Boolean.TYPE,
                Integer.TYPE,
            )
        }
        val chargeUpdateVisibility: Method? = chargeCls?.let {
            HookHelpers.method(cl, it.name, "updateVisibility", java.lang.Boolean.TYPE)
        }
        val chargeUpdatePosition: Method? = chargeCls?.let {
            HookHelpers.method(cl, it.name, "updateChargeViewPosition", java.lang.Boolean.TYPE)
        }
        val chargeUpdateColor: Method? = chargeCls?.let {
            requireMethod(cl, it.name, "undateChargeViewColor", ColorStateList::class.java)
        }

        val meterOnBatteryChanged: Method? = meterCls?.let {
            HookHelpers.method(
                cl,
                it.name,
                "onBatteryLevelChanged",
                Integer.TYPE,
                java.lang.Boolean.TYPE,
                java.lang.Boolean.TYPE,
                java.lang.Boolean.TYPE,
                Integer.TYPE,
            )
        }
        val meterUpdateContentResId: Method? = meterCls?.let {
            HookHelpers.method(cl, it.name, "updateContentResId", java.lang.Boolean.TYPE)
        }
        val meterUpdateBattery: Method? = meterCls?.let {
            HookHelpers.method(cl, it.name, "updateBattery")
        }

        val showMode: Field? = layoutCls?.let { declaredField(it, "mShowMode") }
        val batteryContainer: Field? = layoutCls?.let { declaredField(it, "mBatteryContainer") }
        val batteryIconView: Field? = layoutCls?.let { declaredField(it, "mBatteryIconView") }
        val batteryLevelInsideView: Field? = layoutCls?.let { declaredField(it, "mBatteryLevelInsideView") }
        val insideChargeView: Field? = layoutCls?.let { declaredField(it, "mInsideChargeView") }
        val outsideChargeView: Field? = layoutCls?.let { declaredField(it, "mOutsideChargeView") }
        val currentChargeView: Field? = layoutCls?.let { declaredField(it, "mCurrentChargeView") }
        val chargeViewInside: Field? = layoutCls?.let { declaredField(it, "mChargeViewInside") }
        val isCharing: Field? = layoutCls?.let { declaredField(it, "mIsCharing") }
        val chargingSeparation: Field? = layoutCls?.let { declaredField(it, "mChargingSeparation") }
        val currentUsedLevelView: Field? = layoutCls?.let { declaredField(it, "mCurrentUsedBatteryLevelView") }
        val batteryLevel: Field? = layoutCls?.let { declaredField(it, "mBateryLevel") }
        val viewType: Field? = layoutCls?.let { declaredField(it, "mType") }
        val darkIntensity: Field? = layoutCls?.let { declaredField(it, "mDarkIntensity") }
        val batteryColorsField: Field? = layoutCls?.let { declaredField(it, "mBatteryColors") }
        val batteryColorsTintField: Field? = batteryColorsCls?.let { declaredField(it, "mTint") }
        val batteryColorsGetTint: Method? = batteryColorsCls?.let { HookHelpers.method(cl, it.name, "getTint") }
        val viewTypeIsQuickStatusBar: Method? = viewTypeCls?.let {
            HookHelpers.method(cl, it.name, "isQuickStatusBar")
        }

        val viewTypeIsKeyguardStatusBar: Method? = viewTypeCls?.let {
            requireMethod(cl, it.name, "isKeyguardStatusBar")
        }
        val viewTypeIsKeyguardDoze: Method? = viewTypeCls?.let {
            requireMethod(cl, it.name, "isKeyguardDoze")
        }
        val viewTypeIsPhoneCallView: Method? = viewTypeCls?.let {
            requireMethod(cl, it.name, "isPhoneCallView")
        }
    }
}
