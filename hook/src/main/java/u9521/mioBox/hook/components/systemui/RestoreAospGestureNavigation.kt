package u9521.mioBox.hook.components.systemui

import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.Context
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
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
 * P7 also restores the AOSP four-colour assistant progress animation that ZTE replaces with a wave,
 * and P8 keeps GameSpace anti-misoperation and the top GameCC swipe-in exclusion working without FSGF.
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
        $$"com.android.systemui.navigationbar.gestural.BackPanelController$configurationListener$1"
    private const val CLS_NAVBAR_ZTE = "com.zte.feature.navigationbar.NavigationBarZte"
    private const val CLS_INVOCATION_LIGHTS_VIEW = "com.android.systemui.assist.ui.InvocationLightsView"
    private const val CLS_INVOCATION_LIGHTS_ADAPT = "com.zte.adapt.mifavor.navbar.InvocationLightsViewAdapt"
    private const val CLS_DEFAULT_UI_CTRL = "com.android.systemui.assist.ui.DefaultUiController"
    private const val CLS_GAME_SPACE_CTRL = "com.zte.feature.game_mode.GameSpaceController"
    private const val CLS_APP_TOOLS = "com.zte.tools.AppTools"
    private const val SYSUI_PKG = "com.android.systemui"
    private const val KEY_FULL_SCREEN_GESTURE = "FULL_SCREEN_GESTURE"
    private const val SYSUI_STATE_ONE_HANDED_ACTIVE = 65536L
    private const val KEY_GAME_SCENE = "nubia_game_scene"
    private const val KEY_STREAM_GAME_SCENE = "streamgame_game_scene"
    private const val DIMEN_GAME_MARGIN_TOP = "back_gesture_game_margin_top"

    private data class GameMarginCache(
        val densityDpi: Int,
        val portraitPx: Int,
        val landscapePx: Int,
    )

    @Volatile
    private var gameSpaceBackDisabled = false

    @Volatile
    private var gameCCEnabled = false

    @Volatile
    private var streamGameCCEnabled = false

    @Volatile
    private var gameMarginCache: GameMarginCache? = null

    @Volatile
    private var gameMarginResId: Int = -1

    private val observerLock = Any()
    private var streamGameResolver: ContentResolver? = null
    private var streamGameObserver: ContentObserver? = null

    override fun isEnabled(config: ConfigSnapshot): Boolean =
        config[Keys.SystemUI.restoreAospGestureNavigation]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        if (!config.value[Keys.SystemUI.restoreAospGestureNavigation]) return
        val cl = ctx.classLoader

        ctx.onDispose {
            gameSpaceBackDisabled = false
            gameCCEnabled = false
            streamGameCCEnabled = false
            gameMarginCache = null
            gameMarginResId = -1
            synchronized(observerLock) {
                streamGameObserver?.let { observer ->
                    runCatching { streamGameResolver?.unregisterContentObserver(observer) }
                        .onFailure { HookLog.w(id, "unregister_stream_game_observer_failed", it) }
                }
                streamGameObserver = null
                streamGameResolver = null
            }
        }

        // These accessors are tiny/final and get inlined by ART; deoptimize them (and their direct
        // callers) so the hooks below stay observable.
        Deopt.all(ctx.module, cl, CLS_CONFIG, CLS_FEATURE, CLS_ADAPT, CLS_FSGF)
        Deopt.methods(ctx.module, cl, CLS_GAME_SPACE_CTRL, "handleGestureSize", "handleGameMode", "start")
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
            "isWithinInsets",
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

        // P0 game-mode & unguarded FSGF crash fix: with FSGF disabled, onSystemUiReady skips
        // initializing mGestureStubBar/mContext, so unguarded methods throw NPE when called by
        // GameSpaceController or SystemUI callbacks. Sync authoritative game states and no-op them.
        installFsgfBooleanSetter(ctx, cl, "setBackGestureDisabled") { gameSpaceBackDisabled = it }
        installFsgfBooleanSetter(ctx, cl, "setGameCCEnabled") { gameCCEnabled = it }
        installFsgfBooleanSetter(ctx, cl, "setStreamGameCCEnabled") { streamGameCCEnabled = it }
        installFsgfConstStub(
            ctx,
            cl,
            "onSettingsChanged",
            null,
            java.lang.Boolean.TYPE,
            Uri::class.java,
            Integer.TYPE,
        )
        for (methodName in arrayOf("updateDisplaySize", "updateBackStub", "handleModeChange")) {
            installFsgfConstStub(ctx, cl, methodName, null)
        }
        installFsgfConstStub(ctx, cl, "hasCarVirtualDisplay", false)

        // Sync initial GameCC / stream-game flags once GameSpaceController boots, and observe
        // streamgame_game_scene directly since FSGF's own settings observer is disabled.
        HookHelpers.method(cl, CLS_GAME_SPACE_CTRL, "start")?.let { m ->
            ctx.hook(m).intercept { chain ->
                val result = chain.proceed()
                syncGameModeInitialState(cl)
                result
            }
        } ?: HookLog.w(id, "target_method_miss target=$CLS_GAME_SPACE_CTRL#start")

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

        // P5 (full-screen back & game-mode anti-misop): ZTE's adapt returns true when edge-back is
        // allowed. Ignore QuickStep's immersive disable bit so fullscreen apps allow back, while
        // respecting GameSpaceController's setBackGestureDisabled lock for single-swipe anti-misop.
        HookHelpers.method(
            cl,
            CLS_ADAPT,
            "isBackGestureDisabled",
            java.lang.Long.TYPE,
            java.lang.Boolean.TYPE,
        )?.let { m ->
            ctx.hook(m).intercept { !gameSpaceBackDisabled }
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
                        val view = self as? View ?: return@intercept result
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

        HookHelpers.method(cl, CLS_INVOCATION_LIGHTS_ADAPT, "getViewHeight", Integer.TYPE)?.let { m ->
            ctx.hook(m).intercept { chain -> chain.getArg(0) }
        } ?: HookLog.w(id, "target_method_miss target=$CLS_INVOCATION_LIGHTS_ADAPT#getViewHeight")

        HookHelpers.method(cl, CLS_DEFAULT_UI_CTRL, "updateUi", Integer.TYPE, Integer.TYPE)
            ?.let { m ->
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

        // P8: reserve the top GameCC trigger area during game/stream-game mode (main display only,
        // disabled while one-handed mode is active), matching GestureStubView's top margin rule.
        installGameCcTopExclusion(ctx, cl)
    }

    private fun installFsgfBooleanSetter(
        ctx: FeatureContext,
        cl: ClassLoader,
        methodName: String,
        onValue: (Boolean) -> Unit,
    ) {
        HookHelpers.method(cl, CLS_FSGF, methodName, java.lang.Boolean.TYPE)?.let { m ->
            ctx.hook(m).intercept { chain ->
                onValue((chain.getArg(0) as? Boolean) == true)
                null
            }
        } ?: HookLog.w(id, "target_method_miss target=$CLS_FSGF#$methodName")
    }

    private fun installFsgfConstStub(
        ctx: FeatureContext,
        cl: ClassLoader,
        methodName: String,
        returnValue: Any?,
        vararg params: Class<*>,
    ) {
        HookHelpers.method(cl, CLS_FSGF, methodName, *params)?.let { m ->
            ctx.hook(m).intercept { returnValue }
        } ?: HookLog.w(id, "target_method_miss target=$CLS_FSGF#$methodName")
    }

    @SuppressLint("PrivateApi")
    private fun resolveSystemUiContext(cl: ClassLoader): Context? {
        runCatching {
            HookHelpers.method(cl, CLS_APP_TOOLS, "getAppContext")?.invoke(null) as? Context
        }.getOrNull()?.let { return it }
        return runCatching {
            Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication")
                .invoke(null) as? Context
        }.getOrNull()
    }

    private fun syncGameModeInitialState(cl: ClassLoader) {
        runCatching {
            val context = resolveSystemUiContext(cl) ?: return
            val cr = context.contentResolver
            gameCCEnabled = runCatching {
                Settings.Global.getInt(cr, KEY_GAME_SCENE, 0) == 1
            }.getOrDefault(false)
            streamGameCCEnabled = runCatching {
                Settings.Global.getInt(cr, KEY_STREAM_GAME_SCENE, 0) > 0
            }.getOrDefault(false)

            val uri = Settings.Global.getUriFor(KEY_STREAM_GAME_SCENE) ?: return
            synchronized(observerLock) {
                if (streamGameObserver != null) return
                val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) {
                        streamGameCCEnabled = runCatching {
                            Settings.Global.getInt(cr, KEY_STREAM_GAME_SCENE, 0) > 0
                        }.getOrDefault(false)
                    }
                }
                cr.registerContentObserver(uri, false, observer)
                streamGameResolver = cr
                streamGameObserver = observer
            }
        }.onFailure {
            HookLog.w(id, "sync_game_mode_initial_state_failed", it)
        }
    }

    private fun installGameCcTopExclusion(ctx: FeatureContext, cl: ClassLoader) {
        val ebghCls = HookHelpers.clazz(cl, CLS_EBGH) ?: run {
            HookLog.w(id, "target_class_miss target=$CLS_EBGH")
            return
        }
        fun reqField(name: String) = HookHelpers.findField(ebghCls, name).also {
            if (it == null) HookLog.w(id, "target_field_miss target=$CLS_EBGH#$name")
        }
        val mContextField = reqField("mContext") ?: return
        val mDisplayIdField = reqField("mDisplayId") ?: return
        val mDisplaySizeField = reqField("mDisplaySize") ?: return
        val mSysUiFlagsField = reqField("mSysUiFlags") ?: return
        val isWithinInsetsM = HookHelpers.method(
            cl,
            CLS_EBGH,
            "isWithinInsets",
            Integer.TYPE,
            Integer.TYPE,
        ) ?: run {
            HookLog.w(id, "target_method_miss target=$CLS_EBGH#isWithinInsets")
            return
        }

        ctx.hook(isWithinInsetsM).intercept { chain ->
            if (!gameCCEnabled && !streamGameCCEnabled) {
                return@intercept chain.proceed()
            }
            val self = chain.thisObject ?: return@intercept chain.proceed()
            val blocked = runCatching {
                if (mDisplayIdField.getInt(self) != 0) return@runCatching false
                if ((mSysUiFlagsField.getLong(self) and SYSUI_STATE_ONE_HANDED_ACTIVE) != 0L) {
                    return@runCatching false
                }
                val displaySize = mDisplaySizeField.get(self) as? Point ?: return@runCatching false
                val context = mContextField.get(self) as? Context ?: return@runCatching false
                val y = (chain.getArg(1) as? Int) ?: return@runCatching false
                val topMarginPx = resolveGameMarginPx(context, landscape = displaySize.x > displaySize.y)
                y < topMarginPx
            }.getOrDefault(false)
            if (blocked) false else chain.proceed()
        }
    }

    private fun resolveGameMarginPx(context: Context, landscape: Boolean): Int {
        val baseConfig = context.resources.configuration
        val dpi = baseConfig.densityDpi
        val cached = gameMarginCache
        if (cached != null && cached.densityDpi == dpi) {
            return if (landscape) cached.landscapePx else cached.portraitPx
        }
        val portraitPx = readGameMarginPx(context, baseConfig, Configuration.ORIENTATION_PORTRAIT)
        val landscapePx = readGameMarginPx(context, baseConfig, Configuration.ORIENTATION_LANDSCAPE)
        gameMarginCache = GameMarginCache(dpi, portraitPx, landscapePx)
        return if (landscape) landscapePx else portraitPx
    }

    @SuppressLint("DiscouragedApi")
    private fun readGameMarginPx(context: Context, baseConfig: Configuration, orientation: Int): Int {
        val fallbackDp = if (orientation == Configuration.ORIENTATION_LANDSCAPE) 124f else 266f
        val density = context.resources.displayMetrics.density
        val fallbackPx = (fallbackDp * density + 0.5f).toInt()
        return runCatching {
            var resId = gameMarginResId
            if (resId < 0) {
                resId = context.resources.getIdentifier(DIMEN_GAME_MARGIN_TOP, "dimen", SYSUI_PKG)
                gameMarginResId = resId
            }
            if (resId == 0) return@runCatching fallbackPx
            val oriented = Configuration(baseConfig).apply {
                this.orientation = orientation
            }
            context.createConfigurationContext(oriented).resources.getDimensionPixelSize(resId)
        }.getOrDefault(fallbackPx)
    }
}
