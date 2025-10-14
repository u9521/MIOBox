package u9521.mioBox.config.dsl

import android.content.Context
import u9521.mioBox.config.model.BoolFieldConfig
import u9521.mioBox.config.model.BoolKey
import u9521.mioBox.config.model.ChoiceOption
import u9521.mioBox.config.model.ColorFieldConfig
import u9521.mioBox.config.model.ColorPickerTag
import u9521.mioBox.config.model.ConfigNode
import u9521.mioBox.config.model.DisplayCondition
import u9521.mioBox.config.model.EmptyFieldConfig
import u9521.mioBox.config.model.FieldConfig
import u9521.mioBox.config.model.FloatFieldConfig
import u9521.mioBox.config.model.FloatInputTag
import u9521.mioBox.config.model.FloatKey
import u9521.mioBox.config.model.InfoTag
import u9521.mioBox.config.model.IntFieldConfig
import u9521.mioBox.config.model.IntInputTag
import u9521.mioBox.config.model.IntKey
import u9521.mioBox.config.model.IntSliderTag
import u9521.mioBox.config.model.LongFieldConfig
import u9521.mioBox.config.model.LongInputTag
import u9521.mioBox.config.model.LongKey
import u9521.mioBox.config.model.MacEditorTag
import u9521.mioBox.config.model.NodeMeta
import u9521.mioBox.config.model.PrefKey
import u9521.mioBox.config.model.RangeTag
import u9521.mioBox.config.model.StringDropdownTag
import u9521.mioBox.config.model.StringFieldConfig
import u9521.mioBox.config.model.StringInputTag
import u9521.mioBox.config.model.StringKey
import u9521.mioBox.config.model.SwitchTag
import u9521.mioBox.config.model.UiText
import u9521.mioBox.config.model.WidgetTag
import u9521.mioBox.config.store.ConfigStore

/**
 * The control palette. Every widget is a typed extension on [NodeBuilderScope], so a scope writes
 * `switch(...)`, `macEditor(...)` etc. with real parameters and autocomplete. Each funnels a
 * [ConfigNode.Field] through [NodeBuilderScope.addNode] and names its control with a type-safe
 * [WidgetTag] — no stringly-typed id. [field] is the lowest level.
 */
inline fun NodeBuilderScope.field(
    key: String,
    name: UiText,
    summary: UiText? = null,
    sources: List<PrefKey<*>>,
    widget: WidgetTag,
    config: FieldConfig,
    noinline extraSearchText: ((Context, ConfigStore) -> String)? = null,
    meta: NodeMeta = NodeMeta(),
    displayWhen: DisplayCondition? = null,
    block: NodeOptionScope.() -> Unit = {},
) {
    val opts = NodeOptionScope(displayWhen).apply(block)
    addNode(
        ConfigNode.Field(
            key = key,
            name = name,
            summary = summary,
            sources = sources,
            widget = widget,
            config = config,
            extraSearchText = extraSearchText,
            meta = meta,
            displayCondition = opts.displayCondition,
            conflictChecker = opts.conflictChecker,
        ),
    )
}

/** Single-source convenience: one [PrefKey] stored under [key]. */
inline fun NodeBuilderScope.field(
    key: PrefKey<*>,
    name: UiText,
    summary: UiText? = null,
    widget: WidgetTag,
    config: FieldConfig,
    noinline extraSearchText: ((Context, ConfigStore) -> String)? = null,
    meta: NodeMeta = NodeMeta(),
    displayWhen: DisplayCondition? = null,
    block: NodeOptionScope.() -> Unit = {},
) = field(
    key = key.name, name = name, summary = summary,
    sources = listOf(key),
    widget = widget, config = config, extraSearchText = extraSearchText,
    meta = meta, displayWhen = displayWhen, block = block,
)

inline fun NodeBuilderScope.switch(
    key: BoolKey,
    name: UiText,
    summary: UiText? = null,
    meta: NodeMeta = NodeMeta(),
    displayWhen: DisplayCondition? = null,
    block: NodeOptionScope.() -> Unit = {},
) = field(
    key = key, name = name, summary = summary,
    widget = SwitchTag, config = BoolFieldConfig,
    meta = meta, displayWhen = displayWhen, block = block,
)

