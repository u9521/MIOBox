package u9521.mioBox.ui.config

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import u9521.mioBox.R
import u9521.mioBox.config.model.ConfigNode
import u9521.mioBox.config.model.FloatFieldConfig
import u9521.mioBox.config.model.FloatKey
import u9521.mioBox.config.model.IntFieldConfig
import u9521.mioBox.config.model.IntKey
import u9521.mioBox.config.model.LongFieldConfig
import u9521.mioBox.config.model.LongKey
import u9521.mioBox.config.model.StringFieldConfig
import u9521.mioBox.config.model.StringKey
import u9521.mioBox.config.model.UiText
import u9521.mioBox.config.model.t
import u9521.mioBox.config.store.ConfigStore
import u9521.mioBox.ui.component.breeze.overlay.BreezeOverlaySheet

/** Width an input sheet grows to before it stops widening on a large window, matching HelpSheet. */
private val InputSheetMaxWidth = 640.dp

/** Smallest on-track gap between two tick dots before they are hidden as clutter. */
internal val TickMinGap = 24.dp

/**
 * One pending single-field edit, captured when the user taps an input row.
 *
 * A 72dp list row has no room for a caret, so the value shapes whose control is free-form text
 * (INT number.input, LONG, FLOAT, STRING string.input) and the numeric sliders hand the whole edit
 * to [ConfigInputSheet]. Everything the sheet needs is derived here from the [ConfigNode.Field]
 * declaration, so adding a field cannot leave the sheet silently ignoring it.
 */
internal class ConfigInputRequest(
    val title: UiText,
    val placeholder: UiText,
    val initialText: String,
    /** Value the Restore-default action fills in; the button is disabled while the text equals it. */
    val defaultText: String,
    val keyboardType: KeyboardType,
    /** True when the text is a value the node can store, so the sheet can gate its confirm button. */
    val isValid: (String) -> Boolean,
    val commit: (String) -> Unit,
    /** Optional unit suffix shown inside the text field. */
    val unit: UiText? = null,
    /** Optional free description shown under the field, usually the node summary. */
    val description: UiText? = null,
    /** Optional bounds/step hint shown under the description. */
    val hint: UiText? = null,
    /** Shown when the text is non-empty and invalid. */
    val errorText: UiText? = null,
    /** Render a multi-line editor for long values. */
    val multiline: Boolean = false,
)

/**
 * One pending two-field (min/max) edit for a range row, captured when the user taps it.
 *
 * Both values are validated together so [isValid] can reject a reversed pair, and both are written
 * in one [commit] so the pair can never land half-applied.
 */
internal class ConfigRangeInputRequest(
    val title: UiText,
    val minLabel: UiText,
    val maxLabel: UiText,
    val initialMin: String,
    val initialMax: String,
    val defaultMin: String,
    val defaultMax: String,
    val keyboardType: KeyboardType,
    val isValid: (String, String) -> Boolean,
    val commit: (String, String) -> Unit,
    /** Optional unit suffix shown inside both text fields. */
    val unit: UiText? = null,
    val description: UiText? = null,
    val hint: UiText? = null,
    val errorText: UiText? = null,
)

/** Shortest form of a float that still round-trips: whole numbers drop the decimal, else trailing zeros go. */
internal fun formatDecimal(value: Float): String {
    val asLong = value.toLong()
    if (value == asLong.toFloat()) return asLong.toString()
    var text = value.toString()
    if (text.contains('.')) {
        text = text.trimEnd('0').trimEnd('.')
    }
    return text
}

/** Shortest form of a long: no decimal places. */
internal fun formatLong(value: Long): String = value.toString()

/**
 * A Number keypad has no minus key, so a node whose declaration admits a negative value falls back
 * to the full keyboard; otherwise the stored sign could never be typed back in.
 */
private fun numberKeyboard(allowsNegative: Boolean): KeyboardType =
    if (allowsNegative) KeyboardType.Text else KeyboardType.Number

