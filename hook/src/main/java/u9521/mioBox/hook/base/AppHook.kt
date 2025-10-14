package u9521.mioBox.hook.base

import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.HookHandle
import u9521.mioBox.config.deobfuscation.DexTable
import u9521.mioBox.hook.kernel.DexTableHolder
import u9521.mioBox.hook.kernel.Disposer
import u9521.mioBox.hook.kernel.EffectScope
import u9521.mioBox.hook.kernel.FeatureContext
import u9521.mioBox.hook.kernel.FeaturePlugin
import u9521.mioBox.hook.kernel.HookTrackable

/**
 * Process / per-plugin execution context implementing [FeatureContext], backed by an
 * [EffectScope] for idempotent LIFO cleanup.
 */
class HookContext(
    override val module: XposedInterface,
    override val classLoader: ClassLoader,
    override val packageName: String,
    /** Precomputed deobfuscation table for this package, or null when unavailable. */
    override val dexTable: DexTable? = null,
    override val pluginId: String = packageName,
) : FeatureContext, HookTrackable, DexTableHolder {
    private val scope = EffectScope(pluginId, packageName)

    internal val hookCount: Int
        get() = scope.hookCount

    internal val effectCount: Int
        get() = scope.effectCount

    /** Creates an empty child scope sharing the process-level dependencies. */
    fun child(pluginId: String = this.pluginId, dexTable: DexTable? = this.dexTable): HookContext =
        HookContext(module, classLoader, packageName, dexTable, pluginId)

    override fun onDispose(action: () -> Unit): Disposer = scope.onDispose(action)

    override fun trackHook(handle: HookHandle): Disposer = scope.onHookDispose { handle.unhook() }

    /** Runs all registered effects in reverse order; safe to call multiple times. */
    fun dispose() = scope.dispose()
}

/** One target-process host that manages its declarative [plugins]. */
interface AppHook {
    val packages: List<String>

    /**
     * Allowed process names for mounting; non-empty allows non-first packages in those shared
     * processes, whereas empty restricts mounting to `isFirstPackage`.
     */
    val processes: List<String> get() = emptyList()

    val plugins: List<FeaturePlugin<*>>
}
