package u9521.mioBox.hook.components.android

import android.hardware.display.DisplayManager
import android.os.Build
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

/** system_server side of DisableFlagSecure. */
object DisableFlagSecure : FeaturePlugin<ConfigSnapshot> {
    override val id: String = "DisableFlagSecure"
    override val configSpec: ConfigSpec<ConfigSnapshot> = KeyedConfigSpec(Keys.Android.disableFlagSecure)

    override fun isEnabled(config: ConfigSnapshot): Boolean = config[Keys.Android.disableFlagSecure]

    override fun apply(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>) {
        val cl = ctx.classLoader
        deoptSystemServer(ctx, cl)
        if (Build.VERSION.SDK_INT >= 35) hookWindowManagerService(ctx, config, cl)
        if (Build.VERSION.SDK_INT >= 34) hookActivityTaskManagerService(ctx, config, cl)
        hookScreenCapture(ctx, config, cl)
        hookDisplayControl(ctx, config, cl)
        hookVirtualDisplayAdapter(ctx, config, cl)
        hookScreenshotHardwareBuffer(ctx, config, cl)
        hookWindowState(ctx, config, cl)
    }

    private fun enabled(config: ReadOnlySignal<ConfigSnapshot>) = config.value[Keys.Android.disableFlagSecure]

    private fun stackHas(vararg names: String): Boolean {
        val wanted = names.toSet()
        return Throwable().stackTrace.any { it.methodName in wanted }
    }

    private fun deoptSystemServer(ctx: FeatureContext, cl: ClassLoader) {
        Deopt.method(ctx.module, cl, "com.android.server.wm.WindowStateAnimator", "createSurfaceLocked")
        Deopt.method(ctx.module, cl, "com.android.server.wm.WindowManagerService", "relayoutWindow")
        Deopt.method(ctx.module, cl, $$"android.view.SurfaceControl$Transaction", "setSkipScreenshot")
        Deopt.method(ctx.module, cl, "android.view.SurfaceControl", $$$"-$$Nest$smnativeSetFlags")
        for (i in 0 until 20) {
            runCatching {
                val c = Class.forName(
                    $$$"com.android.server.wm.RootWindowContainer$$ExternalSyntheticLambda$$$i",
                    false,
                    cl,
                )
                if (java.util.function.BiConsumer::class.java.isAssignableFrom(c)) Deopt.method(
                    ctx.module,
                    cl,
                    c.name,
                    "accept",
                )
            }
            runCatching {
                val c = Class.forName($$"com.android.server.wm.DisplayContent$$$i", false, cl)
                if (java.util.function.BiPredicate::class.java.isAssignableFrom(c)) Deopt.method(
                    ctx.module,
                    cl,
                    c.name,
                    "test",
                )
            }
        }
    }

    private fun hookWindowState(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>, cl: ClassLoader) {
        val m = HookHelpers.method(cl, "com.android.server.wm.WindowState", "isSecureLocked") ?: return
        ctx.hook(m).intercept { chain ->
            if (!enabled(config)) return@intercept chain.proceed()
            if (stackHas("setInitialSurfaceControlProperties", "createSurfaceLocked")) return@intercept chain.proceed()
            false
        }
    }

    private fun hookScreenCapture(ctx: FeatureContext, config: ReadOnlySignal<ConfigSnapshot>, cl: ClassLoader) {
        val u = Build.VERSION.SDK_INT >= 34
        val scCls =
            HookHelpers.clazz(cl, if (u) "android.window.ScreenCapture" else "android.view.SurfaceControl") ?: return
        val capArgs = HookHelpers.clazz(
            cl,
            if (u) $$"android.window.ScreenCapture$CaptureArgs" else $$"android.view.SurfaceControl$CaptureArgs",
        ) ?: return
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
        val u = Build.VERSION.SDK_INT >= 34
        val v = Build.VERSION.SDK_INT >= 35
        val dcCls =
            HookHelpers.clazz(cl, if (u) "com.android.server.display.DisplayControl" else "android.view.SurfaceControl")
                ?: return
        val m = HookHelpers.method(
            cl,
            dcCls.name,
            if (v) "createVirtualDisplay" else "createDisplay",
            String::class.java,
            java.lang.Boolean.TYPE,
        ) ?: return
        ctx.hook(m).intercept { chain ->
            if (enabled(config)) {
                if (!u && stackHas("createVirtualDisplayLocked")) return@intercept chain.proceed()
                return@intercept chain.proceed(arrayOf(chain.getArg(0), true))
            }
            chain.proceed()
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
        val name =
            if (Build.VERSION.SDK_INT >= 34) $$"android.window.ScreenCapture$ScreenshotHardwareBuffer" else $$"android.view.SurfaceControl$ScreenshotHardwareBuffer"
        val m = HookHelpers.method(cl, name, "containsSecureLayers") ?: return
        ctx.hook(m).intercept { chain -> if (enabled(config)) false else chain.proceed() }
    }
}
