package u9521.mioBox.ui.component.breeze.sheet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import u9521.mioBox.ui.component.breeze.overlay.BreezeOverlaySheet
import u9521.mioBox.ui.icons.MaterialSymbols
import u9521.mioBox.ui.util.keyDownFeedBack
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Default preset swatches offered by [ColorPickerSheetBreeze]. */
val DefaultColorPickerPresets: List<Int> = listOf(
    0xFFFFD90E.toInt(),
    0xFFC7A904.toInt(),
    0xFF29CC88.toInt(),
    0xFF00E5FF.toInt(),
    0xFF2979FF.toInt(),
    0xFFFF5252.toInt(),
    0xFFFF9100.toInt(),
    0xFFE040FB.toInt(),
    0xFFFFFFFF.toInt(),
    0xFF212121.toInt(),
)

/** Formats [argb] as uppercase `#RRGGBB` or `#AARRGGBB` when [includeAlpha] is true. */
fun formatArgbHex(argb: Int, includeAlpha: Boolean = false): String =
    if (includeAlpha) {
        String.format(Locale.ROOT, "#%08X", argb)
    } else {
        String.format(Locale.ROOT, "#%06X", argb and 0xFFFFFF)
    }

/** Circular color preview swatch with a checkerboard backing when [allowAlpha] is true. */
@Composable
fun ColorSwatchPreview(
    argb: Int,
    allowAlpha: Boolean,
    modifier: Modifier = Modifier,
) {
    val outlineColor = MaterialTheme.colorScheme.outline
    val swatchPath = remember { Path() }
    // Keep fill bounded at the stroke centerline so AA pixels cannot bleed past the outer border.
    Canvas(modifier = modifier) {
        val outerRadius = size.minDimension / 2f
        if (outerRadius <= 0f) return@Canvas

        val strokePx = SwatchBorderWidth.toPx()
        val midRadius = (outerRadius - strokePx / 2f).coerceAtLeast(0f)
        if (midRadius > 0f) {
            if (allowAlpha) {
                val swatchRect = Rect(center = center, radius = midRadius)
                swatchPath.reset()
                swatchPath.addOval(swatchRect)
                clipPath(swatchPath) {
                    drawColorCheckerboard(
                        cellSize = 4.dp,
                        origin = swatchRect.topLeft,
                        areaSize = swatchRect.size,
                    )
                    drawCircle(
                        color = Color(argb),
                        radius = midRadius,
                        center = center,
                    )
                }
            } else {
                drawCircle(
                    color = Color(argb),
                    radius = midRadius,
                    center = center,
                )
            }
        }
        if (strokePx > 0f) {
            drawCircle(
                color = outlineColor,
                radius = midRadius,
                center = center,
                style = Stroke(width = strokePx),
            )
        }
    }
}

/**
 * Modal bottom sheet color picker built on [BreezeOverlaySheet].
 *
 * Provides a 2D saturation-value panel, hue spectrum bar, optional alpha bar, editable hex
 * input, preset swatches, and reset/cancel/confirm actions.
 */
