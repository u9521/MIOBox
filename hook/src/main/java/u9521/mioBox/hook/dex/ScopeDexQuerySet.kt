package u9521.mioBox.hook.dex

import org.luckypray.dexkit.DexKitBridge
import u9521.mioBox.config.deobfuscation.DexPackageSpec
import u9521.mioBox.config.deobfuscation.QueryResult
import u9521.mioBox.config.deobfuscation.QueryStatus
import java.util.IdentityHashMap

/** Package-level deobfuscation DAG contract aggregating all persisted [DexQuery] declarations. */
abstract class ScopeDexQuerySet(
    val packageName: String,
    val schemaVersion: Int,
) {
    abstract val queries: List<DexQuery<*>>

    val allQueries: Set<DexQuery<*>> by lazy {
        if (queries.isEmpty()) {
            throw DexQueryContractException("Scope '$packageName' must declare at least one DexQuery")
        }
        val seenIds = HashSet<String>(queries.size)
        val out = LinkedHashSet<DexQuery<*>>(queries.size)
        for (q in queries) {
            if (!out.add(q)) {
                throw DexQueryContractException("Duplicate DexQuery instance '${q.id}' in scope '$packageName'")
            }
            if (!seenIds.add(q.id)) {
                throw DexQueryContractException("Duplicate DexQuery id '${q.id}' in scope '$packageName'")
            }
        }
        out.toSet()
    }

    fun toSpec(): DexPackageSpec = DexPackageSpec(
        packageName = packageName,
        schemaVersion = schemaVersion,
        queryIds = allQueries.mapTo(LinkedHashSet()) { it.id },
    )

    internal fun resolveExecutionOrder(): List<DexNode<*>> {
        val declared = allQueries
        val color = IdentityHashMap<DexNode<*>, Int>()
        val nodeById = HashMap<String, DexNode<*>>()
        val order = ArrayList<DexNode<*>>(declared.size)

        fun visit(node: DexNode<*>) {
            when (color[node]) {
                2 -> return
                1 -> throw DexQueryContractException(
                    "Dependency cycle detected at '${node.id}' in scope '$packageName'",
                )
            }
            val prev = nodeById.put(node.id, node)
            if (prev != null && prev !== node) {
                throw DexQueryContractException(
                    "Duplicate DexNode id '${node.id}' in scope '$packageName'",
                )
            }
            color[node] = 1
            for (dep in node.deps) {
                if (dep is DexQuery<*> && dep !in declared) {
                    throw DexQueryContractException(
                        "Persisted dependency '${dep.id}' in scope '$packageName' must be listed in queries",
                    )
                }
                visit(dep)
            }
            color[node] = 2
            order.add(node)
        }

        for (q in queries) {
            visit(q.asNode())
        }
        return order
    }

    internal fun validateContract() {
        resolveExecutionOrder()
    }

    fun execute(
        bridge: DexKitBridge,
        onNodeError: (DexNode<*>, Throwable) -> Unit,
    ): Map<String, QueryResult> {
        val order = resolveExecutionOrder()
        val completed = IdentityHashMap<DexNode<*>, DexScanOutcome<*>>(order.size)
        for (node in order) {
            val ctx = DexScanContext(
                ownerId = node.id,
                declaredDeps = node.deps,
                completed = completed,
            )
            val outcome: DexScanOutcome<*> = try {
                node.scan(ctx, bridge)
            } catch (e: DexQueryContractException) {
                throw e
            } catch (e: DexDependencyShortCircuitException) {
                DexScanOutcome.Failed(e.status)
            } catch (t: Throwable) {
                onNodeError(node, t)
                DexScanOutcome.Failed(QueryStatus.NotFound, t)
            }
            completed[node] = outcome
        }

        val results = LinkedHashMap<String, QueryResult>(queries.size)
        for (q in queries) {
            val outcome = completed[q.asNode()]
                ?: throw DexQueryContractException("Missing outcome for persisted query '${q.id}' in scope '$packageName'")
            results[q.id] = q.serializeOutcome(outcome)
        }
        return results
    }
}
