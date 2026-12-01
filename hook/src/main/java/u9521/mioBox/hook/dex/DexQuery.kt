package u9521.mioBox.hook.dex

import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.MethodData
import u9521.mioBox.config.deobfuscation.QueryKind
import u9521.mioBox.config.deobfuscation.QueryResult
import u9521.mioBox.config.deobfuscation.QueryStatus
import u9521.mioBox.config.model.PrefKey
import java.lang.reflect.Field
import java.lang.reflect.Method
import kotlin.properties.PropertyDelegateProvider
import kotlin.properties.ReadOnlyProperty

/** Internal marker for contract violations that must fail fast rather than be treated as ROM scan errors. */
internal class DexQueryContractException(message: String) : IllegalStateException(message)

/** Internal control-flow exception raised when [DexScanContext.dep] encounters a failed dependency. */
internal class DexDependencyShortCircuitException(
    val status: QueryStatus,
) : RuntimeException(null, null, false, false)

/** Typed scan outcome produced by a [DexNode]. */
sealed class DexScanOutcome<out R : Any> {
    data class Ok<out R : Any>(val value: R) : DexScanOutcome<R>()

    data class Failed(
        val status: QueryStatus,
        val cause: Throwable? = null,
    ) : DexScanOutcome<Nothing>() {
        init {
            if (status == QueryStatus.Ok) {
                throw DexQueryContractException("DexScanOutcome.Failed cannot use QueryStatus.Ok")
            }
        }
    }

    companion object {
        fun <R : Any> ofSingle(matches: List<R>): DexScanOutcome<R> = when (matches.size) {
            0 -> Failed(QueryStatus.NotFound)
            1 -> Ok(matches[0])
            else -> Failed(QueryStatus.Ambiguous)
        }

        fun <R : Any> ofNullable(match: R?): DexScanOutcome<R> =
            if (match == null) Failed(QueryStatus.NotFound) else Ok(match)

        fun <R : Any> ofList(matches: List<R>): DexScanOutcome<List<R>> =
            if (matches.isEmpty()) Failed(QueryStatus.NotFound) else Ok(matches)
    }
}

/** Scoped DAG execution context passed to [DexNode.scan]. */
class DexScanContext internal constructor(
    private val ownerId: String,
    private val declaredDeps: Set<DexNode<*>>,
    private val completed: Map<DexNode<*>, DexScanOutcome<*>>,
) {
    @Suppress("PropertyName")
    val EQ: StringMatchType = StringMatchType.Equals

    fun <R : Any> depOutcome(node: DexNode<R>): DexScanOutcome<R> {
        if (node !in declaredDeps) {
            throw DexQueryContractException("Query '$ownerId' accessed undeclared dependency '${node.id}'")
        }
        val outcome = completed[node]
            ?: throw DexQueryContractException("Dependency '${node.id}' has not completed before '$ownerId'")
        @Suppress("UNCHECKED_CAST")
        return outcome as DexScanOutcome<R>
    }

    fun <R : Any> dep(node: DexNode<R>): R = when (val outcome = depOutcome(node)) {
        is DexScanOutcome.Ok -> outcome.value
        is DexScanOutcome.Failed -> throw DexDependencyShortCircuitException(outcome.status)
    }
}

/** Node in a scope's DexKit scan DAG. */
sealed interface DexNode<out R : Any> {
    val id: String
    val deps: Set<DexNode<*>>
    val scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<R>
}

/** Transient intermediate DAG node never persisted into [u9521.mioBox.config.deobfuscation.DexTable]. */
sealed class DexAnchor<out R : Any> : DexNode<R> {
    override fun toString(): String = id
}

class ClassAnchor(
    override val id: String,
    override val deps: Set<DexNode<*>> = emptySet(),
    override val scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<ClassData>,
) : DexAnchor<ClassData>()

class MethodAnchor(
    override val id: String,
    override val deps: Set<DexNode<*>> = emptySet(),
    override val scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<MethodData>,
) : DexAnchor<MethodData>()

class FieldAnchor(
    override val id: String,
    override val deps: Set<DexNode<*>> = emptySet(),
    override val scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<FieldData>,
) : DexAnchor<FieldData>()

class ClassListAnchor(
    override val id: String,
    override val deps: Set<DexNode<*>> = emptySet(),
    override val scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<List<ClassData>>,
) : DexAnchor<List<ClassData>>()

