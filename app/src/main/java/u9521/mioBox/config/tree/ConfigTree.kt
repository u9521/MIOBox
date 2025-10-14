@file:Suppress("unused")

package u9521.mioBox.config.tree

import u9521.mioBox.config.model.BoolKey
import u9521.mioBox.config.model.ConfigNode
import u9521.mioBox.config.model.ConflictResult
import u9521.mioBox.config.model.DisplayCondition
import u9521.mioBox.config.model.DisplayState
import u9521.mioBox.config.model.FloatKey
import u9521.mioBox.config.model.IntKey
import u9521.mioBox.config.model.LongKey
import u9521.mioBox.config.model.NodeLookup
import u9521.mioBox.config.model.StringKey
import u9521.mioBox.config.model.StringSetKey
import u9521.mioBox.config.model.UiText
import u9521.mioBox.config.scopes.ScopeInfo
import u9521.mioBox.config.store.ConfigStore

/**
 * Pairs a built [ConfigTree] with the [ConfigStore] backing its node reads and writes.
 */
data class ConfigHost(
    val tree: ConfigTree,
    val store: ConfigStore,
)

/**
 * Maintains configuration nodes across registered scopes, builds a flat key index, and runs
 * display-condition and conflict checks against [store].
 */
class ConfigTree(val store: ConfigStore) {

    private val scopes = linkedMapOf<String, ScopeInfo>()
    private var index = emptyMap<String, ConfigNode>()

    /** Key -> enclosing containers, outermost first; empty for top-level nodes. */
    private var ancestors = emptyMap<String, List<ConfigNode>>()

    /** Key -> owning scope ID. */
    private var owners = emptyMap<String, String>()

    private var built = false

    /**
     * NodeLookup instance (available after build()).
     *
     * Delegates reads to [ConfigStore] snapshot methods so that conflict checkers
     * and display conditions always see the latest values without subscribing to state.
     */
    private val lookup = object : NodeLookup {
        override fun findNode(key: String): ConfigNode? = index[key]

        override fun get(key: BoolKey): Boolean = store.get(key)

        override fun get(key: IntKey): Int = store.get(key)

        override fun get(key: FloatKey): Float = store.get(key)

        override fun get(key: LongKey): Long = store.get(key)

        override fun get(key: StringKey): String = store.get(key)

        override fun get(key: StringSetKey): Set<String> = store.get(key)
    }


    /**
     * Registers a list of configuration nodes for a specific scope.
     * Can be called multiple times. Each scope should have a unique scopeId.
     */
    fun registerScope(scopeInfo: ScopeInfo): ConfigTree {
        check(!built) { "ConfigTree already built, cannot register new scopes" }
        scopes[scopeInfo.scopeId] = scopeInfo
        return this
    }


    /**
     * Builds the flat index and validates that all keys are unique.
     * Must be called after all scopes have been registered.
     */
    fun build(): ConfigTree {
        val map = mutableMapOf<String, ConfigNode>()
        val parents = mutableMapOf<String, List<ConfigNode>>()
        val owner = mutableMapOf<String, String>()
        for ((scopeId, scopeInfo) in scopes) {
            walkNodesWithPath(scopeInfo.nodes) { node, path ->
                val prev = map.put(node.key, node)
                check(prev == null) {
                    "Duplicate node key '${node.key}' found in scope '$scopeId'. " +
                        "Existing: ${prev!!.name}, New: ${node.name}"
                }
                parents[node.key] = path
                owner[node.key] = scopeId
            }
        }
        index = map
        ancestors = parents
        owners = owner
        built = true
        return this
    }


    /** Returns the NodeLookup instance for external (e.g., UI) usage. */
    fun getLookup(): NodeLookup {
        checkBuilt()
        return lookup
    }

    fun findNode(key: String): ConfigNode? {
        checkBuilt()
        return index[key]
    }

    fun getScope(scopeId: String): ScopeInfo? = scopes[scopeId]

    fun allScopeIds(): Set<String> = scopes.keys

    /**
     * Retrieves all leaf configuration nodes.
     * (Excludes Category and SubPage nodes that act as containers).
     */
    fun allLeafNodes(): List<ConfigNode> {
        checkBuilt()
        return index.values.filter { it !is ConfigNode.Category && it !is ConfigNode.SubPage }
    }