/** Placeholder for a numeric field: the expected format, since an empty field is never a valid number. */
private val NumberHint: UiText = R.string.input_number.t

/** Placeholder for a text field: its declared default, which is a real value the user may want back. */
private fun defaultHint(default: String): UiText =
    if (default.isEmpty()) UiText.Literal("") else R.string.input_default_hint.t(default)

private fun intHint(config: IntFieldConfig): UiText? {
    val range = config.range ?: return null
    val minText = range.first.toString()
    val maxText = range.last.toString()
    return if (config.step > 1) {
        R.string.input_range_hint.t(minText, maxText, config.step.toString())
    } else {
        R.string.input_range_only.t(minText, maxText)
    }
}

private fun longHint(config: LongFieldConfig): UiText? {
    val range = config.longRange ?: return null
    val minText = range.first.toString()
    val maxText = range.last.toString()
    return if (config.longStep > 1L) {
        R.string.input_range_hint.t(minText, maxText, config.longStep.toString())
    } else {
        R.string.input_range_only.t(minText, maxText)
    }
}

private fun floatHint(config: FloatFieldConfig): UiText? {
    val range = config.floatRange ?: return null
    val minText = formatDecimal(range.start)
    val maxText = formatDecimal(range.endInclusive)
    return if (config.steps > 0) {
        val step = (range.endInclusive - range.start) / (config.steps + 1)
        R.string.input_range_hint.t(minText, maxText, formatDecimal(step))
    } else {
        R.string.input_range_only.t(minText, maxText)
    }
}

private fun intOutOfRange(config: IntFieldConfig): UiText? = config.range?.let {
    R.string.input_out_of_range.t(it.first.toString(), it.last.toString())
}

private fun longOutOfRange(config: LongFieldConfig): UiText? = config.longRange?.let {
    R.string.input_out_of_range.t(it.first.toString(), it.last.toString())
}

private fun floatOutOfRange(config: FloatFieldConfig): UiText? = config.floatRange?.let {
    R.string.input_out_of_range.t(formatDecimal(it.start), formatDecimal(it.endInclusive))
}

internal fun intInputRequest(node: ConfigNode.Field, current: Int, store: ConfigStore): ConfigInputRequest {
    val source = node.sources[0] as IntKey
    val config = node.config as IntFieldConfig
    val range = config.range
    val default = source.default
    return ConfigInputRequest(
        title = config.dialogTitle ?: node.name,
        placeholder = NumberHint,
        initialText = current.toString(),
        defaultText = default.toString(),
        keyboardType = numberKeyboard((range != null && range.first < 0) || default < 0),
        isValid = { text ->
            val parsed = text.toIntOrNull()
            parsed != null && (range == null || parsed in range)
        },
        commit = { text -> text.toIntOrNull()?.let { store.put(source, it) } },
        unit = config.unit,
        description = node.summary,
        hint = intHint(config),
        errorText = intOutOfRange(config) ?: R.string.input_invalid_value.t,
    )
}

internal fun longInputRequest(node: ConfigNode.Field, current: Long, store: ConfigStore): ConfigInputRequest {
    val source = node.sources[0] as LongKey
    val config = node.config as LongFieldConfig
    val range = config.longRange
    val default = source.default
    return ConfigInputRequest(
        title = config.dialogTitle ?: node.name,
        placeholder = NumberHint,
        initialText = current.toString(),
        defaultText = default.toString(),
        keyboardType = numberKeyboard((range != null && range.first < 0L) || default < 0L),
        isValid = { text ->
            val parsed = text.toLongOrNull()
            parsed != null && (range == null || parsed in range)
        },
        commit = { text -> text.toLongOrNull()?.let { store.put(source, it) } },
        unit = config.unit,
        description = node.summary,
        hint = longHint(config),
        errorText = longOutOfRange(config) ?: R.string.input_invalid_value.t,
    )
}