class MethodListAnchor(
    override val id: String,
    override val deps: Set<DexNode<*>> = emptySet(),
    override val scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<List<MethodData>>,
) : DexAnchor<List<MethodData>>()

class FieldListAnchor(
    override val id: String,
    override val deps: Set<DexNode<*>> = emptySet(),
    override val scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<List<FieldData>>,
) : DexAnchor<List<FieldData>>()

/** Strongly-typed persisted deobfuscation query handle carrying its wire [id], [kind], and dependent [features]. */
sealed class DexQuery<T : Any> {
    abstract val id: String
    abstract val kind: QueryKind
    abstract val features: Set<PrefKey<*>>

    internal abstract fun asNode(): DexNode<*>
    internal abstract fun serializeOutcome(outcome: DexScanOutcome<*>): QueryResult

    override fun toString(): String = id
}

class ClassQuery(
    override val id: String,
    override val features: Set<PrefKey<*>>,
    override val deps: Set<DexNode<*>> = emptySet(),
    override val scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<ClassData>,
) : DexQuery<Class<*>>(), DexNode<ClassData> {
    override val kind: QueryKind = QueryKind.Class
    override fun asNode(): DexNode<*> = this
    override fun serializeOutcome(outcome: DexScanOutcome<*>): QueryResult =
        serializeSingle<ClassData>(id, kind, outcome) { it.toDexClass().serialize() }
}

class MethodQuery(
    override val id: String,
    override val features: Set<PrefKey<*>>,
    override val deps: Set<DexNode<*>> = emptySet(),
    override val scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<MethodData>,
) : DexQuery<Method>(), DexNode<MethodData> {
    override val kind: QueryKind = QueryKind.Method
    override fun asNode(): DexNode<*> = this
    override fun serializeOutcome(outcome: DexScanOutcome<*>): QueryResult =
        serializeSingle<MethodData>(id, kind, outcome) { it.toDexMethod().serialize() }
}

class FieldQuery(
    override val id: String,
    override val features: Set<PrefKey<*>>,
    override val deps: Set<DexNode<*>> = emptySet(),
    override val scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<FieldData>,
) : DexQuery<Field>(), DexNode<FieldData> {
    override val kind: QueryKind = QueryKind.Field
    override fun asNode(): DexNode<*> = this
    override fun serializeOutcome(outcome: DexScanOutcome<*>): QueryResult =
        serializeSingle<FieldData>(id, kind, outcome) { it.toDexField().serialize() }
}

class ClassListQuery(
    override val id: String,
    override val features: Set<PrefKey<*>>,
    override val deps: Set<DexNode<*>> = emptySet(),
    override val scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<List<ClassData>>,
) : DexQuery<List<Class<*>>>(), DexNode<List<ClassData>> {
    override val kind: QueryKind = QueryKind.ClassList
    override fun asNode(): DexNode<*> = this
    override fun serializeOutcome(outcome: DexScanOutcome<*>): QueryResult =
        serializeList<ClassData>(id, kind, outcome) { it.toDexClass().serialize() }
}

class MethodListQuery(
    override val id: String,
    override val features: Set<PrefKey<*>>,
    override val deps: Set<DexNode<*>> = emptySet(),
    override val scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<List<MethodData>>,
) : DexQuery<List<Method>>(), DexNode<List<MethodData>> {
    override val kind: QueryKind = QueryKind.MethodList
    override fun asNode(): DexNode<*> = this
    override fun serializeOutcome(outcome: DexScanOutcome<*>): QueryResult =
        serializeList<MethodData>(id, kind, outcome) { it.toDexMethod().serialize() }
}

class FieldListQuery(
    override val id: String,
    override val features: Set<PrefKey<*>>,
    override val deps: Set<DexNode<*>> = emptySet(),
    override val scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<List<FieldData>>,
) : DexQuery<List<Field>>(), DexNode<List<FieldData>> {
    override val kind: QueryKind = QueryKind.FieldList
    override fun asNode(): DexNode<*> = this
    override fun serializeOutcome(outcome: DexScanOutcome<*>): QueryResult =
        serializeList<FieldData>(id, kind, outcome) { it.toDexField().serialize() }
}

// ---------------------------------------------------------------------------
// Persisted DexQuery property delegates (default list-returning)
// ---------------------------------------------------------------------------

