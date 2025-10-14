package u9521.mioBox.hook.components.systemui

import android.content.Context
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.provider.Settings
import android.view.View
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.Disposer
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.ReadOnlySignal
import u9521.mioBox.hook.kernel.ReloadPolicy
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Enables AOSP wired charging ripple and optionally suppresses native lockscreen charging animations. */
object AospChargingRipple : FeaturePlugin<AospChargingRipple.Config> {
    data class Config(
        val enabled: Boolean,
        val hideNativeLockscreenAnim: Boolean,
    )

    override val id: String = "systemui.aosp_charging_ripple"
    override val reloadPolicy: ReloadPolicy = ReloadPolicy.HOT

    override val configSpec: ConfigSpec<Config> = object : ConfigSpec<Config> {
        override fun project(snapshot: ConfigSnapshot): Config = Config(
            enabled = snapshot[Keys.SystemUI.aospChargingRipple],
            hideNativeLockscreenAnim = snapshot[Keys.SystemUI.aospChargingRippleHideNative],
        )

        override fun needsRemount(oldConfig: Config, newConfig: Config): Boolean = false
    }

    override fun isEnabled(config: Config): Boolean = config.enabled

    private const val ADAPT_CLASS = "com.zte.adapt.mifavor.statusbar.WiredChargingRippleControllerAdaptKt"
    private const val CONTROLLER_CLASS = "com.android.systemui.charging.WiredChargingRippleController"
    private const val CONFIG_LISTENER_CLASS =
        $$"com.android.systemui.charging.WiredChargingRippleController$registerCallbacks$configurationChangedListener$1"
    private const val RIPPLE_CALLBACK_PREFIX = "com.android.systemui.charging.WiredChargingRippleController$"
    private const val BATTERY_ADAPT_CLASS = "com.zte.adapt.mifavor.statusbar.BatteryControllerImplAdapt"
    private const val CHARGING_FEATURE_CLASS = "com.zte.feature.charging.ChargingFeature"
    private const val FEATURE_CLASS = "com.zte.base.Feature"
    private const val SYSTEMUI_APP_CLASS = "com.android.systemui.SystemUIApplication"
    private const val DEPENDENCY_CLASS = "com.android.systemui.Dependency"
    private const val COMMAND_QUEUE_CLASS = "com.android.systemui.statusbar.CommandQueue"
    private const val CHARGING_RIPPLE_COMMAND = "charging-ripple"
    private const val OUTER_THIS_FIELD = $$"this$0"
    private const val CHARGE_SEPARATION_SWITCH = "charge_separation_switch"
    private const val CHARGING_VIEW_FEATURE_KEY = "CHARGING_VIEW"
    private const val RIPPLE_DEFAULT_ALPHA = 115

    private val HANDLER_TOKEN = Any()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val stateLock = Any()
    private val generation = AtomicInteger(0)

    /** Process-lifetime singleton controllers whose callbacks have already been registered. */
    private val registeredControllers = WeakHashMap<Any, Boolean>()