inline fun NodeBuilderScope.intInput(
    key: IntKey,
    name: UiText,
    summary: UiText? = null,
    dialogTitle: UiText? = null,
    range: IntRange? = null,
    unit: UiText? = null,
    meta: NodeMeta = NodeMeta(),
    displayWhen: DisplayCondition? = null,
    block: NodeOptionScope.() -> Unit = {},
) = field(
    key = key, name = name, summary = summary,
    widget = IntInputTag,
    config = IntFieldConfig(range = range, dialogTitle = dialogTitle, unit = unit),
    meta = meta, displayWhen = displayWhen, block = block,
)

inline fun NodeBuilderScope.intSlider(
    key: IntKey,
    name: UiText,
    summary: UiText? = null,
    range: IntRange,
    step: Int = 1,
    unit: UiText? = null,
    meta: NodeMeta = NodeMeta(),
    displayWhen: DisplayCondition? = null,
    block: NodeOptionScope.() -> Unit = {},
) = field(
    key = key, name = name, summary = summary,
    widget = IntSliderTag,
    config = IntFieldConfig(range = range, step = step, unit = unit),
    meta = meta, displayWhen = displayWhen, block = block,
)

inline fun NodeBuilderScope.longInput(
    key: LongKey,
    name: UiText,
    summary: UiText? = null,
    dialogTitle: UiText? = null,
    range: LongRange? = null,
    unit: UiText? = null,
    meta: NodeMeta = NodeMeta(),
    displayWhen: DisplayCondition? = null,
    block: NodeOptionScope.() -> Unit = {},
) = field(
    key = key, name = name, summary = summary,
    widget = LongInputTag,
    config = LongFieldConfig(longRange = range, dialogTitle = dialogTitle, unit = unit),
    meta = meta, displayWhen = displayWhen, block = block,
)

inline fun NodeBuilderScope.floatInput(
    key: FloatKey,
    name: UiText,
    summary: UiText? = null,
    dialogTitle: UiText? = null,
    range: ClosedFloatingPointRange<Float>? = null,
    unit: UiText? = null,
    meta: NodeMeta = NodeMeta(),
    displayWhen: DisplayCondition? = null,
    block: NodeOptionScope.() -> Unit = {},
) = field(
    key = key, name = name, summary = summary,
    widget = FloatInputTag,
    config = FloatFieldConfig(floatRange = range, dialogTitle = dialogTitle, unit = unit),
    meta = meta, displayWhen = displayWhen, block = block,
)

inline fun NodeBuilderScope.floatSlider(
    key: FloatKey,
    name: UiText,
    summary: UiText? = null,
    range: ClosedFloatingPointRange<Float> = 0f..100f,
    steps: Int = 0,
    unit: UiText? = null,
    meta: NodeMeta = NodeMeta(),
    displayWhen: DisplayCondition? = null,
    block: NodeOptionScope.() -> Unit = {},
) = field(
    key = key, name = name, summary = summary,
    widget = FloatInputTag,
    config = FloatFieldConfig(floatRange = range, steps = steps, unit = unit),
    meta = meta, displayWhen = displayWhen, block = block,
)

inline fun NodeBuilderScope.stringInput(
    key: StringKey,
    name: UiText,
    summary: UiText? = null,
    dialogTitle: UiText? = null,
    noinline validator: ((String) -> Boolean)? = null,
    multiline: Boolean = false,
    meta: NodeMeta = NodeMeta(),
    displayWhen: DisplayCondition? = null,
    block: NodeOptionScope.() -> Unit = {},
) = field(
    key = key, name = name, summary = summary,
    widget = StringInputTag,
    config = StringFieldConfig(validator = validator, dialogTitle = dialogTitle, multiline = multiline),
    meta = meta, displayWhen = displayWhen, block = block,
)

