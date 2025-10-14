package u9521.mioBox.ui.config.widget

import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import u9521.mioBox.config.model.ConfigNode
import u9521.mioBox.config.model.FieldConfig
import u9521.mioBox.config.model.WidgetTag
import u9521.mioBox.config.store.ConfigStore
import u9521.mioBox.ui.component.breeze.list.LocalSegmentedItemColors
import u9521.mioBox.ui.config.ConfigInputRequest
import u9521.mioBox.ui.config.ConfigRangeInputRequest

/** Height every default row settles on; matches the value list rows. */
private val WidgetRowMinHeight = 72.dp

/**
 * Signal the framework hands a widget so it can draw the search-jump pulse itself.
 *
 * [fraction] is the current pulse amplitude (0..1) when this row is the search target, 0 otherwise.
 * The default rows tint only their container from it, so inner controls never flash.
 */
internal class HighlightSignal(val fraction: Float)

/**
 * What a widget may use while drawing one [ConfigNode.Field]: its [node] (and therefore
 * [ConfigNode.Field.sources] / config / meta), the host's shapes & colors, the highlight signal,
 * the store for reads/writes, and callbacks. A widget never draws the container chrome itself.
 */
internal class CustomWidgetScope(
    val node: ConfigNode.Field,
    val title: String,
    val summary: String?,
    val enabled: Boolean,
    val shapes: ListItemShapes,
    val colors: ListItemColors,
    @Suppress("unused") val highlight: HighlightSignal,
    val store: ConfigStore,
    val onRequestEdit: (ConfigInputRequest) -> Unit,
    val onRequestRangeEdit: (ConfigRangeInputRequest) -> Unit,
    val onOpenHelp: (ConfigNode) -> Unit,
)

/** Signature every widget implements. */
internal typealias ConfigWidget = @Composable CustomWidgetScope.() -> Unit

/**
 * WidgetTag -> widget, plus the config/source shape the widget demands. Built-in and custom
 * widgets both register here. There is no default-id inference and no fallback: [validateFieldWidgets]
 * fails the app at startup if any node is unbound or mismatched.
 */
internal object ConfigWidgetRegistry {

    /**
     * One registration: which config types the widget accepts (a readonly range accepts the INT /
     * LONG / FLOAT configs alike), how many sources it expects (0 info, 1 plain value, 2 range), and
     * the composable itself.
     */
    private class Entry(
        val configTypes: List<Class<out FieldConfig>>,
        val expectedSources: Int?,
        val widget: ConfigWidget,
    )

    private val entries = LinkedHashMap<WidgetTag, Entry>()
    private var installed = false

    /** Registers a widget that accepts a single config type. */
    fun register(
        tag: WidgetTag,
        configType: Class<out FieldConfig>,
        expectedSources: Int?,
        widget: ConfigWidget,
    ) = registerAny(tag, listOf(configType), expectedSources, widget)

    /** Registers a widget whose config may be any of [configTypes] (e.g. a readonly range). */
    fun registerAny(
        tag: WidgetTag,
        configTypes: List<Class<out FieldConfig>>,
        expectedSources: Int?,
        widget: ConfigWidget,
    ) {
        entries[tag] = Entry(configTypes, expectedSources, widget)
    }

    fun resolve(tag: WidgetTag): ConfigWidget? {
        ensureDefaults()
        return entries[tag]?.widget
    }

    /** Whether the widget registered under [tag] accepts the runtime type of [config]. */
    fun accepts(tag: WidgetTag, config: FieldConfig): Boolean {
        ensureDefaults()
        val types = entries[tag]?.configTypes ?: return false
        return types.any { it.isInstance(config) }
    }

    /** Number of sources the widget expects, or null when it does not constrain them. */
    fun expectedSources(tag: WidgetTag): Int? {
        ensureDefaults()
        return entries[tag]?.expectedSources
    }

    private fun ensureDefaults() {
        if (installed) return
        installed = true
        installDefaultWidgets()
        installExampleWidgets()
    }
}

/**
 * Fails loudly if any leaf node names a [WidgetTag] with no registered renderer, carries a config
 * type its widget does not accept, or has the wrong number of sources for that widget. Call once
 * after the tree is built; a mismatch must crash at startup, never fall back silently.
 */
internal fun validateFieldWidgets(nodes: List<ConfigNode>) {
    val fields = nodes.filterIsInstance<ConfigNode.Field>()

    val missing = fields
        .filter { ConfigWidgetRegistry.resolve(it.widget) == null }
        .map { it.key + " (" + it.widget + ")" }

    val wrongConfig = fields
        .filter { ConfigWidgetRegistry.resolve(it.widget) != null }
        .filterNot { ConfigWidgetRegistry.accepts(it.widget, it.config) }
        .map { it.key + ": " + it.config::class.simpleName + " not accepted by " + it.widget }

    val wrongSources = fields.mapNotNull { field ->
        val expected = ConfigWidgetRegistry.expectedSources(field.widget) ?: return@mapNotNull null
        if (field.sources.size == expected) null
        else field.key + ": expected " + expected + " source(s), has " + field.sources.size
    }

    check(missing.isEmpty() && wrongConfig.isEmpty() && wrongSources.isEmpty()) {
        "Invalid field widget bindings:" +
            " unregistered=[" + missing.joinToString() + "]" +
            " wrongConfig=[" + wrongConfig.joinToString() + "]" +
            " wrongSources=[" + wrongSources.joinToString() + "]"
    }
}

/** Resolves and draws the widget for [node]. A missing renderer is a programming error. */
@Composable
internal fun ConfigWidgetHost(
    node: ConfigNode.Field,
    title: String,
    summary: String?,
    enabled: Boolean,
    shapes: ListItemShapes,
    highlight: HighlightSignal,
    store: ConfigStore,
    onRequestEdit: (ConfigInputRequest) -> Unit,
    onRequestRangeEdit: (ConfigRangeInputRequest) -> Unit,
    onOpenHelp: (ConfigNode) -> Unit,
) {
    val colors = LocalSegmentedItemColors.current
        ?: ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceBright)
    val widget = requireNotNull(ConfigWidgetRegistry.resolve(node.widget)) {
        "No widget registered for tag " + node.widget + " on node " + node.key
    }
    val scope = CustomWidgetScope(
        node = node,
        title = title,
        summary = summary,
        enabled = enabled,
        shapes = shapes,
        colors = colors,
        highlight = highlight,
        store = store,
        onRequestEdit = onRequestEdit,
        onRequestRangeEdit = onRequestRangeEdit,
        onOpenHelp = onOpenHelp,
    )
    with(scope) { widget() }
}

/**
 * Default row builder for custom widgets: a [SegmentedListItem] with the host's shapes/colors
 * (highlight included) and vertically centred content. A widget passes its own slots.
 */
@Composable
internal fun CustomWidgetScope.Row(
    leadingContent: (@Composable () -> Unit)? = null,
    supportingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    SegmentedListItem(
        onClick = onClick ?: {},
        shapes = shapes,
        colors = colors,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.defaultMinSize(minHeight = WidgetRowMinHeight),
        enabled = enabled,
        leadingContent = leadingContent,
        supportingContent = supportingContent,
        trailingContent = trailingContent,
    ) { content() }
}
