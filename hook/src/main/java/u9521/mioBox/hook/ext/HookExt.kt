package u9521.mioBox.hook.ext

import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedInterface.HookBuilder
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedInterface.Hooker
import u9521.mioBox.hook.base.HookLog
import u9521.mioBox.hook.kernel.Disposer
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.HookTrackable
import java.lang.reflect.Executable
import java.util.concurrent.atomic.AtomicBoolean

/** Hooks [executable] and binds its lifetime to this [FeatureContext] scope. */
fun FeatureContext.hook(executable: Executable): HookBuilder =
    ScopedHookBuilder(module.hook(executable), this, executable)

/** Hooks [executable] with [hooker] and returns an idempotent [Disposer] to unhook early. */
fun FeatureContext.hookMethod(
    executable: Executable,
    priority: Int = XposedInterface.PRIORITY_DEFAULT,
    hooker: Hooker,
): Disposer {
    val handle = module.hook(executable).setPriority(priority).intercept(hooker)
    HookLog.d(
        "hook",
        "hook_registered target=${executable.declaringClass.name}#${executable.name} plugin=$pluginId pkg=$packageName",
    )
    return bindHookHandle(handle)
}

/** Hooks every declared constructor of [clazz] and returns a combined idempotent [Disposer]. */
fun FeatureContext.hookAllConstructors(
    clazz: Class<*>,
    priority: Int = XposedInterface.PRIORITY_DEFAULT,
    hooker: Hooker,
): Disposer {
    val disposers = clazz.declaredConstructors.map { ctor -> hookMethod(ctor, priority, hooker) }
    val disposed = AtomicBoolean(false)
    return Disposer {
        if (!disposed.compareAndSet(false, true)) return@Disposer
        disposers.asReversed().forEach { it.dispose() }
    }
}

/** Hooks every declared method named [methodName] on [clazz] and returns a combined idempotent [Disposer]. */
fun FeatureContext.hookAllMethods(
    clazz: Class<*>,
    methodName: String,
    priority: Int = XposedInterface.PRIORITY_DEFAULT,
    hooker: Hooker,
): Disposer {
    val disposers = clazz.declaredMethods
        .filter { it.name == methodName }
        .map { method -> hookMethod(method, priority, hooker) }
    val disposed = AtomicBoolean(false)
    return Disposer {
        if (!disposed.compareAndSet(false, true)) return@Disposer
        disposers.asReversed().forEach { it.dispose() }
    }
}

private fun FeatureContext.bindHookHandle(handle: HookHandle): Disposer =
    (this as? HookTrackable)?.trackHook(handle) ?: onDispose { handle.unhook() }

private class ScopedHookBuilder(
    private val delegate: HookBuilder,
    private val ctx: FeatureContext,
    private val executable: Executable,
) : HookBuilder {
    override fun setPriority(priority: Int): HookBuilder = apply { delegate.setPriority(priority) }
    override fun setExceptionMode(mode: ExceptionMode): HookBuilder = apply { delegate.setExceptionMode(mode) }
    override fun setId(id: String?): HookBuilder = apply { delegate.setId(id) }
    override fun intercept(hooker: Hooker): HookHandle =
        delegate.intercept(hooker).also { handle ->
            ctx.bindHookHandle(handle)
            HookLog.d(
                "hook",
                "hook_registered target=${executable.declaringClass.name}#${executable.name} plugin=${ctx.pluginId} pkg=${ctx.packageName}",
            )
        }
}