internal fun floatInputRequest(node: ConfigNode.Field, current: Float, store: ConfigStore): ConfigInputRequest {
    val source = node.sources[0] as FloatKey
    val config = node.config as FloatFieldConfig
    val range = config.floatRange
    val default = source.default
    return ConfigInputRequest(
        title = config.dialogTitle ?: node.name,
        placeholder = NumberHint,
        initialText = formatDecimal(current),
        defaultText = formatDecimal(default),
        keyboardType = numberKeyboard((range != null && range.start < 0f) || default < 0f),
        isValid = { text ->
            val parsed = text.toFloatOrNull()
            parsed != null && (range == null || parsed in range)
        },
        commit = { text -> text.toFloatOrNull()?.let { store.put(source, it) } },
        unit = config.unit,
        description = node.summary,
        hint = floatHint(config),
        errorText = floatOutOfRange(config) ?: R.string.input_invalid_value.t,
    )
}

internal fun stringInputRequest(node: ConfigNode.Field, current: String, store: ConfigStore): ConfigInputRequest {
    val source = node.sources[0] as StringKey
    val config = node.config as StringFieldConfig
    val validator = config.validator
    val default = source.default
    return ConfigInputRequest(
        title = config.dialogTitle ?: node.name,
        placeholder = defaultHint(default),
        initialText = current,
        defaultText = default,
        keyboardType = KeyboardType.Text,
        // An empty string is a value a text setting may legitimately hold, so only a declared
        // validator can reject one.
        isValid = { text -> validator?.invoke(text) ?: true },
        commit = { text -> store.put(source, text) },
        description = node.summary,
        errorText = if (validator != null) R.string.input_invalid_value.t else null,
        multiline = config.multiline,
    )
}

internal fun intRangeRequest(
    node: ConfigNode.Field,
    currentMin: Int,
    currentMax: Int,
    store: ConfigStore,
): ConfigRangeInputRequest {
    val minSource = node.sources[0] as IntKey
    val maxSource = node.sources[1] as IntKey
    val config = node.config as IntFieldConfig
    val range = config.range
    val defaultMin = minSource.default
    val defaultMax = maxSource.default
    return ConfigRangeInputRequest(
        title = config.dialogTitle ?: node.name,
        minLabel = R.string.input_min.t,
        maxLabel = R.string.input_max.t,
        initialMin = currentMin.toString(),
        initialMax = currentMax.toString(),
        defaultMin = defaultMin.toString(),
        defaultMax = defaultMax.toString(),
        keyboardType = numberKeyboard((range != null && range.first < 0) || defaultMin < 0 || defaultMax < 0),
        isValid = { minText, maxText ->
            val lo = minText.toIntOrNull()
            val hi = maxText.toIntOrNull()
            lo != null && hi != null && lo <= hi && (range == null || (lo in range && hi in range))
        },
        commit = { minText, maxText ->
            val lo = minText.toIntOrNull()
            val hi = maxText.toIntOrNull()
            if (lo != null && hi != null) {
                store.put(minSource, lo)
                store.put(maxSource, hi)
            }
        },
        unit = config.unit,
        description = node.summary,
        hint = intHint(config),
        errorText = intOutOfRange(config) ?: R.string.input_invalid_value.t,
    )
}

internal fun longRangeRequest(
    node: ConfigNode.Field,
    currentMin: Long,
    currentMax: Long,
    store: ConfigStore,
): ConfigRangeInputRequest {
    val minSource = node.sources[0] as LongKey
    val maxSource = node.sources[1] as LongKey
    val config = node.config as LongFieldConfig
    val range = config.longRange
    val defaultMin = minSource.default
    val defaultMax = maxSource.default
    return ConfigRangeInputRequest(
        title = config.dialogTitle ?: node.name,
        minLabel = R.string.input_min.t,
        maxLabel = R.string.input_max.t,
        initialMin = currentMin.toString(),
        initialMax = currentMax.toString(),
        defaultMin = defaultMin.toString(),
        defaultMax = defaultMax.toString(),
        keyboardType = numberKeyboard((range != null && range.first < 0L) || defaultMin < 0L || defaultMax < 0L),
        isValid = { minText, maxText ->
            val lo = minText.toLongOrNull()
            val hi = maxText.toLongOrNull()
            lo != null && hi != null && lo <= hi && (range == null || (lo in range && hi in range))
        },
        commit = { minText, maxText ->
            val lo = minText.toLongOrNull()
            val hi = maxText.toLongOrNull()
            if (lo != null && hi != null) {
                store.put(minSource, lo)
                store.put(maxSource, hi)
            }
        },
        unit = config.unit,
        description = node.summary,
        hint = longHint(config),
        errorText = longOutOfRange(config) ?: R.string.input_invalid_value.t,
    )
}