@Composable
fun ColorPickerSheetBreeze(
    title: String,
    initialColor: Int,
    defaultColor: Int,
    sheetState: SheetState,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
    presets: List<Int> = DefaultColorPickerPresets,
    allowAlpha: Boolean = false,
    hexLabel: String = "HEX",
    invalidHexMessage: String = "Invalid hex color",
    resetLabel: String = "Reset",
    cancelLabel: String = "Cancel",
    confirmLabel: String = "OK",
) {
    val scope = rememberCoroutineScope()
    val kdFeedback = keyDownFeedBack()

    val normalizedInitial = remember(initialColor, allowAlpha) {
        normalizeArgb(initialColor, allowAlpha)
    }
    val normalizedDefault = remember(defaultColor, allowAlpha) {
        normalizeArgb(defaultColor, allowAlpha)
    }
    val presetOptions = remember(presets, normalizedDefault, allowAlpha) {
        val distinctPresets = presets.map { normalizeArgb(it, allowAlpha) }.distinct()
        if (normalizedDefault in distinctPresets) {
            distinctPresets
        } else {
            listOf(normalizedDefault) + distinctPresets
        }
    }

    val initialHsva = remember(normalizedInitial, allowAlpha) {
        argbToHsva(normalizedInitial, allowAlpha)
    }

    var selectedArgb by remember(normalizedInitial, allowAlpha) {
        mutableIntStateOf(normalizedInitial)
    }
    var hue by remember(normalizedInitial, allowAlpha) {
        mutableFloatStateOf(initialHsva.hue)
    }
    var saturation by remember(normalizedInitial, allowAlpha) {
        mutableFloatStateOf(initialHsva.saturation)
    }
    var value by remember(normalizedInitial, allowAlpha) {
        mutableFloatStateOf(initialHsva.value)
    }
    var alpha by remember(normalizedInitial, allowAlpha) {
        mutableFloatStateOf(initialHsva.alpha)
    }
    var hexText by remember(normalizedInitial, allowAlpha) {
        mutableStateOf(formatArgbHex(normalizedInitial, allowAlpha))
    }
    var isHexValid by remember(normalizedInitial, allowAlpha) {
        mutableStateOf(true)
    }
    var closing by remember { mutableStateOf(false) }

    fun applyArgb(argb: Int, updateHex: Boolean) {
        val normalized = normalizeArgb(argb, allowAlpha)
        val hsva = argbToHsva(normalized, allowAlpha)
        selectedArgb = normalized
        hue = hsva.hue
        saturation = hsva.saturation
        value = hsva.value
        alpha = hsva.alpha
        if (updateHex) {
            hexText = formatArgbHex(normalized, allowAlpha)
            isHexValid = true
        }
    }

    fun updateHsva(
        newHue: Float = hue,
        newSaturation: Float = saturation,
        newValue: Float = value,
        newAlpha: Float = alpha,
    ) {
        val clampedHue = newHue.coerceIn(0f, 360f)
        val clampedSaturation = newSaturation.coerceIn(0f, 1f)
        val clampedValue = newValue.coerceIn(0f, 1f)
        val clampedAlpha = if (allowAlpha) newAlpha.coerceIn(0f, 1f) else 1f
        hue = clampedHue
        saturation = clampedSaturation
        value = clampedValue
        alpha = clampedAlpha
        val argb = hsvaToArgb(clampedHue, clampedSaturation, clampedValue, clampedAlpha)
        selectedArgb = argb
        hexText = formatArgbHex(argb, allowAlpha)
        isHexValid = true
    }

    BreezeOverlaySheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            HeaderRow(
                title = title,
                selectedArgb = selectedArgb,
                allowAlpha = allowAlpha,
            )

            SaturationValuePanel(
                hue = hue,
                saturation = saturation,
                value = value,
                onChange = { s, v -> updateHsva(newSaturation = s, newValue = v) },
            )

            HueSliderBar(
                hue = hue,
                onChange = { h -> updateHsva(newHue = h) },
            )

            if (allowAlpha) {
                AlphaSliderBar(
                    opaqueColor = Color(hsvaToArgb(hue, saturation, value, 1f)),
                    alpha = alpha,
                    onChange = { a -> updateHsva(newAlpha = a) },
                )
            }

            OutlinedTextField(
                value = hexText,
                onValueChange = { input ->
                    hexText = input
                    val parsed = parseHexColor(input, allowAlpha)
                    isHexValid = parsed != null
                    if (parsed != null) {
                        applyArgb(parsed, updateHex = false)
                    }
                },
                label = { Text(hexLabel) },
                singleLine = true,
                isError = !isHexValid,
                supportingText = if (!isHexValid) {
                    { Text(invalidHexMessage) }
                } else {
                    null
                },
                textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            PresetSwatchRow(
                presets = presetOptions,
                selectedArgb = selectedArgb,
                allowAlpha = allowAlpha,
                onSelect = { preset ->
                    kdFeedback()
                    applyArgb(preset, updateHex = true)
                },
            )

            ActionButtonRow(
                resetLabel = resetLabel,
                cancelLabel = cancelLabel,
                confirmLabel = confirmLabel,
                resetEnabled = selectedArgb != normalizedDefault || !isHexValid,
                confirmEnabled = isHexValid && !closing,
                cancelEnabled = !closing,
                onReset = {
                    kdFeedback()
                    applyArgb(normalizedDefault, updateHex = true)
                },
                onCancel = {
                    if (!closing) {
                        kdFeedback()
                        closing = true
                        scope.launch {
                            try {
                                sheetState.hide()
                                onDismiss()
                            } finally {
                                closing = false
                            }
                        }
                    }
                },
                onConfirm = {
                    if (isHexValid && !closing) {
                        kdFeedback()
                        closing = true
                        val confirmedColor = selectedArgb
                        scope.launch {
                            try {
                                sheetState.hide()
                                onConfirm(confirmedColor)
                            } finally {
                                closing = false
                            }
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun HeaderRow(
    title: String,
    selectedArgb: Int,
    allowAlpha: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Row(
                modifier = Modifier.padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ColorSwatchPreview(
                    argb = selectedArgb,
                    allowAlpha = allowAlpha,
                    modifier = Modifier.size(24.dp),
                )
                Text(
                    text = formatArgbHex(selectedArgb, allowAlpha),
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SaturationValuePanel(
    hue: Float,
    saturation: Float,
    value: Float,
    onChange: (saturation: Float, value: Float) -> Unit,
) {
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val pureHueColor = remember(hue) { Color(hsvaToArgb(hue, 1f, 1f, 1f)) }
    val thumbFillColor = remember(hue, saturation, value) {
        Color(hsvaToArgb(hue, saturation, value, 1f))
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
            .trackPointer { offset, size ->
                val thumbInsetPx = PickerThumbRadius.toPx()
                val panelWidth = (size.width - thumbInsetPx * 2f).coerceAtLeast(1f)
                val s = ((offset.x - thumbInsetPx) / panelWidth).coerceIn(0f, 1f)
                val v = (1f - offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                onChange(s, v)
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val thumbInsetPx = PickerThumbRadius.toPx()
            val panelWidth = (size.width - thumbInsetPx * 2f).coerceAtLeast(1f)
            val cornerRadius = CornerRadius(PanelCornerRadius.toPx())
            val panelPath = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = thumbInsetPx,
                        top = 0f,
                        right = thumbInsetPx + panelWidth,
                        bottom = size.height,
                        cornerRadius = cornerRadius,
                    ),
                )
            }
            clipPath(panelPath) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.White, pureHueColor),
                        startX = thumbInsetPx,
                        endX = thumbInsetPx + panelWidth,
                    ),
                    topLeft = Offset(thumbInsetPx, 0f),
                    size = Size(panelWidth, size.height),
                )
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black),
                        startY = 0f,
                        endY = size.height,
                    ),
                    topLeft = Offset(thumbInsetPx, 0f),
                    size = Size(panelWidth, size.height),
                )
            }
            drawRoundRect(
                color = outlineColor,
                topLeft = Offset(thumbInsetPx, 0f),
                size = Size(panelWidth, size.height),
                cornerRadius = cornerRadius,
                style = Stroke(width = 1.dp.toPx()),
            )

            val cx = thumbInsetPx + saturation.coerceIn(0f, 1f) * panelWidth
            val cy = ((1f - value.coerceIn(0f, 1f)) * size.height).coerceIn(0f, size.height)
            drawPickerThumb(
                center = Offset(cx, cy),
                fillColor = thumbFillColor,
                radius = thumbInsetPx,
            )
        }
    }
}

