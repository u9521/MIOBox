@file:Suppress("unused")

package u9521.mioBox.config.model

import android.content.Context
import u9521.mioBox.R
import u9521.mioBox.config.store.ConfigStore

/** Configuration node model: [ConfigNode], [DisplayCondition], [NodeMeta], and [ConflictResult]. */


/**
 * Severity level of a configuration conflict.
 */
enum class ConflictLevel {
    /** A soft conflict. Serves as a warning. The user can ignore it. A suggested value is optional. */
    SOFT,

    /** A hard conflict. Must be resolved for the feature to function properly. A suggested value should be provided. */
    HARD
}

/**
 * A suggested value to automatically resolve a conflict.
 */
sealed class SuggestedValue {
    data class BoolValue(val value: Boolean) : SuggestedValue()
    data class IntValue(val value: Int) : SuggestedValue()
    data class LongValue(val value: Long) : SuggestedValue()
    data class FloatValue(val value: Float) : SuggestedValue()
    data class StringValue(val value: String) : SuggestedValue()
    data class StringSetValue(val value: Set<String>) : SuggestedValue()

    /** No suggested value provided (usually for SOFT conflicts). */
    data object None : SuggestedValue()
}

/**
 * Represents a single conflict detection result.
 *
 * @param level          The severity of the conflict.
 * @param sourceNodeKey  The key of the node that initiated the check.
 * @param targetNodeKey  The key of the conflicting target node.
 * @param message        A description of the conflict.
 * @param suggestedValue An optional suggested value to resolve the conflict.
 */
data class ConflictResult(
    val level: ConflictLevel,
    val sourceNodeKey: String,
    val targetNodeKey: String,
    val message: UiText,
    val suggestedValue: SuggestedValue = SuggestedValue.None,
)

/**
 * A query context used inside conflict checkers and display conditions.
 *
 * This provides the ability to query other nodes' information and current SharedPreferences values,
 * ensuring that nodes are loosely coupled and do not hold direct references to each other.
 */
interface NodeLookup {
    /** Finds a node definition by its key. */
    fun findNode(key: String): ConfigNode?

    /** Reads a Boolean value using the key's declared default. */
    operator fun get(key: BoolKey): Boolean

    /** Reads an Int value using the key's declared default. */
    operator fun get(key: IntKey): Int

    /** Reads a Float value using the key's declared default. */
    operator fun get(key: FloatKey): Float

    /** Reads a Long value using the key's declared default. */
    operator fun get(key: LongKey): Long

    /** Reads a String value using the key's declared default. */
    operator fun get(key: StringKey): String

    /** Reads a StringSet value using the key's declared default. */
    operator fun get(key: StringSetKey): Set<String>

    /** Resolves a node's primary [BoolKey] by [nodeKey] and reads its current value. */
    fun boolForNode(nodeKey: String): Boolean {
        val boolKey = when (val node = findNode(nodeKey)) {
            is ConfigNode.Field -> node.sources.firstOrNull() as? BoolKey
            is ConfigNode.SubPage -> node.switchKey
            is ConfigNode.Category, null -> null
        } ?: return false
        return get(boolKey)
    }
}

/**
 * A function signature for conflict detection blocks.
 *
 * - `selfKey`: The key of the current node.
 * - `lookup`: The context used to query other nodes.
 * @return A list of conflict results. Return an empty list if no conflicts exist.
 */
typealias ConflictChecker = (selfKey: String, lookup: NodeLookup) -> List<ConflictResult>


/**
 * Defines how a node should be presented in the UI based on its state.
 */
enum class DisplayState {
    /** Visible and interactive. */
    SHOW,

    /** Visible, but disabled/grayed out and not interactive. */
    DISABLED,

    /** Completely hidden from the UI. */
    HIDE
}

/**
 * Resolves a node's [DisplayState] from the current stored values.
 *
 * A plain lambda would be enough to *evaluate* the state, but not to *explain* it: the key a
 * condition depends on would live inside the closure and the help sheet could only say "currently
 * unavailable" without ever naming the switch that gates it. The extra [describe] member is why
 * this is a [fun interface] rather than a typealias, and it is optional, so an ad-hoc lambda still
 * converts.
 */
fun interface DisplayCondition {

    /**
     * @param selfId The key of the current node.
     * @param lookup The context used to query other nodes.
     */
    operator fun invoke(selfId: String, lookup: NodeLookup): DisplayState

    /**
     * Why this condition is gating the node right now, or `null` when there is nothing to say
     * (the node is shown, or the condition carries no machine-readable dependency).
     */
    fun describe(selfId: String, lookup: NodeLookup): UiText? = null
}

