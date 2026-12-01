package u9521.mioBox.hook.ext

import u9521.mioBox.config.deobfuscation.QueryResult
import u9521.mioBox.config.deobfuscation.QueryStatus
import u9521.mioBox.hook.base.DexResolve
import u9521.mioBox.hook.dex.ClassListQuery
import u9521.mioBox.hook.dex.ClassQuery
import u9521.mioBox.hook.dex.DexQuery
import u9521.mioBox.hook.dex.FieldListQuery
import u9521.mioBox.hook.dex.FieldQuery
import u9521.mioBox.hook.dex.MethodListQuery
import u9521.mioBox.hook.dex.MethodQuery
import u9521.mioBox.hook.kernel.DexTableHolder
import u9521.mioBox.hook.kernel.FeatureContext
import java.lang.reflect.Field
import java.lang.reflect.Method

/** True when [query] resolved successfully in the package deobfuscation table. */
fun FeatureContext.queryOk(query: DexQuery<*>): Boolean =
    (this as? DexTableHolder)?.dexTable?.query(query.id)?.status == QueryStatus.Ok

/** Returns the successful [QueryResult] for [query], or null when missing / failed. */
fun FeatureContext.query(query: DexQuery<*>): QueryResult? =
    (this as? DexTableHolder)?.dexTable?.query(query.id)?.takeIf { it.status == QueryStatus.Ok }

/** Returns the first FQCN of [query] without loading the class, or null. */
fun FeatureContext.resolveClassName(query: DexQuery<*>): String? =
    query(query)?.descriptors?.firstOrNull()?.let { DexResolve.className(it) }

/** Returns all FQCNs of [query] without loading the classes. */
fun FeatureContext.resolveClassNames(query: DexQuery<*>): List<String> =
    query(query)?.descriptors?.mapNotNull { DexResolve.className(it) }.orEmpty()

/** Resolves the class descriptor of [query] in the target classloader, or null. */
fun FeatureContext.resolve(query: ClassQuery): Class<*>? =
    query(query)?.descriptors?.firstOrNull()?.let { DexResolve.clazz(this, it) }

/** Resolves all class descriptors of [query] in the target classloader. */
fun FeatureContext.resolve(query: ClassListQuery): List<Class<*>> =
    query(query)?.descriptors?.mapNotNull { DexResolve.clazz(this, it) }.orEmpty()

/** Resolves the method descriptor of [query] to a reflective [Method], or null. */
fun FeatureContext.resolve(query: MethodQuery): Method? =
    query(query)?.descriptors?.firstOrNull()?.let { DexResolve.method(this, it) }

/** Resolves all method descriptors of [query] to reflective [Method] instances. */
fun FeatureContext.resolve(query: MethodListQuery): List<Method> =
    query(query)?.descriptors?.mapNotNull { DexResolve.method(this, it) }.orEmpty()

/** Resolves the field descriptor of [query] to a reflective [Field], or null. */
fun FeatureContext.resolve(query: FieldQuery): Field? =
    query(query)?.descriptors?.firstOrNull()?.let { DexResolve.field(this, it) }

/** Resolves all field descriptors of [query] to reflective [Field] instances. */
fun FeatureContext.resolve(query: FieldListQuery): List<Field> =
    query(query)?.descriptors?.mapNotNull { DexResolve.field(this, it) }.orEmpty()