@Composable
private fun HueSliderBar(
    hue: Float,
    onChange: (Float) -> Unit,
) {
    val thumbFillColor = remember(hue) { Color(hsvaToArgb(hue, 1f, 1f, 1f)) }

    HorizontalTrackSlider(
        fraction = hue / 360f,
        thumbFillColor = thumbFillColor,
        onFractionChange = { onChange(it * 360f) },
    ) { trackLeft, trackTop, trackWidth, trackHeight, cornerRadius ->
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = HueSpectrumColors,
                startX = trackLeft,
                endX = trackLeft + trackWidth,
            ),
            topLeft = Offset(trackLeft, trackTop),
            size = Size(trackWidth, trackHeight),
            cornerRadius = cornerRadius,
        )
    }
}

@Composable
private fun AlphaSliderBar(
    opaqueColor: Color,
    alpha: Float,
    onChange: (Float) -> Unit,
) {
    val thumbFillColor = opaqueColor.copy(alpha = alpha.coerceIn(0f, 1f))

    HorizontalTrackSlider(
        fraction = alpha,
        thumbFillColor = thumbFillColor,
        onFractionChange = onChange,
    ) { trackLeft, trackTop, trackWidth, trackHeight, cornerRadius ->
        val trackPath = Path().apply {
            addRoundRect(
                RoundRect(
                    left = trackLeft,
                    top = trackTop,
                    right = trackLeft + trackWidth,
                    bottom = trackTop + trackHeight,
                    cornerRadius = cornerRadius,
                ),
            )
        }
        clipPath(trackPath) {
            drawColorCheckerboard(
                cellSize = 6.dp,
                origin = Offset(trackLeft, trackTop),
                areaSize = Size(trackWidth, trackHeight),
            )
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(opaqueColor.copy(alpha = 0f), opaqueColor.copy(alpha = 1f)),
                    startX = trackLeft,
                    endX = trackLeft + trackWidth,
                ),
                topLeft = Offset(trackLeft, trackTop),
                size = Size(trackWidth, trackHeight),
            )
        }
    }
}

