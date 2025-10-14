package u9521.mioBox.hook.ext

import u9521.mioBox.config.deobfuscation.QueryResult
import u9521.mioBox.config.deobfuscation.QueryStatus
import u9521.mioBox.hook.base.DexResolve
import u9521.mioBox.hook.kernel.DexTableHolder
import u9521.mioBox.hook.kernel.FeatureContext
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method

/** True when [queryId] resolved successfully in the package deobfuscation table. */
fun FeatureContext.queryOk(queryId: String): Boolean =
    (this as? DexTableHolder)?.dexTable?.query(queryId)?.status == QueryStatus.Ok

/** Returns the successful [QueryResult] for [queryId], or null when missing / failed. */
fun FeatureContext.query(queryId: String): QueryResult? =
    (this as? DexTableHolder)?.dexTable?.query(queryId)?.takeIf { it.status == QueryStatus.Ok }

/** Returns the first FQCN of [queryId] without loading the class, or null. */
fun FeatureContext.resolveClassName(queryId: String): String? =
    query(queryId)?.descriptors?.firstOrNull()?.let { DexResolve.className(it) }

/** Returns all FQCNs of [queryId] without loading the classes. */
fun FeatureContext.resolveClassNames(queryId: String): List<String> =
    query(queryId)?.descriptors?.mapNotNull { DexResolve.className(it) }.orEmpty()

/** Resolves the first class descriptor of [queryId] in the target classloader, or null. */
fun FeatureContext.resolveClass(queryId: String): Class<*>? =
    query(queryId)?.descriptors?.firstOrNull()?.let { DexResolve.clazz(this, it) }

/** Resolves all class descriptors of [queryId] in the target classloader. */
fun FeatureContext.resolveClasses(queryId: String): List<Class<*>> =
    query(queryId)?.descriptors?.mapNotNull { DexResolve.clazz(this, it) }.orEmpty()

/** Resolves the first method descriptor of [queryId] to a reflective [Method], or null. */
fun FeatureContext.resolveMethod(queryId: String): Method? =
    query(queryId)?.descriptors?.firstOrNull()?.let { DexResolve.method(this, it) }

/** Resolves all method descriptors of [queryId] to reflective [Method] instances. */
fun FeatureContext.resolveMethods(queryId: String): List<Method> =
    query(queryId)?.descriptors?.mapNotNull { DexResolve.method(this, it) }.orEmpty()

/** Resolves the first constructor descriptor of [queryId] to a reflective [Constructor], or null. */
fun FeatureContext.resolveConstructor(queryId: String): Constructor<*>? =
    query(queryId)?.descriptors?.firstOrNull()?.let { DexResolve.constructor(this, it) }

/** Resolves the first field descriptor of [queryId] to a reflective [Field], or null. */
fun FeatureContext.resolveField(queryId: String): Field? =
    query(queryId)?.descriptors?.firstOrNull()?.let { DexResolve.field(this, it) }

/** Resolves all field descriptors of [queryId] to reflective [Field] instances. */
fun FeatureContext.resolveFields(queryId: String): List<Field> =
    query(queryId)?.descriptors?.mapNotNull { DexResolve.field(this, it) }.orEmpty()
