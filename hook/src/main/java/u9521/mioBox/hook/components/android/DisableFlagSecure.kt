package u9521.mioBox.hook.components.android

import android.annotation.SuppressLint
import android.hardware.display.DisplayManager
import u9521.mioBox.config.model.Keys
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.ConfigSnapshot
import u9521.mioBox.hook.kernel.ConfigSpec
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.KeyedConfigSpec
import u9521.mioBox.hook.kernel.ReadOnlySignal
import java.util.function.BiConsumer
import java.util.function.BiPredicate
import java.util.function.Consumer
import java.util.function.Predicate

/** system_server side of DisableFlagSecure for Android 16. */
object DisableFlagSecure : FeaturePlugin<ConfigSnapshot> {
    private val WINDOW_STATE_ALLOWLIST = setOf("setInitialSurfaceControlProperties", "createSurfaceLocked")

    override val id: String = "DisableFlagSecure"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Android.disableFlagSecure)

    private val stackWalker: StackWalker by lazy { createStackWalker() }

    @SuppressLint("NewApi")
    private fun createStackWalker(): StackWalker =
        StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE)

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Android.disableFlagSecure]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val cl = ctx.classLoader
        deoptSystemServer(ctx, cl)
        hookWindowManagerService(ctx, config, cl)
        hookActivityTaskManagerService(ctx, config, cl)
        hookScreenCapture(ctx, config, cl)
        hookDisplayControl(ctx, config, cl)
        hookVirtualDisplayAdapter(ctx, config, cl)
        hookScreenshotHardwareBuffer(ctx, config, cl)
        hookWindowState(ctx, config, cl)
    }

    private fun enabled(config: ReadOnlySignal<ConfigSnapshot>) = config.value[Keys.Android.disableFlagSecure]

    @SuppressLint("NewApi")
    private fun hasWindowStateCaller(systemServerCl: ClassLoader): Boolean =
        stackWalker.walk { frames ->
            frames.anyMatch { frame ->
                frame.declaringClass?.classLoader === systemServerCl && frame.methodName in WINDOW_STATE_ALLOWLIST
            }
        }

    private fun deoptSystemServer(ctx: FeatureContext, cl: ClassLoader) {
        Deopt.method(ctx.module, cl, "com.android.server.wm.WindowStateAnimator", "createSurfaceLocked")
        Deopt.methods(ctx.module, cl, "com.android.server.wm.WindowManagerService", "relayoutWindow", "isSecureLocked")
        Deopt.method(ctx.module, cl, $$"android.view.SurfaceControl$Transaction", "setSkipScreenshot")
        Deopt.method(ctx.module, cl, "android.view.SurfaceControl", $$$"-$$Nest$smnativeSetFlags")
        Deopt.method(ctx.module, cl, "com.android.server.wm.RootWindowContainer", "refreshSecureSurfaceState")
        Deopt.method(ctx.module, cl, "com.android.server.wm.DisplayContent", "hasSecureWindowOnScreen")
        Deopt.method(ctx.module, cl, "com.android.server.wm.ActivityRecord", "shouldUseAppThemeSnapshot")

        val toBooleanFnCls = HookHelpers.clazz(cl, "com.android.internal.util.ToBooleanFunction")
        for (i in 0 until 100) {
            runCatching {
                val c = Class.forName(
                    $$$"com.android.server.wm.RootWindowContainer$$ExternalSyntheticLambda$$$i",
                    false,
                    cl,
                )
                if (Consumer::class.java.isAssignableFrom(c) || BiConsumer::class.java.isAssignableFrom(c)) {
                    Deopt.method(ctx.module, cl, c.name, "accept")
                }
            }
            runCatching {
                val c = Class.forName(
                    $$$"com.android.server.wm.DisplayContent$$ExternalSyntheticLambda$$$i",
                    false,
                    cl,
                )
                if (Predicate::class.java.isAssignableFrom(c) || BiPredicate::class.java.isAssignableFrom(c)) {
                    Deopt.method(ctx.module, cl, c.name, "test")
                }
            }
            runCatching {
                val c = Class.forName($$"com.android.server.wm.DisplayContent$$$i", false, cl)
                if (Predicate::class.java.isAssignableFrom(c) || BiPredicate::class.java.isAssignableFrom(c)) {
                    Deopt.method(ctx.module, cl, c.name, "test")
                }
            }
            if (toBooleanFnCls != null) {
                runCatching {
                    val c = Class.forName(
                        $$$"com.android.server.wm.ActivityRecord$$ExternalSyntheticLambda$$$i",
                        false,
                        cl,
                    )
                    if (toBooleanFnCls.isAssignableFrom(c)) {
                        Deopt.method(ctx.module, cl, c.name, "apply")
                    }
                }
            }
        }
    }

    private fun hookWindowState(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>, cl: ClassLoader) {
        val m = HookHelpers.method(cl, "com.android.server.wm.WindowState", "isSecureLocked") ?: return
        ctx.hook(m).intercept { chain ->
            if (!enabled(config)) return@intercept chain.proceed()
            if (hasWindowStateCaller(cl)) return@intercept chain.proceed()
            false
        }
    }

    private fun hookScreenCapture(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>, cl: ClassLoader) {
        val scCls = HookHelpers.clazz(cl, "android.window.ScreenCapture") ?: return
        val capArgs = HookHelpers.clazz(cl, $$"android.window.ScreenCapture$CaptureArgs") ?: return
        val fCapture =
            runCatching { capArgs.getDeclaredField("mCaptureSecureLayers").apply { isAccessible = true } }.getOrNull()
        val fAllow =
            runCatching { capArgs.getDeclaredField("mAllowProtected").apply { isAccessible = true } }.getOrNull()
        scCls.declaredMethods.filter { it.name == "nativeCaptureDisplay" || it.name == "nativeCaptureLayers" }
            .forEach { m ->
                ctx.hook(m).intercept { chain ->
                    if (enabled(config)) {
                        val a = chain.getArg(0)
                        runCatching { fCapture?.set(a, true); fAllow?.set(a, true) }
                    }
                    chain.proceed()
                }
            }
    }

    private fun hookDisplayControl(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>, cl: ClassLoader) {
        val dcCls = HookHelpers.clazz(cl, "com.android.server.display.DisplayControl") ?: return
        val methods = HookHelpers.methodsNamed(cl, dcCls.name, "createVirtualDisplay")
        if (methods.isEmpty()) return
        methods.forEach { m ->
            ctx.hook(m).intercept { chain ->
                if (!enabled(config)) return@intercept chain.proceed()
                val args = chain.args.toTypedArray()
                if (args.size >= 2) args[1] = true
                chain.proceed(args)
            }
        }
    }

    private fun hookVirtualDisplayAdapter(
        ctx: FeatureContext,
        config: ReadOnlySignal<ConfigSnapshot>,
        cl: ClassLoader,
    ) {
        val cls = HookHelpers.clazz(cl, "com.android.server.display.VirtualDisplayAdapter") ?: return
        val secureFlag = runCatching {
            DisplayManager::class.java.getDeclaredField("VIRTUAL_DISPLAY_FLAG_SECURE").apply { isAccessible = true }
                .getInt(null)
        }.getOrDefault(0x80)
        cls.declaredMethods.filter { it.name == "createVirtualDisplayLocked" }.forEach { m ->
            ctx.hook(m).intercept { chain ->
                if (!enabled(config)) return@intercept chain.proceed()
                val caller = chain.getArg(2) as? Int ?: return@intercept chain.proceed()
                if (caller >= 10000 && chain.getArg(1) == null) return@intercept chain.proceed()
                val args = chain.args.toMutableList()
                for (i in 3 until args.size) {
                    val a = args[i]
                    if (a is Int) {
                        args[i] = a or secureFlag
                        return@intercept chain.proceed(args.toTypedArray())
                    }
                }
                chain.proceed()
            }
        }
    }

    private fun hookActivityTaskManagerService(
        ctx: FeatureContext,
        config: ReadOnlySignal<ConfigSnapshot>,
        cl: ClassLoader,
    ) {
        val ibinder = HookHelpers.clazz(cl, "android.os.IBinder") ?: return
        val observer = HookHelpers.clazz(cl, "android.app.IScreenCaptureObserver") ?: return
        val m = HookHelpers.method(
            cl,
            "com.android.server.wm.ActivityTaskManagerService",
            "registerScreenCaptureObserver",
            ibinder,
            observer,
        ) ?: return
        ctx.hook(m).intercept { chain -> if (enabled(config)) null else chain.proceed() }
    }

    private fun hookWindowManagerService(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>, cl: ClassLoader) {
        val cb = HookHelpers.clazz(cl, "android.window.IScreenRecordingCallback") ?: return
        val m =
            HookHelpers.method(cl, "com.android.server.wm.WindowManagerService", "registerScreenRecordingCallback", cb)
                ?: return
        ctx.hook(m).intercept { chain -> if (enabled(config)) false else chain.proceed() }
    }

    private fun hookScreenshotHardwareBuffer(
        ctx: FeatureContext,
        config: ReadOnlySignal<ConfigSnapshot>,
        cl: ClassLoader,
    ) {
        val m = HookHelpers.method(cl, $$"android.window.ScreenCapture$ScreenshotHardwareBuffer", "containsSecureLayers")
            ?: return
        ctx.hook(m).intercept { chain -> if (enabled(config)) false else chain.proceed() }
    }
}
