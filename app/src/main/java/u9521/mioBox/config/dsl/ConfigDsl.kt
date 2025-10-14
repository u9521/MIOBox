package u9521.mioBox.config.dsl

import u9521.mioBox.config.model.BoolKey
import u9521.mioBox.config.model.ConfigNode
import u9521.mioBox.config.model.ConflictChecker
import u9521.mioBox.config.model.DisplayCondition
import u9521.mioBox.config.model.NodeMeta
import u9521.mioBox.config.model.SubPageDisplayStyle
import u9521.mioBox.config.model.UiText
import u9521.mioBox.config.model.t

/** DSL entry: builds one config source's node list. */
fun buildConfig(block: RootScope.() -> Unit): List<ConfigNode> = RootScope().apply(block).build()


/** Entry scope for one config source. */
class RootScope : GroupContainerScope()


/**
 * Minimal node scope: the node list, the [addNode] injection point and the two container builders.
 *
 * Every concrete control (switch, slider, text, macEditor, …) is a top-level extension function in
 * `ConfigNodeDsl.kt` that injects a [ConfigNode.Field] through [addNode]. The core therefore never
 * grows when a widget is added; a new widget is just a new extension.
 */
abstract class NodeBuilderScope {
    @PublishedApi
    internal val nodes = mutableListOf<ConfigNode>()

    /** Injects a fully-built node; every widget extension funnels its leaf through here. */
    fun addNode(node: ConfigNode) {
        nodes += node
    }

    /**
     * A sub page. Reachable from every container, so a sub page can itself nest groups and sub pages.
     * [block] carries the sub page's own display condition and conflict checker.
     */
    inline fun subPage(
        key: String,
        name: UiText,
        summary: UiText? = null,
        switchKey: BoolKey? = null,
        displayStyle: SubPageDisplayStyle = SubPageDisplayStyle.AUTO,
        meta: NodeMeta = NodeMeta(),
        displayWhen: DisplayCondition? = null,
        block: SubPageOptionScope.() -> Unit,
    ) {
        val opts = SubPageOptionScope(displayWhen).apply(block)
        addNode(
            ConfigNode.SubPage(
                key, name, summary, switchKey,
                opts.build(), displayStyle, meta,
                opts.displayCondition, opts.conflictChecker,
            ),
        )
    }

    fun build(): List<ConfigNode> = nodes.toList()
}


/**
 * Body that may open grouping segments: a scope root or a sub page body. A [GroupScope] (a
 * category body) is deliberately not one, so categories cannot nest; nesting goes through
 * `subPage`, which every [NodeBuilderScope] can open.
 */
abstract class GroupContainerScope : NodeBuilderScope() {
    /**
     * A grouping segment. `name` may be blank: a blank name renders as a heading-less segment that
     * is only separated by a gap. The body is a [GroupScope], which cannot itself call `category`.
     */
    inline fun category(
        key: String,
        name: UiText = "".t,
        meta: NodeMeta = NodeMeta(),
        block: GroupScope.() -> Unit,
    ) {
        val scope = GroupScope().apply(block)
        addNode(ConfigNode.Category(key, name, children = scope.build(), meta = meta))
    }
}


/** Body of a sub page; a full container, so sub pages nest and may group. */
open class SubPageScope : GroupContainerScope()


/** Body of a `category` block; holds leaves and sub pages, but cannot group again. */
class GroupScope : NodeBuilderScope()


class SubPageOptionScope(initialDisplay: DisplayCondition? = null) : SubPageScope() {
    @PublishedApi
    internal var displayCondition: DisplayCondition? = initialDisplay

    @PublishedApi
    internal var conflictChecker: ConflictChecker? = null

    fun display(condition: DisplayCondition) {
        displayCondition = condition
    }

    fun conflictCheck(checker: ConflictChecker) {
        conflictChecker = checker
    }
}


class NodeOptionScope(initialDisplay: DisplayCondition? = null) {
    @PublishedApi
    internal var displayCondition: DisplayCondition? = initialDisplay

    @PublishedApi
    internal var conflictChecker: ConflictChecker? = null

    fun display(condition: DisplayCondition) {
        displayCondition = condition
    }

    fun conflictCheck(checker: ConflictChecker) {
        conflictChecker = checker
    }
}
