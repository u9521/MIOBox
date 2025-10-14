package u9521.mioBox.ui.config.widget

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.RangeSliderState
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import u9521.mioBox.ui.config.TickMinGap

/** Vertical breathing room above and below a slider track inside its row. */
private val SliderVerticalPadding = 8.dp

/** Height of a value row, matching the other default widgets. */
private val SliderRowMinHeight = 72.dp

/**
 * A single-thumb slider row. The whole row is tappable outside the track to open the numeric input
 * sheet; the track itself keeps drag. Tick dots are dropped when they would sit closer than
 * [TickMinGap] apart, but the discrete steps (and snapping) are kept either way.
 */
@Composable
internal fun CustomWidgetScope.NumberSliderRow(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueText: (Float) -> String,
    onValueChange: (Float) -> Unit,
    onEditRequest: () -> Unit,
) {
    val sliderState = remember(steps, valueRange) {
        SliderState(value = value, steps = steps, trackRange = valueRange)
    }
    LaunchedEffect(value) {
        if (sliderState.value != value) sliderState.value = value
    }
    SegmentedListItem(
        onClick = { if (enabled) onEditRequest() },
        shapes = shapes,
        colors = colors,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.defaultMinSize(minHeight = SliderRowMinHeight),
        enabled = enabled,
        supportingContent = summary?.let { text -> { Text(text, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(text = title, modifier = Modifier.weight(1f))
                Text(
                    text = valueText(sliderState.value),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.supportingContentColor,
                )
            }
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val tickGaps = steps + 1
                val showTicks = steps > 0 && tickGaps > 0 && (maxWidth / tickGaps.toFloat()) >= TickMinGap
                Slider(
                    state = sliderState,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = SliderVerticalPadding),
                    track = { state ->
                        if (showTicks) {
                            SliderDefaults.Track(
                                sliderState = state,
                                enabled = enabled,
                                colors = SliderDefaults.colors(),
                            )
                        } else {
                            SliderDefaults.Track(
                                sliderState = state,
                                enabled = enabled,
                                colors = SliderDefaults.colors(),
                                drawTick = { _, _ -> },
                            )
                        }
                    },
                )
            }
        }
    }
}

/**
 * A two-thumb range slider row bound to a min/max source pair. Tapping outside the track opens the
 * two-field range sheet. The track never allows the thumbs to cross, so min can never exceed max.
 */
@Composable
internal fun CustomWidgetScope.RangeSliderRow(
    startValue: Float,
    endValue: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueText: (Float) -> String,
    unitSuffix: String = "",
    onValueChange: (Float, Float) -> Unit,
    onEditRequest: () -> Unit,
) {
    val sliderState = remember(steps, valueRange) {
        RangeSliderState(
            startValue = startValue,
            endValue = endValue,
            steps = steps,
            trackRange = valueRange,
        )
    }
    LaunchedEffect(startValue, endValue) {
        if (sliderState.startValue != startValue) sliderState.startValue = startValue
        if (sliderState.endValue != endValue) sliderState.endValue = endValue
    }
    SegmentedListItem(
        onClick = { if (enabled) onEditRequest() },
        shapes = shapes,
        colors = colors,
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.defaultMinSize(minHeight = SliderRowMinHeight),
        enabled = enabled,
        supportingContent = summary?.let { text -> { Text(text, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(text = title, modifier = Modifier.weight(1f))
                Text(
                    text = valueText(sliderState.startValue) + " .. " + valueText(sliderState.endValue) + unitSuffix,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.supportingContentColor,
                )
            }
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val tickGaps = steps + 1
                val showTicks = steps > 0 && tickGaps > 0 && (maxWidth / tickGaps.toFloat()) >= TickMinGap
                RangeSlider(
                    state = sliderState,
                    onValueChange = { range -> onValueChange(range.start, range.endInclusive) },
                    enabled = enabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = SliderVerticalPadding),
                    track = { state ->
                        if (showTicks) {
                            SliderDefaults.Track(
                                rangeSliderState = state,
                                enabled = enabled,
                                colors = SliderDefaults.colors(),
                            )
                        } else {
                            SliderDefaults.Track(
                                rangeSliderState = state,
                                enabled = enabled,
                                colors = SliderDefaults.colors(),
                                drawTick = { _, _ -> },
                            )
                        }
                    },
                )
            }
        }
    }
}
