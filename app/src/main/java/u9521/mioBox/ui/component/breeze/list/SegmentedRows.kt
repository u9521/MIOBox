package u9521.mioBox.ui.component.breeze.list

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.NativeKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import u9521.mioBox.ui.component.breeze.expressive.ExpressiveSwitch
import u9521.mioBox.ui.component.breeze.menu.BreezeDropdownMenuPopup
import u9521.mioBox.ui.component.common.AppIconImage
import u9521.mioBox.ui.icons.MaterialSymbols
import u9521.mioBox.ui.util.AppIconCache
import u9521.mioBox.ui.util.PopupFeedBack
import u9521.mioBox.ui.util.switchHapticFeedBack

private val RowMinHeight = 72.dp

/**
 * Row colors supplied by the list host, or `null` for the plain segmented surface.
 *
 * A row inside [SegmentedListGroup] inherits nothing; a host that owns its own lazy list (see
 * `ConfigRenderer`) provides per-position colors here instead of rebuilding every row component.
 */
val LocalSegmentedItemColors = compositionLocalOf<ListItemColors?> { null }

/** Reads shapes from [SegmentedListGroup], falling back to a single standalone row. */
@Composable
private fun segmentedRowShapes(): ListItemShapes =
    LocalSegmentedItemShapes.current ?: ListItemDefaults.segmentedShapes(0, 1)

@Composable
private fun segmentedRowColors(): ListItemColors =
    LocalSegmentedItemColors.current
        ?: ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceBright)

private fun Modifier.segmentedRowLayout(): Modifier =
    this.defaultMinSize(minHeight = RowMinHeight)

/** A row that opens another screen. Trailing defaults to a chevron. */
@Composable
fun SegmentedNavItem(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    leadingIcon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    SegmentedListItem(
        onClick = onClick,
        shapes = segmentedRowShapes(),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.segmentedRowLayout(),
        enabled = enabled,
        colors = segmentedRowColors(),
        leadingContent = leadingIcon?.let { icon -> { Icon(icon, contentDescription = null) } },
        supportingContent = summary?.let { text -> { Text(text) } },
        trailingContent = trailing ?: {
            Icon(MaterialSymbols.Filled.Rounded.KeyboardArrowRight, contentDescription = null)
        },
    ) {
        Text(title)
    }
}

/**
 * A [SegmentedNavItem] whose leading content is the launcher icon of [packageName], falling back to
 * this app's own icon when the package is not installed.
 */
@Composable
fun SegmentedAppIconItem(
    title: String,
    packageName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    iconSize: Dp = 48.dp,
) {
    val context = LocalContext.current
    val applicationInfo = remember(packageName, context) {
        AppIconCache.getApplicationInfo(context, packageName)
            ?: AppIconCache.getApplicationInfo(context, context.packageName)
    }
    SegmentedListItem(
        onClick = onClick,
        shapes = segmentedRowShapes(),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.segmentedRowLayout(),
        colors = segmentedRowColors(),
        leadingContent = applicationInfo?.let { info ->
            {
                AppIconImage(
                    applicationInfo = info,
                    label = title,
                    modifier = Modifier
                        .padding(4.dp)
                        .size(iconSize),
                )
            }
        },
        supportingContent = summary?.let { text -> { Text(text) } },
        trailingContent = {
            Icon(MaterialSymbols.Filled.Rounded.KeyboardArrowRight, contentDescription = null)
        },
    ) {
        Text(title)
    }
}

/** A row with a switch; tapping anywhere on the row toggles it. */
@Composable
fun SegmentedSwitchItem(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val haptic = switchHapticFeedBack()
    val interactionSource = remember { MutableInteractionSource() }
    val toggle = {
        haptic(!checked)
        onCheckedChange(!checked)
    }
    SegmentedListItem(
        onClick = toggle,
        shapes = segmentedRowShapes(),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.segmentedRowLayout(),
        enabled = enabled,
        colors = segmentedRowColors(),
        interactionSource = interactionSource,
        leadingContent = leadingIcon?.let { icon -> { Icon(icon, contentDescription = null) } },
        supportingContent = summary?.let { text -> { Text(text) } },
        trailingContent = {
            ExpressiveSwitch(
                checked = checked,
                enabled = enabled,
                onCheckedChange = { onCheckedChange(it) },
            )
        },
    ) {
        Text(title)
    }
}

/** A row that selects one option out of its group. */
@Composable
fun SegmentedRadioItem(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
) {
    val haptic = switchHapticFeedBack()
    SegmentedListItem(
        selected = selected,
        onClick = { haptic(true); onClick() },
        shapes = segmentedRowShapes(),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.segmentedRowLayout(),
        enabled = enabled,
        colors = segmentedRowColors(),
        leadingContent = {
            RadioButton(selected = selected, onClick = null, enabled = enabled)
        },
        supportingContent = summary?.let { text -> { Text(text) } },
    ) {
        Text(title)
    }
}

