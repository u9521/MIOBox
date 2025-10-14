package u9521.mioBox.hook.components.android

import android.content.Intent
import u9521.mioBox.hook.base.Deopt
import u9521.mioBox.hook.base.HookHelpers
import u9521.mioBox.hook.ext.hook
import u9521.mioBox.hook.kernel.FeatureContext

private const val RESOLVE_INTENT_HELPER = "com.android.server.pm.ResolveIntentHelper"

/**
 * Gates `ResolveIntentHelper#isCtsTesting` to `true` via [bypassCts] while [shouldBypass] holds
 * during `chooseBestActivity`, bypassing OEM intent hijacking only for matching intents.
 */
internal fun installResolveIntentCtsGate(
    ctx: FeatureContext,
    bypassCts: ThreadLocal<Boolean>,
    shouldBypass: (intent: Intent?, resolvedType: String?) -> Boolean,
) {
    val cl = ctx.classLoader
    val chooseBestActivity = HookHelpers.methodsNamed(cl, RESOLVE_INTENT_HELPER, "chooseBestActivity")
        .firstOrNull { m ->
            val params = m.parameterTypes
            params.size >= 3 && params[1] == Intent::class.java && params[2] == String::class.java
        } ?: return
    val isCtsTesting = HookHelpers.method(cl, RESOLVE_INTENT_HELPER, "isCtsTesting") ?: return

    Deopt.methods(ctx.module, cl, RESOLVE_INTENT_HELPER, "chooseBestActivity", "resolveIntentInternal")
    Deopt.methods(ctx.module, cl, "com.android.server.pm.PackageManagerInternalBase", "resolveIntentExported")
    Deopt.methods(ctx.module, cl, "com.android.server.pm.IPackageManagerBase", "resolveIntent")

    ctx.hook(chooseBestActivity).intercept { chain ->
        val intent = chain.args.getOrNull(1) as? Intent
        val resolvedType = chain.args.getOrNull(2) as? String
        if (shouldBypass(intent, resolvedType)) {
            bypassCts.set(true)
            try {
                return@intercept chain.proceed()
            } finally {
                bypassCts.remove()
            }
        }
        chain.proceed()
    }
    ctx.hook(isCtsTesting).intercept { chain ->
        if (bypassCts.get() == true) true else chain.proceed()
    }
}
