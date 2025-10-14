package u9521.mioBox.hook.base

import android.annotation.SuppressLint
import android.content.Context
import org.luckypray.dexkit.wrap.DexClass
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import u9521.mioBox.hook.kernel.FeatureContext
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * Resolves serialized DexKit descriptors into reflective JVM objects against candidate class loaders.
 *
 * Uses only DexKit's pure-JVM wrap classes ([DexClass], [DexMethod], [DexField]); never loads
 * native libdexkit.so inside target processes.
 */
object DexResolve {
    fun className(descriptor: String): String? =
        runCatching { DexClass(descriptor).typeName }
            .onFailure { HookLog.e("dex", "class_name_parse_failed descriptor=$descriptor", it) }
            .getOrNull()

    fun clazz(ctx: FeatureContext, descriptor: String): Class<*>? {
        val wrapped = runCatching { DexClass(descriptor) }.getOrElse {
            HookLog.e("dex", "descriptor_invalid kind=class descriptor=$descriptor", it)
            return null
        }
        return resolveWithLoaders(ctx, "class", descriptor) { cl -> wrapped.getInstance(cl) }
    }

    fun method(ctx: FeatureContext, descriptor: String): Method? {
        val wrapped = runCatching { DexMethod(descriptor) }.getOrElse {
            HookLog.e("dex", "descriptor_invalid kind=method descriptor=$descriptor", it)
            return null
        }
        return resolveWithLoaders(ctx, "method", descriptor) { cl -> wrapped.getMethodInstance(cl) }
    }

    fun constructor(ctx: FeatureContext, descriptor: String): Constructor<*>? {
        val wrapped = runCatching { DexMethod(descriptor) }.getOrElse {
            HookLog.e("dex", "descriptor_invalid kind=constructor descriptor=$descriptor", it)
            return null
        }
        return resolveWithLoaders(ctx, "constructor", descriptor) { cl -> wrapped.getConstructorInstance(cl) }
    }

    fun field(ctx: FeatureContext, descriptor: String): Field? {
        val wrapped = runCatching { DexField(descriptor) }.getOrElse {
            HookLog.e("dex", "descriptor_invalid kind=field descriptor=$descriptor", it)
            return null
        }
        return resolveWithLoaders(ctx, "field", descriptor) { cl -> wrapped.getFieldInstance(cl) }
    }

    private inline fun <T> resolveWithLoaders(
        ctx: FeatureContext,
        kind: String,
        descriptor: String,
        resolver: (ClassLoader) -> T,
    ): T? {
        val errs = StringBuilder()
        for (cl in candidateLoaders(ctx)) {
            val hit = runCatching { resolver(cl) }.getOrElse {
                errs.append(cl.javaClass.simpleName).append(':').append(it.javaClass.simpleName).append("; ")
                null
            }
            if (hit != null) {
                HookLog.d("dex", "resolve_ok kind=$kind target=$descriptor loader=${cl.javaClass.simpleName}")
                return hit
            }
        }
        HookLog.e("dex", "resolve_failed kind=$kind target=$descriptor detail=$errs")
        return null
    }

    @SuppressLint("PrivateApi")
    private fun candidateLoaders(ctx: FeatureContext): Set<ClassLoader> {
        val loaders = LinkedHashSet<ClassLoader>()
        loaders.add(ctx.classLoader)
        runCatching {
            val app =
                Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as? Context
            app?.classLoader
        }.getOrNull()?.let { loaders.add(it) }
        runCatching { Thread.currentThread().contextClassLoader }.getOrNull()?.let { loaders.add(it) }
        return loaders
    }
}
