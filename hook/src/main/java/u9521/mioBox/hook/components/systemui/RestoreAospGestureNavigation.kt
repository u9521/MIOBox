package u9521.mioBox.hook.components.systemui

import android.graphics.Canvas
import android.graphics.Paint
import android.view.InputEvent
import android.view.MotionEvent
import android.view.View
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.components.systemui.color.SystemUIColor
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal
import u9521.mioBox.hook.kernel.ReloadPolicy

/**
 * Disables ZTE's full-screen gesture feature so AOSP once again owns the edge-back gesture.
 *
 * The OEM feature ([com.zte.feature.fullscreen_gesture.FullScreenGestureFeature]) reads
 * Config.getBoolean("FULL_SCREEN_GESTURE") in its constructor and, while enabled, draws its own
 * GestureStub overlay and injects KEYCODE_BACK, which short-circuits
 * EdgeBackGestureHandler#onInputEvent and nulls the AOSP edge-back plugin (forceNotUseEdgeBackPlugin).
 * Forcing that config value to false prevents the stub window from ever being created, so AOSP's
 * BackPanelController (back indicator) and predictive-back path come back. Home/recents are hosted
 * by Launcher Quickstep and are unaffected. Takes effect after a SystemUI restart.
 * P7 also restores the AOSP four-colour assistant progress animation that ZTE replaces with a wave.
 */