fun classQuery(
    features: Set<PrefKey<*>>,
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> List<ClassData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, ClassQuery>> =
    nodeDelegate(customId) { id ->
        ClassQuery(id, features.toSet(), deps.toDepSet()) { DexScanOutcome.ofSingle(scan(it)) }
    }

fun methodQuery(
    features: Set<PrefKey<*>>,
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> List<MethodData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, MethodQuery>> =
    nodeDelegate(customId) { id ->
        MethodQuery(id, features.toSet(), deps.toDepSet()) { DexScanOutcome.ofSingle(scan(it)) }
    }

fun fieldQuery(
    features: Set<PrefKey<*>>,
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> List<FieldData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, FieldQuery>> =
    nodeDelegate(customId) { id ->
        FieldQuery(id, features.toSet(), deps.toDepSet()) { DexScanOutcome.ofSingle(scan(it)) }
    }

fun classListQuery(
    features: Set<PrefKey<*>>,
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> List<ClassData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, ClassListQuery>> =
    nodeDelegate(customId) { id ->
        ClassListQuery(id, features.toSet(), deps.toDepSet()) { DexScanOutcome.ofList(scan(it)) }
    }

fun methodListQuery(
    features: Set<PrefKey<*>>,
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> List<MethodData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, MethodListQuery>> =
    nodeDelegate(customId) { id ->
        MethodListQuery(id, features.toSet(), deps.toDepSet()) { DexScanOutcome.ofList(scan(it)) }
    }

fun fieldListQuery(
    features: Set<PrefKey<*>>,
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> List<FieldData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, FieldListQuery>> =
    nodeDelegate(customId) { id ->
        FieldListQuery(id, features.toSet(), deps.toDepSet()) { DexScanOutcome.ofList(scan(it)) }
    }

// ---------------------------------------------------------------------------
// Persisted DexQuery property delegates (custom outcome-returning)
// ---------------------------------------------------------------------------

fun classOutcomeQuery(
    features: Set<PrefKey<*>>,
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<ClassData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, ClassQuery>> =
    nodeDelegate(customId) { id -> ClassQuery(id, features.toSet(), deps.toDepSet(), scan) }

fun methodOutcomeQuery(
    features: Set<PrefKey<*>>,
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<MethodData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, MethodQuery>> =
    nodeDelegate(customId) { id -> MethodQuery(id, features.toSet(), deps.toDepSet(), scan) }

fun fieldOutcomeQuery(
    features: Set<PrefKey<*>>,
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<FieldData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, FieldQuery>> =
    nodeDelegate(customId) { id -> FieldQuery(id, features.toSet(), deps.toDepSet(), scan) }

fun classListOutcomeQuery(
    features: Set<PrefKey<*>>,
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<List<ClassData>>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, ClassListQuery>> =
    nodeDelegate(customId) { id -> ClassListQuery(id, features.toSet(), deps.toDepSet(), scan) }

fun methodListOutcomeQuery(
    features: Set<PrefKey<*>>,
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<List<MethodData>>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, MethodListQuery>> =
    nodeDelegate(customId) { id -> MethodListQuery(id, features.toSet(), deps.toDepSet(), scan) }

fun fieldListOutcomeQuery(
    features: Set<PrefKey<*>>,
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<List<FieldData>>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, FieldListQuery>> =
    nodeDelegate(customId) { id -> FieldListQuery(id, features.toSet(), deps.toDepSet(), scan) }

// ---------------------------------------------------------------------------
// Transient DexAnchor property delegates (default list-returning)
// ---------------------------------------------------------------------------

fun classAnchor(
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> List<ClassData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, ClassAnchor>> =
    nodeDelegate(customId) { id ->
        ClassAnchor(id, deps.toDepSet()) { DexScanOutcome.ofSingle(scan(it)) }
    }

fun methodAnchor(
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> List<MethodData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, MethodAnchor>> =
    nodeDelegate(customId) { id ->
        MethodAnchor(id, deps.toDepSet()) { DexScanOutcome.ofSingle(scan(it)) }
    }

fun fieldAnchor(
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> List<FieldData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, FieldAnchor>> =
    nodeDelegate(customId) { id ->
        FieldAnchor(id, deps.toDepSet()) { DexScanOutcome.ofSingle(scan(it)) }
    }

fun classListAnchor(
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> List<ClassData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, ClassListAnchor>> =
    nodeDelegate(customId) { id ->
        ClassListAnchor(id, deps.toDepSet()) { DexScanOutcome.ofList(scan(it)) }
    }

fun methodListAnchor(
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> List<MethodData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, MethodListAnchor>> =
    nodeDelegate(customId) { id ->
        MethodListAnchor(id, deps.toDepSet()) { DexScanOutcome.ofList(scan(it)) }
    }

fun fieldListAnchor(
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> List<FieldData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, FieldListAnchor>> =
    nodeDelegate(customId) { id ->
        FieldListAnchor(id, deps.toDepSet()) { DexScanOutcome.ofList(scan(it)) }
    }

// ---------------------------------------------------------------------------
// Transient DexAnchor property delegates (custom outcome-returning)
// ---------------------------------------------------------------------------

fun classOutcomeAnchor(
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<ClassData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, ClassAnchor>> =
    nodeDelegate(customId) { id -> ClassAnchor(id, deps.toDepSet(), scan) }

fun methodOutcomeAnchor(
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<MethodData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, MethodAnchor>> =
    nodeDelegate(customId) { id -> MethodAnchor(id, deps.toDepSet(), scan) }

fun fieldOutcomeAnchor(
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<FieldData>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, FieldAnchor>> =
    nodeDelegate(customId) { id -> FieldAnchor(id, deps.toDepSet(), scan) }

fun classListOutcomeAnchor(
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<List<ClassData>>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, ClassListAnchor>> =
    nodeDelegate(customId) { id -> ClassListAnchor(id, deps.toDepSet(), scan) }

fun methodListOutcomeAnchor(
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<List<MethodData>>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, MethodListAnchor>> =
    nodeDelegate(customId) { id -> MethodListAnchor(id, deps.toDepSet(), scan) }

fun fieldListOutcomeAnchor(
    deps: List<DexNode<*>> = emptyList(),
    customId: String? = null,
    scan: DexScanContext.(DexKitBridge) -> DexScanOutcome<List<FieldData>>,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, FieldListAnchor>> =
    nodeDelegate(customId) { id -> FieldListAnchor(id, deps.toDepSet(), scan) }

// ---------------------------------------------------------------------------
// Internal helpers
// ---------------------------------------------------------------------------

private inline fun <T> nodeDelegate(
    customId: String?,
    crossinline build: (String) -> T,
): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, T>> =
    PropertyDelegateProvider { _, property ->
        val id = customId ?: property.name.camelToSnakeCase()
        if (id.isBlank()) {
            throw DexQueryContractException("DexNode id for '${property.name}' cannot be blank")
        }
        val node = build(id)
        ReadOnlyProperty { _, _ -> node }
    }

private fun List<DexNode<*>>.toDepSet(): Set<DexNode<*>> =
    if (isEmpty()) emptySet() else LinkedHashSet(this)

private inline fun <reified R : Any> serializeSingle(
    id: String,
    kind: QueryKind,
    outcome: DexScanOutcome<*>,
    serialize: (R) -> String,
): QueryResult = when (outcome) {
    is DexScanOutcome.Failed -> QueryResult(kind, outcome.status)
    is DexScanOutcome.Ok -> {
        val value = outcome.value as? R
            ?: throw DexQueryContractException("Expected ${R::class.java.simpleName} outcome for '$id'")
        QueryResult(kind, QueryStatus.Ok, listOf(serialize(value)))
    }
}

private inline fun <reified R : Any> serializeList(
    id: String,
    kind: QueryKind,
    outcome: DexScanOutcome<*>,
    serialize: (R) -> String,
): QueryResult = when (outcome) {
    is DexScanOutcome.Failed -> QueryResult(kind, outcome.status)
    is DexScanOutcome.Ok -> {
        val list = outcome.value as? List<*>
            ?: throw DexQueryContractException("Expected List<${R::class.java.simpleName}> outcome for '$id'")
        if (list.isEmpty()) {
            throw DexQueryContractException("List query '$id' cannot serialize DexScanOutcome.Ok with empty list")
        }
        val descs = list.map { elem ->
            val item = elem as? R
                ?: throw DexQueryContractException("Expected ${R::class.java.simpleName} element for '$id'")
            serialize(item)
        }.distinct().sorted()
        QueryResult(kind, QueryStatus.Ok, descs)
    }
}

private val camelRegex = "(?<=[a-zA-Z])[A-Z]".toRegex()

private fun String.camelToSnakeCase(): String =
    camelRegex.replace(this) { "_${it.value}" }.lowercase()