internal fun floatRangeRequest(
    node: ConfigNode.Field,
    currentMin: Float,
    currentMax: Float,
    store: ConfigStore,
): ConfigRangeInputRequest {
    val minSource = node.sources[0] as FloatKey
    val maxSource = node.sources[1] as FloatKey
    val config = node.config as FloatFieldConfig
    val range = config.floatRange
    val defaultMin = minSource.default
    val defaultMax = maxSource.default
    return ConfigRangeInputRequest(
        title = config.dialogTitle ?: node.name,
        minLabel = R.string.input_min.t,
        maxLabel = R.string.input_max.t,
        initialMin = formatDecimal(currentMin),
        initialMax = formatDecimal(currentMax),
        defaultMin = formatDecimal(defaultMin),
        defaultMax = formatDecimal(defaultMax),
        keyboardType = numberKeyboard((range != null && range.start < 0f) || defaultMin < 0f || defaultMax < 0f),
        isValid = { minText, maxText ->
            val lo = minText.toFloatOrNull()
            val hi = maxText.toFloatOrNull()
            lo != null && hi != null && lo <= hi && (range == null || (lo in range && hi in range))
        },
        commit = { minText, maxText ->
            val lo = minText.toFloatOrNull()
            val hi = maxText.toFloatOrNull()
            if (lo != null && hi != null) {
                store.put(minSource, lo)
                store.put(maxSource, hi)
            }
        },
        unit = config.unit,
        description = node.summary,
        hint = floatHint(config),
        errorText = floatOutOfRange(config) ?: R.string.input_invalid_value.t,
    )
}

/**
 * Hosts a single-field [ConfigInputRequest] in a bottom sheet; the sheet is composed only while a
 * request is set, and its own dismiss (scrim/back) hides it before the request clears, so the
 * slide-out still plays.
 */
@Composable
internal fun ConfigInputSheet(request: ConfigInputRequest?, onDismiss: () -> Unit) {
    val target = request ?: return
    key(target) {
        // Caret starts at the end: the sheet auto-focuses this field, so the caret should sit after
        // the current value on that first focus rather than before it.
        var field by remember {
            mutableStateOf(TextFieldValue(target.initialText, TextRange(target.initialText.length)))
        }
        val focus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        val state = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
        val scope = rememberCoroutineScope()

        LaunchedEffect(target) {
            // Focus and raise the IME only once the sheet has fully settled at its Expanded anchor:
            // showing the keyboard mid-expand is what used to leave the sheet behind it.
            snapshotFlow { state.currentValue }.first { it == SheetValue.Expanded }
            focus.requestFocus()
            keyboard?.show()
        }

        val trimmed = field.text.trim()
        val showError = trimmed.isNotEmpty() && !target.isValid(trimmed)
        val errorText = if (showError) target.errorText?.resolve() else null
        val description = target.description?.resolve()
        val hint = target.hint?.resolve()
        val unit = target.unit?.resolve()
        val confirmEnabled = target.isValid(trimmed)
        val resetEnabled = field.text != target.defaultText

        BreezeOverlaySheet(
            onDismissRequest = onDismiss,
            sheetState = state,
            sheetMaxWidth = InputSheetMaxWidth,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = 0.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = target.title.resolve(),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = {
                            field = TextFieldValue(target.defaultText, TextRange(target.defaultText.length))
                        },
                        enabled = resetEnabled,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(R.string.input_restore))
                    }
                    Button(
                        onClick = {
                            target.commit(trimmed)
                            scope.launch {
                                state.hide()
                                onDismiss()
                            }
                        },
                        enabled = confirmEnabled,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(R.string.done))
                    }
                }
                OutlinedTextField(
                    value = field,
                    onValueChange = { field = it },
                    placeholder = { Text(target.placeholder.resolve()) },
                    suffix = unit?.let { u -> { Text(u) } },
                    singleLine = !target.multiline,
                    minLines = if (target.multiline) 2 else 1,
                    maxLines = if (target.multiline) 4 else 1,
                    isError = showError,
                    supportingText = errorText?.let { message -> { Text(message) } },
                    keyboardOptions = KeyboardOptions(keyboardType = target.keyboardType, imeAction = ImeAction.Done),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focus),
                )
                description?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                hint?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/**
 * Hosts a two-field [ConfigRangeInputRequest] (min/max) in a bottom sheet, composed only while a
 * request is set; scrim/back hide it before the request clears, so the slide-out plays. The min
 * field auto-focuses with the caret at its end.
 */
