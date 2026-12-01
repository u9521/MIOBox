package u9521.mioBox.hook.kernel

import io.github.libxposed.api.XposedInterface
import u9521.mioBox.hook.dex.DexQuery

/** Idempotent cleanup handle; repeated calls have no effect after the first. */
fun interface Disposer {
    fun dispose()
}

/** How a feature plugin handles runtime configuration changes after process start. */
enum class ReloadPolicy {
    /** Default: can be hot-unmounted, hot-mounted, or reconfigured while the host runs. */
    HOT,

    /** Changes during runtime are not applied live; the plugin is marked pending host restart. */
    RESTART_HOST,
}

/** Per-plugin execution context exposed by the hook kernel. */
interface FeatureContext {
    val pluginId: String
    val packageName: String
    val classLoader: ClassLoader

    /** Environment Xposed interface needed by Deopt / HookExt / HookLog. */
    val module: XposedInterface

    /** Registers a cleanup action on the plugin's LIFO scope and returns an idempotent handle. */
    fun onDispose(action: () -> Unit): Disposer
}

/** Declarative feature unit managed by [FeatureRuntime]. */
interface FeaturePlugin<C : Any> {
    val id: String
    val reloadPolicy: ReloadPolicy get() = ReloadPolicy.HOT
    val configSpec: ConfigSpec<C>

    /** Deobfuscation queries subscribed by this plugin; updates trigger runtime reconciliation. */
    val dexQueries: Set<DexQuery<*>> get() = emptySet()
    fun isEnabled(config: C): Boolean
    fun apply(ctx: FeatureContext, config: ReadOnlySignal<C>)
}

/** Per-process lifecycle manager for [FeaturePlugin] instances. */
interface FeatureRuntime {
    fun register(vararg plugins: FeaturePlugin<*>)

    /** Called by onPackageReady / onSystemServerStarting. */
    fun boot(
        packageName: String,
        classLoader: ClassLoader,
        dataSource: ConfigDataSource,
        dexTableSource: DexTableDataSource = EmptyDexTableDataSource,
    )

    /** Returns plugin IDs whose config or subscribed resources changed at runtime and require a host restart. */
    fun getPendingRestartPluginIds(): Set<String>
}
