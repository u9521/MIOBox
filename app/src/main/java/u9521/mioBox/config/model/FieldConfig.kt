package u9521.mioBox.config.model

/**
 * Per-field settings for a [ConfigNode.Field].
 *
 * This is an open marker interface on purpose: the widget extension system lets a third party add
 * its own widget, which may need its own parameters, so the interface cannot be sealed. The
 * concrete subtype a field carries matches its data shape; the renderer validates the pairing at
 * startup (see `validateFieldWidgets`) and then casts to the concrete type, so the cast is safe by
 * construction.
 */
interface FieldConfig

/** BOOL: a switch. Carries no parameters. */
object BoolFieldConfig : FieldConfig

/**
 * INT: number input, slider, or read-only range.
 * [range] doubles as the input's accepted bounds and the slider's track.
 */
data class IntFieldConfig(
    val range: IntRange? = null,
    val step: Int = 1,
    val dialogTitle: UiText? = null,
    /** Optional unit suffix shown after the value (e.g. "dp", "steps", "%"). */
    val unit: UiText? = null,
) : FieldConfig

/** LONG: number input or read-only range. */
data class LongFieldConfig(
    val longRange: LongRange? = null,
    val longStep: Long = 1L,
    val dialogTitle: UiText? = null,
    /** Optional unit suffix shown after the value. */
    val unit: UiText? = null,
) : FieldConfig

/** FLOAT: input/slider or read-only range; [steps] = 0 means continuous. */
data class FloatFieldConfig(
    val floatRange: ClosedFloatingPointRange<Float>? = null,
    val steps: Int = 0,
    val dialogTitle: UiText? = null,
    /** Optional unit suffix shown after the value. */
    val unit: UiText? = null,
) : FieldConfig

/**
 * STRING: text input, custom text editor (MAC), or single-choice dropdown.
 * [validator] rejects text an input must not keep; [options] is read only by the dropdown.
 */
data class StringFieldConfig(
    val validator: ((String) -> Boolean)? = null,
    val options: List<ChoiceOption>? = null,
    val dialogTitle: UiText? = null,
    /** Render a multi-line editor (for long values such as fingerprints or version strings). */
    val multiline: Boolean = false,
) : FieldConfig

/** STRING_SET: set-valued widgets. */
data class StringSetFieldConfig(
    val options: List<ChoiceOption>? = null,
    val dialogTitle: UiText? = null,
) : FieldConfig

/** INT (ARGB): color picker sheet with optional alpha channel and quick presets. */
data class ColorFieldConfig(
    val allowAlpha: Boolean = false,
    val presets: List<Int>? = null,
    val dialogTitle: UiText? = null,
) : FieldConfig

/** Widgets that carry no parameters at all (info rows). */
object EmptyFieldConfig : FieldConfig
