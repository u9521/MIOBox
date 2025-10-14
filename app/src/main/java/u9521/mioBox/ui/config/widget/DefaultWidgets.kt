package u9521.mioBox.ui.config.widget

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import u9521.mioBox.R
import u9521.mioBox.config.model.BoolFieldConfig
import u9521.mioBox.config.model.BoolKey
import u9521.mioBox.config.model.ColorFieldConfig
import u9521.mioBox.config.model.ColorPickerTag
import u9521.mioBox.config.model.EmptyFieldConfig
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
import u9521.mioBox.config.model.RangeTag
import u9521.mioBox.config.model.StringDropdownTag
import u9521.mioBox.config.model.StringFieldConfig
import u9521.mioBox.config.model.StringInputTag
import u9521.mioBox.config.model.StringKey
import u9521.mioBox.config.model.SwitchTag
import u9521.mioBox.ui.component.breeze.list.SegmentedDropdownItem
import u9521.mioBox.ui.component.breeze.list.SegmentedNavItem
import u9521.mioBox.ui.component.breeze.list.SegmentedSwitchItem
import u9521.mioBox.ui.component.breeze.sheet.ColorPickerSheetBreeze
import u9521.mioBox.ui.component.breeze.sheet.ColorSwatchPreview
import u9521.mioBox.ui.component.breeze.sheet.DefaultColorPickerPresets
import u9521.mioBox.ui.component.breeze.sheet.formatArgbHex
import u9521.mioBox.ui.config.InfoGlyph
import u9521.mioBox.ui.config.ValueRow
import u9521.mioBox.ui.config.floatInputRequest
import u9521.mioBox.ui.config.floatRangeRequest
import u9521.mioBox.ui.config.formatDecimal
import u9521.mioBox.ui.config.formatLong
import u9521.mioBox.ui.config.intInputRequest
import u9521.mioBox.ui.config.intRangeRequest
import u9521.mioBox.ui.config.longInputRequest
import u9521.mioBox.ui.config.longRangeRequest
import u9521.mioBox.ui.config.stringInputRequest
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Built-in widgets registered under their `WidgetTag`s using [CustomWidgetScope].
 * Each reads and writes through its node's sources.
 */
internal fun installDefaultWidgets() {
    ConfigWidgetRegistry.register(SwitchTag, BoolFieldConfig::class.java, 1) { SwitchRow() }
    ConfigWidgetRegistry.register(IntInputTag, IntFieldConfig::class.java, 1) { IntInputRow() }
    ConfigWidgetRegistry.register(IntSliderTag, IntFieldConfig::class.java, 1) { IntSliderRow() }
    ConfigWidgetRegistry.register(LongInputTag, LongFieldConfig::class.java, 1) { LongInputRow() }
    ConfigWidgetRegistry.register(FloatInputTag, FloatFieldConfig::class.java, 1) { FloatInputRow() }
    ConfigWidgetRegistry.register(StringInputTag, StringFieldConfig::class.java, 1) { StringInputRow() }
    ConfigWidgetRegistry.register(StringDropdownTag, StringFieldConfig::class.java, 1) { StringDropdownRow() }
    ConfigWidgetRegistry.registerAny(
        RangeTag,
        listOf(IntFieldConfig::class.java, LongFieldConfig::class.java, FloatFieldConfig::class.java),
        2,
    ) { RangeRow() }
    ConfigWidgetRegistry.register(InfoTag, EmptyFieldConfig::class.java, 0) { InfoRow() }
    ConfigWidgetRegistry.register(ColorPickerTag, ColorFieldConfig::class.java, 1) { ColorPickerRow() }
    // Example widgets (e.g. the MAC editor) register their own tags in installExampleWidgets().
}

/** Appends " unit" when a unit string is present, else returns the value unchanged. */
private fun withUnit(value: String, unit: String?): String =
    if (unit.isNullOrEmpty()) value else "$value $unit"

/** Discrete step count for an integer span, expressed as Material3's intermediate-step count. */
private fun intSliderSteps(range: IntRange, step: Int): Int {
    val effective = step.coerceAtLeast(1)
    val intervals = (range.last - range.first) / effective
    return (intervals - 1).coerceAtLeast(0)
}

/** Discrete step count for a long span, expressed as Material3's intermediate-step count. */
private fun longSliderSteps(range: LongRange, step: Long): Int {
    val effective = step.coerceAtLeast(1L)
    val intervals = (range.last - range.first) / effective
    return (intervals - 1).coerceAtLeast(0).toInt()
}