/** An ARGB color integer edited via the color picker sheet. */
inline fun NodeBuilderScope.colorPicker(
    key: IntKey,
    name: UiText,
    summary: UiText? = null,
    allowAlpha: Boolean = false,
    presets: List<Int>? = null,
    dialogTitle: UiText? = null,
    meta: NodeMeta = NodeMeta(),
    displayWhen: DisplayCondition? = null,
    block: NodeOptionScope.() -> Unit = {},
) = field(
    key = key, name = name, summary = summary,
    widget = ColorPickerTag,
    config = ColorFieldConfig(allowAlpha = allowAlpha, presets = presets, dialogTitle = dialogTitle),
    meta = meta, displayWhen = displayWhen, block = block,
)

/** A MAC address string with the custom editor widget (manual edit + random). */
inline fun NodeBuilderScope.macEditor(
    key: StringKey,
    name: UiText,
    summary: UiText? = null,
    noinline validator: ((String) -> Boolean)? = null,
    meta: NodeMeta = NodeMeta(),
    displayWhen: DisplayCondition? = null,
    block: NodeOptionScope.() -> Unit = {},
) = field(
    key = key, name = name, summary = summary,
    widget = MacEditorTag,
    config = StringFieldConfig(validator = validator),
    meta = meta, displayWhen = displayWhen, block = block,
)

inline fun NodeBuilderScope.singleChoice(
    key: StringKey,
    name: UiText,
    options: List<ChoiceOption>,
    summary: UiText? = null,
    dialogTitle: UiText? = null,
    meta: NodeMeta = NodeMeta(),
    displayWhen: DisplayCondition? = null,
    block: NodeOptionScope.() -> Unit = {},
) = field(
    key = key, name = name, summary = summary,
    widget = StringDropdownTag,
    config = StringFieldConfig(options = options, dialogTitle = dialogTitle),
    meta = meta, displayWhen = displayWhen, block = block,
)

inline fun NodeBuilderScope.intRange(
    key: String,
    minKey: IntKey,
    maxKey: IntKey,
    name: UiText,
    summary: UiText? = null,
    allowedRange: IntRange,
    step: Int = 1,
    unit: UiText? = null,
    meta: NodeMeta = NodeMeta(),
    displayWhen: DisplayCondition? = null,
    block: NodeOptionScope.() -> Unit = {},
) = field(
    key = key, name = name, summary = summary,
    sources = listOf(minKey, maxKey),
    widget = RangeTag,
    config = IntFieldConfig(range = allowedRange, step = step, unit = unit),
    meta = meta, displayWhen = displayWhen, block = block,
)

inline fun NodeBuilderScope.longRange(
    key: String,
    minKey: LongKey,
    maxKey: LongKey,
    name: UiText,
    summary: UiText? = null,
    allowedRange: LongRange,
    step: Long = 1L,
    unit: UiText? = null,
    meta: NodeMeta = NodeMeta(),
    displayWhen: DisplayCondition? = null,
    block: NodeOptionScope.() -> Unit = {},
) = field(
    key = key, name = name, summary = summary,
    sources = listOf(minKey, maxKey),
    widget = RangeTag,
    config = LongFieldConfig(longRange = allowedRange, longStep = step, unit = unit),
    meta = meta, displayWhen = displayWhen, block = block,
)

inline fun NodeBuilderScope.floatRange(
    key: String,
    minKey: FloatKey,
    maxKey: FloatKey,
    name: UiText,
    summary: UiText? = null,
    allowedRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    unit: UiText? = null,
    meta: NodeMeta = NodeMeta(),
    displayWhen: DisplayCondition? = null,
    block: NodeOptionScope.() -> Unit = {},
) = field(
    key = key, name = name, summary = summary,
    sources = listOf(minKey, maxKey),
    widget = RangeTag,
    config = FloatFieldConfig(floatRange = allowedRange, steps = steps, unit = unit),
    meta = meta, displayWhen = displayWhen, block = block,
)

fun NodeBuilderScope.info(
    key: String,
    name: UiText,
    summary: UiText? = null,
    meta: NodeMeta = NodeMeta(),
    displayWhen: DisplayCondition? = null,
) {
    addNode(
        ConfigNode.Field(
            key = key, name = name, summary = summary,
            sources = emptyList(),
            widget = InfoTag,
            config = EmptyFieldConfig,
            meta = meta, displayCondition = displayWhen,
        ),
    )
}