/** A row whose value is picked from [items]; the current value sits at the trailing edge. */
@Composable
fun SegmentedDropdownItem(
    title: String,
    items: List<String>,
    selectedIndex: Int,
    onItemSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val safeIndex = if (items.isEmpty()) -1 else selectedIndex.coerceIn(0, items.lastIndex)
    SegmentedMenuRow(
        title = title,
        modifier = modifier,
        summary = summary,
        leadingIcon = leadingIcon,
        enabled = enabled,
        selectedText = if (safeIndex >= 0) items[safeIndex] else null,
        menuContent = { dismissMenu ->
            DropdownMenuGroup(shapes = MenuDefaults.groupShapes()) {
                items.forEachIndexed { index, label ->
                    SelectableDropdownMenuItem(
                        selected = index == safeIndex,
                        onClick = {
                            if (index in items.indices) onItemSelected(index)
                            dismissMenu()
                        },
                        text = { Text(label) },
                        shapes = MenuDefaults.itemShape(index, items.size),
                        selectedLeadingIcon = {
                            Icon(
                                MaterialSymbols.Filled.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(MenuDefaults.LeadingIconSize),
                            )
                        },
                    )
                }
            }
        },
    )
}

/** Row that opens a popup menu anchored at the press coordinates. */
@Composable
fun SegmentedMenuRow(
    title: String,
    menuContent: @Composable ColumnScope.(dismissMenu: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    selectedText: String? = null,
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    var pressPoint by remember { mutableStateOf(Offset.Zero) }
    val interactionSource = remember { MutableInteractionSource() }
    val dismissMenu = { expanded = false }
    val openAt = { point: Offset ->
        pressPoint = point
        expanded = true
    }
    Box(
        modifier = modifier
            .clip(segmentedRowShapes().shape)
            .indication(interactionSource, LocalIndication.current)
            .focusable(enabled = enabled, interactionSource = interactionSource)
            .semantics {
                role = Role.Button
                if (!enabled) disabled()
                onClick {
                    openAt(Offset.Zero)
                    true
                }
            }
            .onKeyEvent { event ->
                if (!enabled) return@onKeyEvent false
                val isEnter = event.key == Key.Enter ||
                    event.key == Key.NumPadEnter ||
                    event.nativeKeyEvent.keyCode == NativeKeyEvent.KEYCODE_DPAD_CENTER
                if (event.type == KeyEventType.KeyUp && isEnter) {
                    openAt(Offset.Zero)
                    true
                } else {
                    false
                }
            },
    ) {
        // Apply minHeight to SegmentedListItem rather than the outer Box so content centers vertically.
        SegmentedListItem(
            modifier = Modifier.segmentedRowLayout(),
            shapes = segmentedRowShapes(),
            verticalAlignment = Alignment.CenterVertically,
            enabled = enabled,
            colors = segmentedRowColors(),
            leadingContent = leadingIcon?.let { icon -> { Icon(icon, contentDescription = null) } },
            supportingContent = summary?.let { text -> { Text(text) } },
            trailingContent = selectedText?.let { value ->
                {
                    Text(
                        text = value,
                        textAlign = TextAlign.End,
                        color = if (enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            },
        ) {
            Text(title)
        }
        if (enabled) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = { point ->
                                val press = PressInteraction.Press(point)
                                interactionSource.emit(press)
                                val released = tryAwaitRelease()
                                if (released) {
                                    interactionSource.emit(PressInteraction.Release(press))
                                } else {
                                    interactionSource.emit(PressInteraction.Cancel(press))
                                }
                            },
                            onTap = { point -> openAt(point) },
                        )
                    },
            )
        }
        Box(modifier = Modifier.offset { IntOffset(pressPoint.x.toInt(), pressPoint.y.toInt()) }) {
            BreezeDropdownMenuPopup(expanded = expanded, onDismissRequest = dismissMenu) {
                PopupFeedBack()
                menuContent(dismissMenu)
            }
        }
    }
}

/** Slider row displaying the formatted current value above the track. */
@Composable
fun SegmentedSliderItem(
    title: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    valueText: (Float) -> String = { it.toString() },
    onValueChangeFinished: () -> Unit = {},
    enabled: Boolean = true,
) {
    val colors = segmentedRowColors()
    // Key on steps/valueRange only; rememberSliderState keys on value and drops drags mid-gesture.
    val sliderState = remember(steps, valueRange) {
        SliderState(value = value, steps = steps, trackRange = valueRange)
    }
    LaunchedEffect(value) {
        if (sliderState.value != value) sliderState.value = value
    }
    SegmentedListItem(
        shapes = segmentedRowShapes(),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.segmentedRowLayout(),
        enabled = enabled,
        colors = colors,
        supportingContent = supportingText?.let { text -> { Text(text) } },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = title, modifier = Modifier.weight(1f))
                Text(
                    text = valueText(sliderState.value),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.supportingContentColor,
                )
            }
            Slider(
                state = sliderState,
                onValueChange = { onValueChange(it) },
                onValueChangeFinished = onValueChangeFinished,
                enabled = enabled,
            )
        }
    }
}