@Composable
private fun CustomWidgetScope.SwitchRow() {
    val s = node.sources[0] as BoolKey
    val checked by store.state(s)
    SegmentedSwitchItem(
        title = title,
        summary = summary,
        checked = checked,
        enabled = enabled,
        onCheckedChange = { store.put(s, it) },
    )
}

@Composable
private fun CustomWidgetScope.IntInputRow() {
    val s = node.sources[0] as IntKey
    val current by store.state(s)
    val unit = (node.config as IntFieldConfig).unit?.resolve()
    ValueRow(
        value = withUnit(current.toString(), unit),
        title = title,
        summary = summary,
        enabled = enabled,
        shapes = shapes,
        onEdit = { onRequestEdit(intInputRequest(node, current, store)) },
    )
}

@Composable
private fun CustomWidgetScope.IntSliderRow() {
    val s = node.sources[0] as IntKey
    val current by store.state(s)
    val config = node.config as IntFieldConfig
    val unit = config.unit?.resolve()
    val range = config.range
    if (range == null) {
        ValueRow(
            value = withUnit(current.toString(), unit),
            title = title,
            summary = summary,
            enabled = enabled,
            shapes = shapes,
            onEdit = { onRequestEdit(intInputRequest(node, current, store)) },
        )
    } else {
        val step = config.step
        NumberSliderRow(
            value = current.toFloat(),
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = intSliderSteps(range, step),
            valueText = { withUnit(formatLong(it.roundToInt().toLong()), unit) },
            onValueChange = { store.put(s, it.roundToInt()) },
            onEditRequest = { onRequestEdit(intInputRequest(node, current, store)) },
        )
    }
}

@Composable
private fun CustomWidgetScope.LongInputRow() {
    val s = node.sources[0] as LongKey
    val current by store.state(s)
    val unit = (node.config as LongFieldConfig).unit?.resolve()
    ValueRow(
        value = withUnit(current.toString(), unit),
        title = title,
        summary = summary,
        enabled = enabled,
        shapes = shapes,
        onEdit = { onRequestEdit(longInputRequest(node, current, store)) },
    )
}

@Composable
private fun CustomWidgetScope.FloatInputRow() {
    val s = node.sources[0] as FloatKey
    val current by store.state(s)
    val config = node.config as FloatFieldConfig
    val unit = config.unit?.resolve()
    val range = config.floatRange
    if (range == null) {
        ValueRow(
            value = withUnit(formatDecimal(current), unit),
            title = title,
            summary = summary,
            enabled = enabled,
            shapes = shapes,
            onEdit = { onRequestEdit(floatInputRequest(node, current, store)) },
        )
    } else {
        NumberSliderRow(
            value = current,
            valueRange = range,
            steps = config.steps,
            valueText = { withUnit(formatDecimal(it), unit) },
            onValueChange = { store.put(s, it) },
            onEditRequest = { onRequestEdit(floatInputRequest(node, current, store)) },
        )
    }
}

@Composable
private fun CustomWidgetScope.StringInputRow() {
    val s = node.sources[0] as StringKey
    val current by store.state(s)
    ValueRow(
        value = current,
        title = title,
        summary = summary,
        enabled = enabled,
        shapes = shapes,
        onEdit = { onRequestEdit(stringInputRequest(node, current, store)) },
    )
}

@Composable
private fun CustomWidgetScope.StringDropdownRow() {
    val context = LocalContext.current
    val s = node.sources[0] as StringKey
    val current by store.state(s)
    val options = (node.config as StringFieldConfig).options.orEmpty()
    val index = options.indexOfFirst { it.value == current }.coerceAtLeast(0)
    SegmentedDropdownItem(
        title = title,
        summary = summary,
        items = options.map { it.label.resolve(context) },
        selectedIndex = index,
        enabled = enabled,
        onItemSelected = { i -> options.getOrNull(i)?.let { store.put(s, it.value) } },
    )
}