object RestoreAospGestureNavigation : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "RestoreAospGestureNavigation"
    override val reloadPolicy: ReloadPolicy = ReloadPolicy.RESTART_HOST

    override val configSpec: ConfigSpec<ConfigSnapshot> =
        KeyedConfigSpec(Keys.SystemUI.restoreAospGestureNavigation)

    private const val CLS_CONFIG = "com.zte.base.Config"
    private const val CLS_FEATURE = "com.zte.base.Feature"
    private const val CLS_FSGF = "com.zte.feature.fullscreen_gesture.FullScreenGestureFeature"
    private const val CLS_ADAPT = "com.zte.adapt.mifavor.navbar.EdgeBackGestureHandlerAdapt"
    private const val CLS_EBGH = "com.android.systemui.navigationbar.gestural.EdgeBackGestureHandler"
    private const val CLS_BACKPANEL = "com.android.systemui.navigationbar.gestural.BackPanel"
    private const val CLS_BACKPANEL_CTRL = "com.android.systemui.navigationbar.gestural.BackPanelController"
    private const val CLS_BACKPANEL_CFG_LISTENER =
        "com.android.systemui.navigationbar.gestural.BackPanelController\$configurationListener\$1"
    private const val CLS_NAVBAR_ZTE = "com.zte.feature.navigationbar.NavigationBarZte"
    private const val CLS_INVOCATION_LIGHTS_VIEW = "com.android.systemui.assist.ui.InvocationLightsView"
    private const val CLS_INVOCATION_LIGHTS_ADAPT = "com.zte.adapt.mifavor.navbar.InvocationLightsViewAdapt"
    private const val CLS_DEFAULT_UI_CTRL = "com.android.systemui.assist.ui.DefaultUiController"
    private const val KEY_FULL_SCREEN_GESTURE = "FULL_SCREEN_GESTURE"

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.SystemUI.restoreAospGestureNavigation]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.SystemUI.restoreAospGestureNavigation]) return
        val cl = ctx.classLoader

        // These accessors are tiny/final and get inlined by ART; deoptimize them (and their direct
        // callers) so the hooks below stay observable.
        Deopt.all(ctx.module, cl, CLS_CONFIG, CLS_FEATURE, CLS_ADAPT)
        Deopt.methods(
            ctx.module,
            cl,
            CLS_EBGH,
            "onInputEvent",
            "onMotionEvent",
            "setEdgeBackPlugin",
            "resetEdgeBackPlugin",
            "updateIsEnabledInner",
            "isHandlingGestures",
        )
        Deopt.methods(ctx.module, cl, CLS_NAVBAR_ZTE, "isHandlingGestures")
        // P6 relies on BackPanel#updateArrowPaint being observable. That method is tiny and ART
        // inlines it into BackPanelController#updateConfiguration, so a plain hook never fires (the
        // indicator would keep the OEM static colour = identical in light/dark). Deoptimize the
        // BackPanel class plus the controller/listener callers so the interceptor sees the call.
        Deopt.all(ctx.module, cl, CLS_BACKPANEL)
        Deopt.methods(ctx.module, cl, CLS_BACKPANEL_CTRL, "updateConfiguration", "onViewAttached")
        Deopt.methods(ctx.module, cl, CLS_BACKPANEL_CFG_LISTENER, "onConfigChanged")

        // P0: Feature's constructor derives mEnabled from Config.getBoolean("FULL_SCREEN_GESTURE").
        // Force that single key to false so the OEM feature never builds its GestureStub overlay.
        HookHelpers.method(cl, CLS_CONFIG, "getBoolean", String::class.java)?.let { m ->
            ctx.hook(m).intercept { chain ->
                if ((chain.getArg(0) as? String) == KEY_FULL_SCREEN_GESTURE) false else chain.proceed()
            }
        } ?: HookLog.w(id, "target_method_miss target=$CLS_CONFIG#getBoolean")

        // P0 backup: report the OEM feature as disabled even if mEnabled was already cached.
        val fsgfCls = HookHelpers.clazz(cl, CLS_FSGF)
        if (fsgfCls != null) {
            HookHelpers.method(cl, CLS_FEATURE, "getMEnabled")?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val self = chain.thisObject
                    if (self != null && fsgfCls.isInstance(self)) false else chain.proceed()
                }
            }
        }

        // P1: keep isHandlingGestures consistent with AOSP; NavigationBarZte would otherwise keep
        // returning true through VoiceGestureModule even with the full-screen feature disabled.
        HookHelpers.method(cl, CLS_ADAPT, "isHandlingGestures", java.lang.Boolean.TYPE)?.let { m ->
            ctx.hook(m).intercept { chain -> chain.getArg(0) }
        }

        // P3 backups: never short-circuit AOSP even if the config hook is bypassed somewhere.
        HookHelpers.method(cl, CLS_ADAPT, "handleMotionEvent", InputEvent::class.java)?.let { m ->
            ctx.hook(m).intercept { false }
        }
        HookHelpers.method(cl, CLS_ADAPT, "forceNotUseEdgeBackPlugin")?.let { m ->
            ctx.hook(m).intercept { false }
        }

        // P4 (crash fix): once AOSP owns the edge stream, EdgeBackGestureHandler#onInputEvent ends
        // with `onMotionEvent(ev); try { ev.recycle(); }`. The InputEventReceiver that invoked it
        // also recycles the same event in finishInputEvent, so MotionEvent.recycle() throws
        // "recycled twice!" - swallowed as ERROR spam there and fatal inside the un-guarded
        // OneHandedTouchHandler monitor. Reimplement onInputEvent to run the AOSP onMotionEvent
        // path but leave recycling to finishInputEvent (single recycle, no crash).
        val onMotionEventM = HookHelpers.method(cl, CLS_EBGH, "onMotionEvent", MotionEvent::class.java)
        if (onMotionEventM == null) {
            HookLog.w(id, "target_method_miss target=$CLS_EBGH#onMotionEvent")
        } else {
            onMotionEventM.isAccessible = true
            HookHelpers.method(cl, CLS_EBGH, "onInputEvent", InputEvent::class.java)?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val ev = chain.getArg(0)
                    if (ev is MotionEvent) {
                        val self = chain.thisObject
                        if (self != null) runCatching { onMotionEventM.invoke(self, ev) }
                        null // do NOT recycle here; finishInputEvent recycles once
                    } else {
                        chain.proceed()
                    }
                }
            } ?: HookLog.w(id, "target_method_miss target=$CLS_EBGH#onInputEvent")
        }

        // P5 (full-screen back fix): ZTE's adapt decides "back allowed" via its own bit test
        // (8 & flags)==0 && (flags & 64)!=0; when FSGF is disabled this falls back to the AOSP
        // QuickStep flag, which reports back as DISABLED inside immersive/fullscreen apps and kills
        // the edge-back gesture there (stock ZTE still allowed it). Ignore this ZTE-layer disable and
        // let the remaining AOSP guards (mIsBackGestureAllowed, quickstep, blocking activity, touch
        // region, three-button nav) decide.
        HookHelpers.method(
            cl,
            CLS_ADAPT,
            "isBackGestureDisabled",
            java.lang.Long.TYPE,
            java.lang.Boolean.TYPE,
        )?.let { m ->
            ctx.hook(m).intercept { true }
        } ?: HookLog.w(id, "target_method_miss target=$CLS_ADAPT#isBackGestureDisabled")

        // P6 (indicator colour). BackPanel#updateArrowPaint picks Material roles by uiMode:
        // day = SecondaryFixedDim/OnSecondaryFixed, night = SecondaryContainer/OnSecondaryContainer.
        // This ROM leaves those framework attrs unpopulated, so [SystemUIColor] recomputes the roles
        // from the device's own primary colours and tracks the current mode.
        val bpCls = HookHelpers.clazz(cl, CLS_BACKPANEL)
        if (bpCls == null) {
            HookLog.w(id, "target_class_miss target=$CLS_BACKPANEL")
        } else {
            // day: pill = SecondaryFixedDim, arrow = OnSecondaryFixed
            // night: pill = SecondaryContainer, arrow = OnSecondaryContainer
            fun paintColors(): Pair<Int, Int> {
                val night = SystemUIColor.night
                val s = if (night) SystemUIColor.dark else SystemUIColor.light
                val arrow = if (night) s.onSecondaryContainer else s.onSecondaryFixed
                val bg = if (night) s.secondaryContainer else s.secondaryFixedDim
                return arrow to bg
            }

            // Primary: after the OEM updateArrowPaint runs, overwrite the two paint colours.
            bpCls.declaredMethods.firstOrNull { it.name.startsWith("updateArrowPaint") }?.let { m ->
                ctx.hook(m).intercept { chain ->
                    val result = chain.proceed()
                    chain.thisObject?.let { self ->
                        val view = self as? android.view.View ?: return@intercept result
                        // Force-dark re-tints the paint colours; keep the ARGB set below.
                        view.isForceDarkAllowed = false
                        val arrowPaint = HookHelpers.getField(view, "arrowPaint") as? Paint
                        val bgPaint = HookHelpers.getField(view, "arrowBackgroundPaint") as? Paint
                        paintColors().let { (arrow, bg) ->
                            arrowPaint?.color = arrow
                            bgPaint?.color = bg
                        }
                    }
                    result
                }
            } ?: HookLog.w(id, "target_method_miss target=$CLS_BACKPANEL#updateArrowPaint")

        }

        // P7: restore the AOSP four-colour assistant progress animation. ZTE replaces the
        // InvocationLightsView drawing via InvocationLightsViewAdapt and shrinks the assist window
        // in DefaultUiController.updateUi; undo both and pin the Google colours.
        Deopt.methods(ctx.module, cl, CLS_INVOCATION_LIGHTS_VIEW, "onDraw", "onFinishInflate", "onInvocationProgress")
        Deopt.all(ctx.module, cl, CLS_INVOCATION_LIGHTS_ADAPT)
        Deopt.methods(ctx.module, cl, CLS_DEFAULT_UI_CTRL, "updateUi")

        HookHelpers.method(cl, CLS_INVOCATION_LIGHTS_ADAPT, "handleOnDraw", Canvas::class.java)?.let { m ->
            ctx.hook(m).intercept { false }
        } ?: HookLog.w(id, "target_method_miss target=$CLS_INVOCATION_LIGHTS_ADAPT#handleOnDraw")

        HookHelpers.method(cl, CLS_INVOCATION_LIGHTS_ADAPT, "getViewHeight", java.lang.Integer.TYPE)?.let { m ->
            ctx.hook(m).intercept { chain -> chain.getArg(0) }
        } ?: HookLog.w(id, "target_method_miss target=$CLS_INVOCATION_LIGHTS_ADAPT#getViewHeight")

        HookHelpers.method(cl, CLS_DEFAULT_UI_CTRL, "updateUi", java.lang.Integer.TYPE, java.lang.Integer.TYPE)?.let { m ->
            ctx.hook(m).intercept { null }
        } ?: HookLog.w(id, "target_method_miss target=$CLS_DEFAULT_UI_CTRL#updateUi")

        HookHelpers.method(cl, CLS_INVOCATION_LIGHTS_VIEW, "onFinishInflate")?.let { m ->
            ctx.hook(m).intercept { chain ->
                val result = chain.proceed()
                (chain.thisObject as? View)?.let { view ->
                    view.isForceDarkAllowed = false
                    runCatching {
                        view.javaClass.getMethod(
                            "setColors",
                            Integer.TYPE, Integer.TYPE,
                            Integer.TYPE, Integer.TYPE,
                        ).invoke(
                            view,
                            0xFF4285F4.toInt(), 0xFFEA4335.toInt(),
                            0xFFFBBC05.toInt(), 0xFF34A853.toInt(),
                        )
                    }
                }
                result
            }
        } ?: HookLog.w(id, "target_method_miss target=$CLS_INVOCATION_LIGHTS_VIEW#onFinishInflate")
    }
}