@Composable
private fun HorizontalTrackSlider(
    fraction: Float,
    thumbFillColor: Color,
    onFractionChange: (Float) -> Unit,
    drawTrackFill: DrawScope.(
        trackLeft: Float,
        trackTop: Float,
        trackWidth: Float,
        trackHeight: Float,
        cornerRadius: CornerRadius,
    ) -> Unit,
) {
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val clampedFraction = fraction.coerceIn(0f, 1f)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(SliderTouchHeight)
            .trackPointer { offset, size ->
                val thumbRadius = PickerThumbRadius.toPx()
                val usableWidth = (size.width - thumbRadius * 2f).coerceAtLeast(1f)
                val next = ((offset.x - thumbRadius) / usableWidth).coerceIn(0f, 1f)
                onFractionChange(next)
            },
    ) {
        val thumbRadius = PickerThumbRadius.toPx()
        val trackHeight = SliderTrackHeight.toPx()
        val trackTop = (size.height - trackHeight) / 2f
        val trackWidth = (size.width - thumbRadius * 2f).coerceAtLeast(1f)
        val cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)

        drawTrackFill(thumbRadius, trackTop, trackWidth, trackHeight, cornerRadius)
        drawRoundRect(
            color = outlineColor,
            topLeft = Offset(thumbRadius, trackTop),
            size = Size(trackWidth, trackHeight),
            cornerRadius = cornerRadius,
            style = Stroke(width = 1.dp.toPx()),
        )

        val cx = thumbRadius + clampedFraction * trackWidth
        drawPickerThumb(
            center = Offset(cx, size.height / 2f),
            fillColor = thumbFillColor,
            radius = thumbRadius,
        )
    }
}

@Composable
private fun PresetSwatchRow(
    presets: List<Int>,
    selectedArgb: Int,
    allowAlpha: Boolean,
    onSelect: (Int) -> Unit,
) {
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow
    val primaryColor = MaterialTheme.colorScheme.primary

    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 2.dp),
    ) {
        items(items = presets, key = { it }) { presetColor ->
            val isSelected = selectedArgb == presetColor
            val swatchColor = Color(presetColor)
            val checkTint = if (swatchColor.compositeOver(surfaceColor).luminance() > 0.5f) {
                Color.Black
            } else {
                Color.White
            }

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .then(
                        if (isSelected) {
                            Modifier.border(2.dp, primaryColor, CircleShape)
                        } else {
                            Modifier
                        },
                    )
                    .padding(3.dp)
                    .clip(CircleShape)
                    .clickable { onSelect(presetColor) }
                    .semantics { selected = isSelected },
                contentAlignment = Alignment.Center,
            ) {
                ColorSwatchPreview(
                    argb = presetColor,
                    allowAlpha = allowAlpha,
                    modifier = Modifier.fillMaxSize(),
                )
                if (isSelected) {
                    Icon(
                        imageVector = MaterialSymbols.Filled.Rounded.Check,
                        contentDescription = null,
                        tint = checkTint,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionButtonRow(
    resetLabel: String,
    cancelLabel: String,
    confirmLabel: String,
    resetEnabled: Boolean,
    confirmEnabled: Boolean,
    cancelEnabled: Boolean,
    onReset: () -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            onClick = onReset,
            enabled = resetEnabled,
            shapes = ButtonDefaults.shapes(),
        ) {
            Text(resetLabel)
        }
        Spacer(modifier = Modifier.weight(1f))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = onCancel,
                enabled = cancelEnabled,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(cancelLabel)
            }
            Button(
                onClick = onConfirm,
                enabled = confirmEnabled,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(confirmLabel)
            }
        }
    }
}

@Composable
private fun Modifier.trackPointer(
    onPosition: androidx.compose.ui.unit.Density.(Offset, IntSize) -> Unit,
): Modifier {
    val currentOnPosition by rememberUpdatedState(onPosition)
    return pointerInput(Unit) {
        if (size.width <= 0 || size.height <= 0) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            currentOnPosition(down.position, size)
            drag(down.id) { change ->
                change.consume()
                currentOnPosition(change.position, size)
            }
        }
    }
}