/**
 * Common template factories for [DisplayCondition].
 *
 * Usage:
 * ```
 * switch(Keys.advanced, nameId = R.string.xxx) {
 *     // This node will be DISABLED when parentSwitch is false
 *     display(DisplayConditions.disabledUnless(Keys.parentSwitch))
 * }
 * ```
 */
object DisplayConditions {

    val alwaysShow: DisplayCondition = DisplayCondition { _, _ -> DisplayState.SHOW }
    val alwaysHide: DisplayCondition = DisplayCondition { _, _ -> DisplayState.HIDE }
    val alwaysDisabled: DisplayCondition = DisplayCondition { _, _ -> DisplayState.DISABLED }

    /**
     * SHOW when the target node matches the expected value, otherwise DISABLED.
     * Often used when a child setting depends on a parent switch being enabled.
     */
    fun disabledUnless(
        dependsOnKey: BoolKey,
        expectedValue: Boolean = true,
    ): DisplayCondition = gate(dependsOnKey, expectedValue, DisplayState.DISABLED)

    /**
     * DISABLED when the string [dependsOnKey] equals [forbiddenValue], otherwise SHOW.
     */
    fun disabledWhen(
        dependsOnKey: StringKey,
        forbiddenValue: String,
    ): DisplayCondition = object : DisplayCondition {
        override fun invoke(selfId: String, lookup: NodeLookup): DisplayState =
            if (lookup[dependsOnKey] == forbiddenValue) DisplayState.DISABLED else DisplayState.SHOW

        override fun describe(selfId: String, lookup: NodeLookup): UiText? {
            if (lookup[dependsOnKey] != forbiddenValue) return null
            val dependency = lookup.findNode(dependsOnKey.name)?.name ?: return null
            return R.string.help_display_cannot_be.t(dependency, forbiddenValue)
        }
    }

    /**
     * SHOW when the target node matches the expected value, otherwise HIDE.
     */
    fun hiddenUnless(
        dependsOnKey: BoolKey,
        expectedValue: Boolean = true,
    ): DisplayCondition = gate(dependsOnKey, expectedValue, DisplayState.HIDE)

    /**
     * HIDE when the target node matches the expected value, otherwise SHOW.
     */
    fun hiddenWhen(
        dependsOnKey: BoolKey,
        expectedValue: Boolean = true,
    ): DisplayCondition = gate(dependsOnKey, !expectedValue, DisplayState.HIDE)

    /**
     * SHOW while the boolean [dependsOnKey] equals [expectedValue], otherwise [elseState].
     *
     * `describe` resolves the dependency through its own display name so the help sheet can tell
     * the user which switch is gating the row, which a bare lambda could never report.
     */
    private fun gate(
        dependsOnKey: BoolKey,
        expectedValue: Boolean,
        elseState: DisplayState,
    ): DisplayCondition = object : DisplayCondition {
        override fun invoke(selfId: String, lookup: NodeLookup): DisplayState =
            if (lookup[dependsOnKey] == expectedValue) DisplayState.SHOW else elseState

        override fun describe(selfId: String, lookup: NodeLookup): UiText? {
            // A hidden row never renders, so only the DISABLED case has anything to explain.
            if (elseState != DisplayState.DISABLED) return null
            if (lookup[dependsOnKey] == expectedValue) return null
            val dependency = lookup.findNode(dependsOnKey.name)?.name ?: return null
            val resId = if (expectedValue) {
                R.string.help_display_requires_enabled
            } else {
                R.string.help_display_requires_disabled
            }
            return resId.t(dependency)
        }
    }

    /**
     * Evaluates multiple conditions using an AND logic for SHOW.
     * HIDE has the highest priority, followed by DISABLED, then SHOW.
     */
    fun allOf(vararg conditions: DisplayCondition): DisplayCondition = DisplayCondition { selfId, lookup ->
        var hasHide = false
        var hasDisabled = false

        for (cond in conditions) {
            when (cond(selfId, lookup)) {
                DisplayState.HIDE -> hasHide = true
                DisplayState.DISABLED -> hasDisabled = true
                DisplayState.SHOW -> {}
            }
        }

        when {
            hasHide -> DisplayState.HIDE
            hasDisabled -> DisplayState.DISABLED
            else -> DisplayState.SHOW
        }
    }

    /**
     * Evaluates multiple conditions using an OR logic for SHOW.
     * SHOW has the highest priority. If no SHOW is found, it falls back to the strictest state.
     */
    fun anyOf(vararg conditions: DisplayCondition): DisplayCondition = DisplayCondition { selfId, lookup ->
        var hasShow = false
        var hasDisabled = false

        for (cond in conditions) {
            when (cond(selfId, lookup)) {
                DisplayState.SHOW -> hasShow = true
                DisplayState.DISABLED -> hasDisabled = true
                DisplayState.HIDE -> {}
            }
        }

        when {
            hasShow -> DisplayState.SHOW
            hasDisabled -> DisplayState.DISABLED
            else -> DisplayState.HIDE
        }
    }
}