    /**
     * Retrieves all nodes that have independent SharedPreferences storage.
     * (Excludes Category nodes and SubPage nodes without a dedicated switchKey. Includes all other value nodes).
     */
    fun allStorageNodes(): List<ConfigNode> {
        checkBuilt()
        return index.values.filter { node ->
            when (node) {
                is ConfigNode.Category -> false
                is ConfigNode.SubPage -> node.switchKey != null
                else -> true
            }
        }
    }

    fun findByTag(tag: String): List<ConfigNode> {
        checkBuilt()
        return index.values.filter { tag in it.meta.tags }
    }

    fun experimentalNodes(): List<ConfigNode> {
        checkBuilt()
        return index.values.filter { it.meta.experimental }
    }


    /** Enclosing containers of [key], outermost first; empty for a top-level node. */
    fun ancestorsOf(key: String): List<ConfigNode> {
        checkBuilt()
        return ancestors[key].orEmpty()
    }

    /** Id of the scope [key] was registered under, or `null` when the key is unknown. */
    fun scopeOf(key: String): String? {
        checkBuilt()
        return owners[key]
    }

    /**
     * Why the node is currently gated, in the words of its own [DisplayCondition.describe].
     *
     * Returns `null` when the node is shown or its condition cannot explain itself.
     */
    fun describeDisplayState(nodeKey: String): UiText? {
        checkBuilt()
        val node = index[nodeKey] ?: return null
        val condition = node.displayCondition ?: return null
        if (condition(node.key, lookup) == DisplayState.SHOW) return null
        return condition.describe(node.key, lookup)
    }

    /**
     * Resolves the current DisplayState (SHOW/DISABLED/HIDE) of a specific node.
     * Nodes without a displayCondition default to SHOW.
     */
    fun resolveDisplayState(nodeKey: String): DisplayState {
        checkBuilt()
        val node = index[nodeKey] ?: return DisplayState.SHOW
        val condition = node.displayCondition ?: return DisplayState.SHOW
        return condition(node.key, lookup)
    }


    /**
     * Checks for conflicts for a specific node.
     * @param nodeKey The key of the node to check.
     * @return A list of conflict results. Empty if no conflicts exist.
     */
    fun checkConflicts(nodeKey: String): List<ConflictResult> {
        checkBuilt()
        val node = index[nodeKey] ?: return emptyList()
        val checker = node.conflictChecker ?: return emptyList()
        return checker(node.key, lookup)
    }

    /**
     * Checks for conflicts across all registered nodes globally.
     * @return A map of nodeKey -> List of ConflictResult. Only contains nodes with active conflicts.
     */
    fun checkAllConflicts(): Map<String, List<ConflictResult>> {
        checkBuilt()
        val result = mutableMapOf<String, List<ConflictResult>>()
        for ((key, node) in index) {
            val checker = node.conflictChecker ?: continue
            val conflicts = checker(key, lookup)
            if (conflicts.isNotEmpty()) {
                result[key] = conflicts
            }
        }
        return result
    }

    /**
     * Checks for conflicts within a specific scope.
     */
    fun checkScopeConflicts(scopeId: String): Map<String, List<ConflictResult>> {
        checkBuilt()
        val nodes = scopes[scopeId]?.nodes ?: return emptyMap()
        val result = mutableMapOf<String, List<ConflictResult>>()
        walkNodes(nodes) { node ->
            val checker = node.conflictChecker ?: return@walkNodes
            val conflicts = checker(node.key, lookup)
            if (conflicts.isNotEmpty()) {
                result[node.key] = conflicts
            }
        }
        return result
    }


    private fun checkBuilt() {
        check(built) { "ConfigTree not built yet. Call build() first." }
    }

    companion object {
        /**
         * Recursively traverses the node tree and executes an action on each node.
         * Traverses into both Category and SubPage container nodes.
         */
        fun walkNodes(nodes: List<ConfigNode>, action: (ConfigNode) -> Unit) {
            walkNodesWithPath(nodes) { node, _ -> action(node) }
        }

        /** Like [walkNodes], but also reports the containers enclosing each visited node. */
        fun walkNodesWithPath(
            nodes: List<ConfigNode>,
            path: List<ConfigNode> = emptyList(),
            action: (ConfigNode, List<ConfigNode>) -> Unit,
        ) {
            for (node in nodes) {
                action(node, path)
                when (node) {
                    is ConfigNode.Category -> walkNodesWithPath(node.children, path + node, action)
                    is ConfigNode.SubPage -> walkNodesWithPath(node.children, path + node, action)
                    else -> {}
                }
            }
        }
    }
}