    @Volatile
    private var mountDisposed = false

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<Config>) {
        if (!config.value.enabled) return

        mountDisposed = false
        val mountGen = generation.incrementAndGet()
        val cl = ctx.classLoader
        var subscription: Disposer? = null

        // Registered before hooks so EffectScope LIFO unhooks everything before cleanup runs.
        ctx.onDispose {
            generation.incrementAndGet()
            mountDisposed = true
            mainHandler.removeCallbacksAndMessages(HANDLER_TOKEN)
            subscription?.dispose()
            subscription = null
        }

        installHooks(ctx, cl, config)

        postMainTask(mountGen) {
            ensureControllerRegisteredAndSynced(cl)
        }
        if (config.value.hideNativeLockscreenAnim) {
            postMainTask(mountGen) {
                hideNativeChargingViews(cl)
            }
        }

        val sub = config.observe { cfg ->
            if (mountDisposed || generation.get() != mountGen) return@observe
            if (cfg.hideNativeLockscreenAnim) {
                postMainTask(mountGen) {
                    hideNativeChargingViews(cl)
                }
            }
        }
        subscription = sub
        if (mountDisposed) {
            sub.dispose()
        }
    }

    private fun installHooks(ctx: FeatureContext, cl: ClassLoader, config: ReadOnlySignal<Config>) {
        Deopt.methods(ctx.module, cl, CONTROLLER_CLASS, "registerCallbacks", "startRipple")
        Deopt.methods(ctx.module, cl, CONFIG_LISTENER_CLASS, "onUiModeChanged", "onThemeChanged")
        Deopt.methods(
            ctx.module,
            cl,
            "com.android.systemui.statusbar.policy.BatteryControllerImpl",
            "addCallback",
            "fireBatteryLevelChanged",
        )

        val controllerClass = HookHelpers.clazz(cl, CONTROLLER_CLASS)

        // Hook 1: Unblock ZTE's disable check for WiredChargingRippleController.
        val isDisabledMethod = controllerClass?.let {
            HookHelpers.method(cl, ADAPT_CLASS, "isDisabledByZte", it)
        } ?: HookHelpers.methodsNamed(cl, ADAPT_CLASS, "isDisabledByZte").firstOrNull()
        if (isDisabledMethod != null) {
            ctx.hook(isDisabledMethod).intercept { false }
        } else {
            HookLog.w(id, "method_missing target=$ADAPT_CLASS#isDisabledByZte")
        }

        // Hook 2: Record callback registration on the singleton across hot-reload cycles.
        val registerCallbacksMethod = HookHelpers.method(cl, CONTROLLER_CLASS, "registerCallbacks")
            ?: HookHelpers.methodsNamed(cl, CONTROLLER_CLASS, "registerCallbacks").firstOrNull()
        if (registerCallbacksMethod != null) {
            ctx.hook(registerCallbacksMethod).intercept { chain ->
                val result = chain.proceed()
                if (isDisabledMethod != null) {
                    chain.thisObject?.let { controller ->
                        synchronized(stateLock) {
                            registeredControllers[controller] = true
                        }
                    }
                }
                result
            }
        } else {
            HookLog.w(id, "method_missing target=$CONTROLLER_CLASS#registerCallbacks")
        }

        // Hook 3: Suppress charging ripple while bypass charging (charge separation) is active.
        val startRippleMethod = HookHelpers.method(cl, CONTROLLER_CLASS, "startRipple")
            ?: HookHelpers.methodsNamed(cl, CONTROLLER_CLASS, "startRipple")
                .firstOrNull { it.parameterCount == 0 }
        if (startRippleMethod != null) {
            ctx.hook(startRippleMethod).intercept { chain ->
                val context = HookHelpers.getField(chain.thisObject, "context") as? Context
                if (context != null && isChargeSeparationEnabled(context)) {
                    HookLog.d(id, "skip_ripple reason=charge_separation")
                    return@intercept null
                }
                chain.thisObject?.let { applyDynamicRippleColor(it) }
                chain.proceed()
            }
        } else {
            HookLog.w(id, "method_missing target=$CONTROLLER_CLASS#startRipple")
        }

        // Hook 4: Bypass ZTE's 5-arg battery callback interception for WiredChargingRippleController callbacks.
        val handleBatteryMethod = HookHelpers.methodsNamed(cl, BATTERY_ADAPT_CLASS, "handleOnBatteryLevelChanged")
            .firstOrNull { it.parameterCount == 5 }
        if (handleBatteryMethod != null) {
            ctx.hook(handleBatteryMethod).intercept { chain ->
                val cb = if (chain.args.isNotEmpty()) chain.getArg(0) else null
                if (cb != null && cb.javaClass.name.startsWith(RIPPLE_CALLBACK_PREFIX)) {
                    return@intercept false
                }
                chain.proceed()
            }
        } else {
            HookLog.w(id, "method_missing target=$BATTERY_ADAPT_CLASS#handleOnBatteryLevelChanged")
        }

        // Hook 5: Optionally suppress native lockscreen charging power view.
        val shouldShowPowerViewMethod = HookHelpers.method(
            cl,
            CHARGING_FEATURE_CLASS,
            "shouldShowPowerView",
            View::class.java,
            java.lang.Boolean.TYPE,
        ) ?: HookHelpers.methodsNamed(cl, CHARGING_FEATURE_CLASS, "shouldShowPowerView")
            .firstOrNull { it.parameterCount == 2 }
        if (shouldShowPowerViewMethod != null) {
            ctx.hook(shouldShowPowerViewMethod).intercept { chain ->
                if (config.value.hideNativeLockscreenAnim) false else chain.proceed()
            }
        } else {
            HookLog.w(id, "method_missing target=$CHARGING_FEATURE_CLASS#shouldShowPowerView")
        }

        // Hook 6: Optionally suppress native charging magic view.
        val shouldShowMagicViewMethod = HookHelpers.method(cl, CHARGING_FEATURE_CLASS, "shouldShowMagicView")
            ?: HookHelpers.methodsNamed(cl, CHARGING_FEATURE_CLASS, "shouldShowMagicView")
                .firstOrNull { it.parameterCount == 0 }
        if (shouldShowMagicViewMethod != null) {
            ctx.hook(shouldShowMagicViewMethod).intercept { chain ->
                if (config.value.hideNativeLockscreenAnim) false else chain.proceed()
            }
        } else {
            HookLog.w(id, "method_missing target=$CHARGING_FEATURE_CLASS#shouldShowMagicView")
        }

        // Hook 7: Override updateRippleColor() to resolve system accent dynamically instead of #03DAC6.
        val updateRippleColorMethod = HookHelpers.method(cl, CONTROLLER_CLASS, "updateRippleColor")
            ?: HookHelpers.methodsNamed(cl, CONTROLLER_CLASS, "updateRippleColor")
                .firstOrNull { it.parameterCount == 0 }
        if (updateRippleColorMethod != null) {
            ctx.hook(updateRippleColorMethod).intercept { chain ->
                if (chain.thisObject?.let { applyDynamicRippleColor(it) } == true) {
                    return@intercept null
                }
                chain.proceed()
            }
        } else {
            HookLog.w(id, "method_missing target=$CONTROLLER_CLASS#updateRippleColor")
        }
    }

    private fun postMainTask(expectedGen: Int, block: () -> Unit) {
        val msg = Message.obtain(mainHandler) {
            if (mountDisposed || generation.get() != expectedGen) return@obtain
            block()
        }
        msg.obj = HANDLER_TOKEN
        mainHandler.sendMessage(msg)
    }

    private fun isChargeSeparationEnabled(context: Context): Boolean =
        runCatching {
            Settings.Global.getInt(context.contentResolver, CHARGE_SEPARATION_SWITCH, 0) == 1
        }.getOrDefault(false)

    private fun ensureControllerRegisteredAndSynced(cl: ClassLoader) {
        val controller = discoverController(cl) ?: run {
            HookLog.d(id, "controller_not_found_on_mount")
            return
        }

        val isPluggedIn = runCatching {
            val batteryController = HookHelpers.getField(controller, "batteryController")
                ?: return@runCatching null
            findMethod(batteryController.javaClass, "isPluggedIn")?.invoke(batteryController) as? Boolean
        }.onFailure {
            HookLog.w(id, "read_battery_plugged_in_failed", it)
        }.getOrNull()

        if (isPluggedIn != null) {
            HookHelpers.setField(controller, "pluggedIn", isPluggedIn)
        }

        val alreadyRegistered = synchronized(stateLock) {
            registeredControllers.containsKey(controller)
        }

        if (!alreadyRegistered) {
            runCatching {
                val registerMethod = findMethod(controller.javaClass, "registerCallbacks")
                    ?: error("registerCallbacks not found")
                registerMethod.invoke(controller)
                synchronized(stateLock) {
                    registeredControllers[controller] = true
                }
                HookLog.d(id, "controller_callbacks_registered pluggedIn=$isPluggedIn")
            }.onFailure {
                HookLog.w(id, "register_callbacks_failed", it)
            }
        } else {
            HookLog.d(id, "controller_already_registered synced_pluggedIn=$isPluggedIn")
        }

        findMethod(controller.javaClass, "updateRippleColor")?.let { updateMethod ->
            runCatching { updateMethod.invoke(controller) }
                .onFailure { HookLog.w(id, "update_ripple_color_failed", it) }
        }
        applyDynamicRippleColor(controller)
    }

    private fun applyDynamicRippleColor(controller: Any): Boolean = runCatching {
        val context = HookHelpers.getField(controller, "context") as? Context ?: return@runCatching false
        val rippleView = HookHelpers.getField(controller, "rippleView") ?: return@runCatching false
        val isNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val colorRes = if (isNight) {
            android.R.color.system_accent1_100
        } else {
            android.R.color.system_accent1_600
        }
        val accentColor = context.getColor(colorRes)
        val setColorMethod = findMethod(
            rippleView.javaClass,
            "setColor",
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
        ) ?: return@runCatching false
        setColorMethod.invoke(rippleView, accentColor, RIPPLE_DEFAULT_ALPHA)
        true
    }.onFailure {
        HookLog.w(id, "apply_ripple_color_failed", it)
    }.getOrDefault(false)

    private fun discoverController(cl: ClassLoader): Any? =
        discoverViaDagger(cl) ?: discoverViaCommandRegistry(cl)

    private fun discoverViaDagger(cl: ClassLoader): Any? = runCatching {
        val appCls = HookHelpers.clazz(cl, SYSTEMUI_APP_CLASS) ?: return@runCatching null
        val app = findStaticField(appCls, "pThis")?.get(null) ?: return@runCatching null
        val component = HookHelpers.getField(app, "mSysUIComponent") ?: return@runCatching null
        val provider = HookHelpers.getField(component, "wiredChargingRippleControllerProvider")
            ?: return@runCatching null
        val getMethod = findMethod(provider.javaClass, "get") ?: return@runCatching null
        getMethod.invoke(provider)
    }.onFailure {
        HookLog.d(id, "dagger_discovery_failed err=${it.javaClass.simpleName}")
    }.getOrNull()

    private fun discoverViaCommandRegistry(cl: ClassLoader): Any? = runCatching {
        val depCls = HookHelpers.clazz(cl, DEPENDENCY_CLASS) ?: return@runCatching null
        val sDepField = findStaticField(depCls, "sDependency")
        if (sDepField != null && sDepField.get(null) == null) return@runCatching null

        val depGet = HookHelpers.method(cl, DEPENDENCY_CLASS, "get", Class::class.java)
            ?: return@runCatching null
        val cmdQueueCls = HookHelpers.clazz(cl, COMMAND_QUEUE_CLASS) ?: return@runCatching null
        val cmdQueue = depGet.invoke(null, cmdQueueCls) ?: return@runCatching null
        val registry = HookHelpers.getField(cmdQueue, "mRegistry") ?: return@runCatching null
        val commandMap = HookHelpers.getField(registry, "commandMap") as? Map<*, *>
            ?: return@runCatching null
        val entry = commandMap[CHARGING_RIPPLE_COMMAND] ?: return@runCatching null
        val commandFactory = HookHelpers.getField(entry, "commandFactory") ?: return@runCatching null

        val controllerCls = HookHelpers.clazz(cl, CONTROLLER_CLASS)
        val directOwner = HookHelpers.getField(commandFactory, OUTER_THIS_FIELD)
        if (directOwner != null && (controllerCls == null || controllerCls.isInstance(directOwner))) {
            return@runCatching directOwner
        }

        val invokeMethod = findMethod(commandFactory.javaClass, "invoke") ?: return@runCatching null
        val cmd = invokeMethod.invoke(commandFactory) ?: return@runCatching null
        val owner = HookHelpers.getField(cmd, OUTER_THIS_FIELD) ?: return@runCatching null
        if (controllerCls == null || controllerCls.isInstance(owner)) owner else null
    }.onFailure {
        HookLog.d(id, "command_registry_discovery_failed err=${it.javaClass.simpleName}")
    }.getOrNull()

    private fun hideNativeChargingViews(cl: ClassLoader) {
        val chargingFeature = runCatching {
            val featureCls = HookHelpers.clazz(cl, FEATURE_CLASS) ?: return@runCatching null
            val getMethod = findMethod(featureCls, "get", String::class.java) ?: return@runCatching null
            getMethod.invoke(null, CHARGING_VIEW_FEATURE_KEY)
        }.onFailure {
            HookLog.w(id, "resolve_charging_feature_failed", it)
        }.getOrNull() ?: return

        runCatching {
            val chargingShowing = HookHelpers.getField(chargingFeature, "mChargingViewShowing") as? Boolean
            if (chargingShowing == true) {
                findMethod(chargingFeature.javaClass, "hideChargingView")?.invoke(chargingFeature)
            }
        }.onFailure {
            HookLog.w(id, "hide_charging_view_failed", it)
        }

        runCatching {
            val magicShowing = findMethod(chargingFeature.javaClass, "isShowRedmagicKyi")
                ?.invoke(chargingFeature) as? Boolean
            if (magicShowing == true) {
                findMethod(chargingFeature.javaClass, "hideMagicView")?.invoke(chargingFeature)
            }
        }.onFailure {
            HookLog.w(id, "hide_magic_view_failed", it)
        }
    }

    private fun findStaticField(startCls: Class<*>, name: String): Field? {
        var c: Class<*>? = startCls
        while (c != null) {
            try {
                return c.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                c = c.superclass
            } catch (t: Throwable) {
                HookLog.d(id, "static_field_miss cls=${startCls.name} field=$name err=${t.javaClass.simpleName}")
                return null
            }
        }
        return null
    }

    private fun findMethod(startCls: Class<*>, name: String, vararg params: Class<*>): Method? {
        var c: Class<*>? = startCls
        while (c != null) {
            try {
                return c.getDeclaredMethod(name, *params).apply { isAccessible = true }
            } catch (_: NoSuchMethodException) {
                c = c.superclass
            } catch (t: Throwable) {
                HookLog.d(id, "method_miss cls=${startCls.name} method=$name err=${t.javaClass.simpleName}")
                return null
            }
        }
        return null
    }
}
