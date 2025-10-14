package u9521.mioBox.config.model

/**
 * The built-in widget tags. A [ConfigNode.Field] carries one; the UI maps each tag to a composable
 * in `ConfigWidgetRegistry`. Custom widgets declare their own [WidgetTag] object and register a
 * renderer the same way. There is no stringly-typed id and no "unregistered" fallback: the app
 * validates at startup that every tag used by the tree has a renderer.
 */
object SwitchTag : WidgetTag
object IntInputTag : WidgetTag
object IntSliderTag : WidgetTag
object LongInputTag : WidgetTag
object FloatInputTag : WidgetTag
object StringInputTag : WidgetTag
object StringDropdownTag : WidgetTag
object RangeTag : WidgetTag
object InfoTag : WidgetTag
object MacEditorTag : WidgetTag
data object ColorPickerTag : WidgetTag