@Composable
internal fun ConfigRangeInputSheet(request: ConfigRangeInputRequest?, onDismiss: () -> Unit) {
    val target = request ?: return
    key(target) {
        var minField by remember {
            mutableStateOf(TextFieldValue(target.initialMin, TextRange(target.initialMin.length)))
        }
        var maxField by remember { mutableStateOf(TextFieldValue(target.initialMax)) }
        val focus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        val state = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
        val scope = rememberCoroutineScope()

        LaunchedEffect(target) {
            snapshotFlow { state.currentValue }.first { it == SheetValue.Expanded }
            focus.requestFocus()
            keyboard?.show()
        }

        val trimmedMin = minField.text.trim()
        val trimmedMax = maxField.text.trim()
        val filled = trimmedMin.isNotEmpty() || trimmedMax.isNotEmpty()
        val valid = target.isValid(trimmedMin, trimmedMax)
        val showError = filled && !valid
        val errorText = if (showError) target.errorText?.resolve() else null
        val description = target.description?.resolve()
        val hint = target.hint?.resolve()
        val unit = target.unit?.resolve()
        val resetEnabled = minField.text != target.defaultMin || maxField.text != target.defaultMax

        BreezeOverlaySheet(
            onDismissRequest = onDismiss,
            sheetState = state,
            sheetMaxWidth = InputSheetMaxWidth,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = 0.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = target.title.resolve(),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = {
                            minField = TextFieldValue(target.defaultMin, TextRange(target.defaultMin.length))
                            maxField = TextFieldValue(target.defaultMax)
                        },
                        enabled = resetEnabled,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(R.string.input_restore))
                    }
                    Button(
                        onClick = {
                            target.commit(trimmedMin, trimmedMax)
                            scope.launch {
                                state.hide()
                                onDismiss()
                            }
                        },
                        enabled = valid,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(R.string.done))
                    }
                }
                OutlinedTextField(
                    value = minField,
                    onValueChange = { minField = it },
                    label = { Text(target.minLabel.resolve()) },
                    suffix = unit?.let { u -> { Text(u) } },
                    singleLine = true,
                    isError = showError,
                    keyboardOptions = KeyboardOptions(keyboardType = target.keyboardType, imeAction = ImeAction.Next),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focus),
                )
                OutlinedTextField(
                    value = maxField,
                    onValueChange = { maxField = it },
                    label = { Text(target.maxLabel.resolve()) },
                    suffix = unit?.let { u -> { Text(u) } },
                    singleLine = true,
                    isError = showError,
                    keyboardOptions = KeyboardOptions(keyboardType = target.keyboardType, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                errorText?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                description?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                hint?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}