private fun DrawScope.drawPickerThumb(
    center: Offset,
    fillColor: Color,
    radius: Float = PickerThumbRadius.toPx(),
) {
    drawCircle(
        color = Color.Black.copy(alpha = 0.35f),
        radius = radius + 1.dp.toPx(),
        center = center,
        style = Stroke(width = 3.dp.toPx()),
    )
    drawCircle(
        color = fillColor,
        radius = radius - 1.dp.toPx(),
        center = center,
    )
    drawCircle(
        color = Color.White,
        radius = radius,
        center = center,
        style = Stroke(width = 2.5.dp.toPx()),
    )
}

/** Draws a light/dark checkerboard grid behind translucent color previews. */
fun DrawScope.drawColorCheckerboard(
    cellSize: Dp = 4.dp,
    origin: Offset = Offset.Zero,
    areaSize: Size = size,
) {
    val cellPx = cellSize.toPx().coerceAtLeast(1f)
    drawRect(
        color = CheckerLight,
        topLeft = origin,
        size = areaSize,
    )
    val cols = kotlin.math.ceil(areaSize.width / cellPx).toInt()
    val rows = kotlin.math.ceil(areaSize.height / cellPx).toInt()
    for (row in 0 until rows) {
        val top = origin.y + row * cellPx
        val cellH = minOf(cellPx, origin.y + areaSize.height - top)
        for (col in 0 until cols) {
            if ((row + col) and 1 == 1) {
                val left = origin.x + col * cellPx
                val cellW = minOf(cellPx, origin.x + areaSize.width - left)
                drawRect(
                    color = CheckerDark,
                    topLeft = Offset(left, top),
                    size = Size(cellW, cellH),
                )
            }
        }
    }
}

private data class Hsva(
    val hue: Float,
    val saturation: Float,
    val value: Float,
    val alpha: Float,
)

private fun normalizeArgb(argb: Int, allowAlpha: Boolean): Int =
    if (allowAlpha) argb else (argb or 0xFF000000.toInt())

private fun argbToHsva(argb: Int, allowAlpha: Boolean): Hsva {
    val r = ((argb ushr 16) and 0xFF) / 255f
    val g = ((argb ushr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min

    val rawHue = when {
        delta == 0f -> 0f
        max == r -> 60f * (((g - b) / delta) % 6f)
        max == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }
    val hue = ((rawHue % 360f) + 360f) % 360f
    val saturation = if (max == 0f) 0f else delta / max
    val alpha = if (allowAlpha) ((argb ushr 24) and 0xFF) / 255f else 1f
    return Hsva(hue = hue, saturation = saturation, value = max, alpha = alpha)
}

private fun hsvaToArgb(hue: Float, saturation: Float, value: Float, alpha: Float): Int {
    val h = ((hue % 360f) + 360f) % 360f
    val s = saturation.coerceIn(0f, 1f)
    val v = value.coerceIn(0f, 1f)
    val c = v * s
    val sector = h / 60f
    val x = c * (1f - abs(sector % 2f - 1f))
    val m = v - c

    val (r1, g1, b1) = when (sector.toInt()) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val ri = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val gi = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val bi = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val ai = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
    return (ai shl 24) or (ri shl 16) or (gi shl 8) or bi
}

private fun parseHexColor(raw: String, allowAlpha: Boolean): Int? {
    val trimmed = raw.trim()
    val hex = if (trimmed.startsWith("#")) trimmed.substring(1) else trimmed
    val validLength = hex.length == 6 || (allowAlpha && hex.length == 8)
    if (!validLength) return null
    if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
    val value = hex.toLongOrNull(16) ?: return null
    return if (hex.length == 6) {
        (0xFF000000L or value).toInt()
    } else {
        value.toInt()
    }
}

private val SwatchBorderWidth = 2.dp
private val PanelCornerRadius = 16.dp
private val SliderTouchHeight = 32.dp
private val SliderTrackHeight = 20.dp
private val PickerThumbRadius = 11.dp
private val CheckerLight = Color(0xFFE6E6E6)
private val CheckerDark = Color(0xFFB8B8B8)
private val HueSpectrumColors = listOf(
    Color(0xFFFF0000),
    Color(0xFFFFFF00),
    Color(0xFF00FF00),
    Color(0xFF00FFFF),
    Color(0xFF0000FF),
    Color(0xFFFF00FF),
    Color(0xFFFF0000),
)