/**
 * How a configuration change takes effect on the hooked host process.
 */
sealed interface ApplyEffect {
    /** Applies immediately via live preference reload. */
    data object HotReload : ApplyEffect

    /** Requires restarting the owning scope process. */
    data object RestartScope : ApplyEffect

    /** Requires rebooting the device (e.g. system_server boot-time hooks). */
    data object RestartDevice : ApplyEffect

    /** Custom action such as toggling WLAN or restarting the hotspot. */
    data class Custom(val description: UiText) : ApplyEffect
}

/**
 * Extensible metadata for a configuration node.
 *
 * @param minSdk        The minimum Android SDK level required. The node should not render below this SDK.
 * @param sinceVersion  The module version in which this feature was introduced.
 * @param experimental  Whether this feature is marked as experimental.
 * @param deprecated    Whether this feature is deprecated.
 * @param tags          Custom tags for categorization or searching.
 */
data class NodeMeta(
    val minSdk: Int? = null,
    val sinceVersion: String? = null,
    val experimental: Boolean = false,
    val deprecated: Boolean = false,
    val tags: Set<String> = emptySet(),
    /** How changes to this node take effect, shown in the help sheet. */
    val applyEffect: ApplyEffect = ApplyEffect.HotReload,
    /** Optional detailed note shown in the help sheet body. */
    val helpNote: UiText? = null,
)


/**
 * Suggested rendering strategies for a SubPage node.
 * The UI layer can use this to determine how to present the grouped items.
 */
enum class SubPageDisplayStyle {
    /** Let the UI decide automatically (e.g., expand if < 3 items, otherwise open a new page). */
    AUTO,

    /** Force items to expand directly inline within the current list. */
    EXPAND,

    /** Open a dialog to display the items. */
    DIALOG,

    /** Navigate to a dedicated new page for these items. */
    NEW_PAGE
}


/**
 * Base class for configuration tree nodes: [Category], [SubPage], and [Field].
 *
 * [key] uniquely identifies the node in the tree (independent of storage keys on [Field.sources]).
 */
sealed class ConfigNode {

    abstract val key: String
    abstract val name: UiText
    abstract val summary: UiText?
    open val meta: NodeMeta get() = NodeMeta()
    open val displayCondition: DisplayCondition? get() = null
    open val conflictChecker: ConflictChecker? get() = null


    /**
     * A grouping category heading. It does not store data itself.
     * Cannot contain nested Categories.
     */
    data class Category(
        override val key: String,
        override val name: UiText,
        override val summary: UiText? = null,
        val children: List<ConfigNode> = emptyList(),
        override val meta: NodeMeta = NodeMeta(),
        override val displayCondition: DisplayCondition? = null,
    ) : ConfigNode()

    /**
     * A sub-page container that aggregates related configurations.
     * Can act purely as a navigation link, or host its own master switch.
     */
    data class SubPage(
        override val key: String,
        override val name: UiText,
        override val summary: UiText? = null,
        val switchKey: BoolKey? = null,        // If provided, this sub-page acts as a master toggle switch
        val children: List<ConfigNode> = emptyList(),
        val displayStyle: SubPageDisplayStyle = SubPageDisplayStyle.AUTO,
        override val meta: NodeMeta = NodeMeta(),
        override val displayCondition: DisplayCondition? = null,
        override val conflictChecker: ConflictChecker? = null,
    ) : ConfigNode()

    /**
     * The single generic data leaf shared by every built-in control and every custom widget.
     *
     * [sources] are the SharedPreferences [PrefKey]s this node reads/writes (one for a plain value,
     * two for a range, none for an info row); [widget] is the type-safe [WidgetTag] that draws it.
     * [config] carries per-widget settings (bounds, steps, options, validator, …). [extraSearchText]
     * widens what the search index matches beyond key/name/summary. The logical [key] is this node's
     * identity in the tree, independent of its storage keys.
     */
    data class Field(
        override val key: String,
        override val name: UiText,
        override val summary: UiText? = null,
        val sources: List<PrefKey<*>>,
        val widget: WidgetTag,
        val config: FieldConfig,
        val extraSearchText: ((Context, ConfigStore) -> String)? = null,
        override val meta: NodeMeta = NodeMeta(),
        override val displayCondition: DisplayCondition? = null,
        override val conflictChecker: ConflictChecker? = null,
    ) : ConfigNode()
}

/** Type-safe discriminator for which widget renders a [ConfigNode.Field]. */
interface WidgetTag

/** Selectable option for dropdown and choice fields. */
data class ChoiceOption(
    val value: String,
    val label: UiText,
)