@Composable
private fun CustomWidgetScope.RangeRow() {
    when (val config = node.config) {
        is IntFieldConfig -> {
            val range = config.range ?: return
            val unitSuffix = config.unit?.let { " " + it.resolve() } ?: ""
            val minSource = node.sources[0] as IntKey
            val maxSource = node.sources[1] as IntKey
            val curMin by store.state(minSource)
            val curMax by store.state(maxSource)
            RangeSliderRow(
                startValue = curMin.toFloat(),
                endValue = curMax.toFloat(),
                valueRange = range.first.toFloat()..range.last.toFloat(),
                steps = intSliderSteps(range, config.step),
                valueText = { formatLong(it.roundToInt().toLong()) },
                unitSuffix = unitSuffix,
                onValueChange = { lo, hi ->
                    store.put(minSource, lo.roundToInt())
                    store.put(maxSource, hi.roundToInt())
                },
                onEditRequest = { onRequestRangeEdit(intRangeRequest(node, curMin, curMax, store)) },
            )
        }

        is LongFieldConfig -> {
            val range = config.longRange ?: return
            val unitSuffix = config.unit?.let { " " + it.resolve() } ?: ""
            val minSource = node.sources[0] as LongKey
            val maxSource = node.sources[1] as LongKey
            val curMin by store.state(minSource)
            val curMax by store.state(maxSource)
            RangeSliderRow(
                startValue = curMin.toFloat(),
                endValue = curMax.toFloat(),
                valueRange = range.first.toFloat()..range.last.toFloat(),
                steps = longSliderSteps(range, config.longStep),
                valueText = { formatLong(it.roundToLong()) },
                unitSuffix = unitSuffix,
                onValueChange = { lo, hi ->
                    store.put(minSource, lo.roundToLong())
                    store.put(maxSource, hi.roundToLong())
                },
                onEditRequest = { onRequestRangeEdit(longRangeRequest(node, curMin, curMax, store)) },
            )
        }

        is FloatFieldConfig -> {
            val range = config.floatRange ?: return
            val unitSuffix = config.unit?.let { " " + it.resolve() } ?: ""
            val minSource = node.sources[0] as FloatKey
            val maxSource = node.sources[1] as FloatKey
            val curMin by store.state(minSource)
            val curMax by store.state(maxSource)
            RangeSliderRow(
                startValue = curMin,
                endValue = curMax,
                valueRange = range,
                steps = config.steps,
                valueText = { formatDecimal(it) },
                unitSuffix = unitSuffix,
                onValueChange = { lo, hi ->
                    store.put(minSource, lo)
                    store.put(maxSource, hi)
                },
                onEditRequest = { onRequestRangeEdit(floatRangeRequest(node, curMin, curMax, store)) },
            )
        }

        else -> Unit
    }
}

@Composable
private fun CustomWidgetScope.InfoRow() {
    SegmentedNavItem(
        title = title,
        summary = summary,
        enabled = enabled,
        trailing = { InfoGlyph() },
        onClick = { onOpenHelp(node) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomWidgetScope.ColorPickerRow() {
    val source = node.sources[0] as IntKey
    val config = node.config as ColorFieldConfig
    val current by store.state(source)
    var editing by remember { mutableStateOf(false) }

    val displayArgb = if (config.allowAlpha) current else current or 0xFF000000.toInt()
    val hexText = formatArgbHex(displayArgb, config.allowAlpha)

    SegmentedNavItem(
        title = title,
        summary = summary,
        enabled = enabled,
        trailing = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = hexText,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    color = if (enabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    softWrap = false,
                )
                ColorSwatchPreview(
                    argb = displayArgb,
                    allowAlpha = config.allowAlpha,
                    modifier = Modifier
                        .size(24.dp)
                        .alpha(if (enabled) 1f else 0.38f),
                )
            }
        },
        onClick = { if (enabled) editing = true },
    )

    if (editing) {
        val sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
        ColorPickerSheetBreeze(
            title = config.dialogTitle?.resolve() ?: title,
            initialColor = current,
            defaultColor = source.default,
            sheetState = sheetState,
            onDismiss = { editing = false },
            onConfirm = { argb ->
                store.put(source, argb)
                editing = false
            },
            presets = config.presets ?: DefaultColorPickerPresets,
            allowAlpha = config.allowAlpha,
            hexLabel = stringResource(R.string.color_picker_hex_label),
            invalidHexMessage = stringResource(
                if (config.allowAlpha) {
                    R.string.color_picker_hex_alpha_invalid
                } else {
                    R.string.color_picker_hex_invalid
                },
            ),
            resetLabel = stringResource(R.string.input_restore),
            cancelLabel = stringResource(R.string.cancel),
            confirmLabel = stringResource(R.string.done),
        )
    }
}
