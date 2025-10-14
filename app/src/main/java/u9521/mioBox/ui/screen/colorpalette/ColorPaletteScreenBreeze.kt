package u9521.mioBox.ui.screen.colorpalette

import android.annotation.SuppressLint
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import u9521.mioBox.R
import u9521.mioBox.data.ColorMode
import u9521.mioBox.ui.component.breeze.bar.BreezeTopAppBar
import u9521.mioBox.ui.component.breeze.button.BreezeBackButton
import u9521.mioBox.ui.component.breeze.expressive.TonalCard
import u9521.mioBox.ui.component.breeze.list.SegmentedDropdownItem
import u9521.mioBox.ui.component.breeze.list.SegmentedListGroup
import u9521.mioBox.ui.component.breeze.list.SegmentedSwitchItem
import u9521.mioBox.ui.component.breeze.scaffold.BreezeScaffold
import u9521.mioBox.ui.component.breeze.scaffold.BreezeScrollColumn
import u9521.mioBox.ui.icons.MaterialSymbols
import u9521.mioBox.ui.theme.keyColorOptions
import u9521.mioBox.ui.theme.rememberBreezeColorScheme
import u9521.mioBox.ui.util.isRailNavbar
import kotlin.math.roundToInt

private const val MinPageScale = 0.8f
private const val MaxPageScale = 1.1f

/** Theme editor: key color, dark mode, palette style, color spec, blur and page scale. */
@Composable
fun ColorPaletteScreenBreeze(
    state: ColorPaletteUiState,
    actions: ColorPaletteActions,
) {
    val settings = state.settings
    val currentColorMode = settings.colorMode
    val isDark = currentColorMode.isDark || currentColorMode.isSystem && isSystemInDarkTheme()
    val isAmoled = currentColorMode.isAmoled

    BreezeScaffold(
        topBar = {
            BreezeTopAppBar(
                navigationIcon = {
                    BreezeBackButton(
                        onClick = actions.onBack,
                        collapseFraction = scrollBehavior.state.collapsedFraction,
                    )
                },
                title = { Text(stringResource(R.string.settings_theme)) },
            )
        },
    ) { innerPadding ->
        BreezeScrollColumn(
            innerPadding = innerPadding,
            horizontalPadding = 0.dp,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ThemePreviewCard(
                keyColor = settings.keyColor,
                isDark = isDark,
                isAmoled = isAmoled,
                paletteStyle = settings.paletteStyle,
                colorSpec = settings.colorSpec,
            )

            Spacer(modifier = Modifier.height(8.dp))

            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    ColorButtonBreeze(
                        color = Color.Unspecified,
                        isSelected = settings.keyColor == 0,
                        isDark = isDark,
                        isAmoled = isAmoled,
                        paletteStyle = settings.paletteStyle,
                        colorSpec = settings.colorSpec,
                        onClick = { actions.onKeyColorChange(0) },
                    )
                }

                items(keyColorOptions) { color ->
                    ColorButtonBreeze(
                        color = Color(color),
                        isSelected = settings.keyColor == color,
                        isDark = isDark,
                        isAmoled = isAmoled,
                        paletteStyle = settings.paletteStyle,
                        colorSpec = settings.colorSpec,
                        onClick = { actions.onKeyColorChange(color) },
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ColorModeRow(
                    currentColorMode = currentColorMode,
                    onColorModeChange = actions.onColorModeChange,
                )

                SegmentedListGroup(modifier = Modifier.padding(top = 4.dp)) {
                    item(key = "style") {
                        SegmentedDropdownItem(
                            title = stringResource(R.string.settings_color_style),
                            items = state.paletteStyleNames,
                            selectedIndex = state.selectedStyleIndex,
                            onItemSelected = { index ->
                                state.paletteStyles.getOrNull(index)
                                    ?.let(actions.onPaletteStyleChange)
                            },
                            leadingIcon = MaterialSymbols.Filled.Rounded.Style,
                        )
                    }

                    item(key = "spec") {
                        SegmentedDropdownItem(
                            title = stringResource(R.string.settings_color_spec),
                            items = state.colorSpecNames,
                            selectedIndex = state.selectedSpecIndex,
                            onItemSelected = { index ->
                                state.colorSpecs.getOrNull(index)
                                    ?.let(actions.onColorSpecChange)
                            },
                            leadingIcon = MaterialSymbols.Filled.Rounded.DesignServices,
                        )
                    }

                    item(key = "blur") {
                        SegmentedSwitchItem(
                            title = stringResource(R.string.settings_enable_blur),
                            summary = stringResource(R.string.settings_enable_blur_summary),
                            leadingIcon = MaterialSymbols.Rounded.BlurOn,
                            checked = settings.enableBlur,
                            onCheckedChange = actions.onEnableBlurChange,
                        )
                    }
                }

                PageScaleCard(
                    pageScale = settings.pageScale,
                    onPageScaleChange = actions.onPageScaleChange,
                )
            }
        }
    }
}

/** Four-way light/dark toggle; the AMOLED entry shares the dark label and icon family. */
@Composable
private fun ColorModeRow(
    currentColorMode: ColorMode,
    onColorModeChange: (ColorMode) -> Unit,
) {
    val options = listOf(
        ColorMode.SYSTEM to stringResource(R.string.settings_theme_mode_system),
        ColorMode.LIGHT to stringResource(R.string.settings_theme_mode_light),
        ColorMode.DARK to stringResource(R.string.settings_theme_mode_dark),
        ColorMode.DARK_AMOLED to stringResource(R.string.settings_theme_mode_dark),
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { index, (mode, label) ->
            ToggleButton(
                colors = ToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceBright,
                ),
                checked = currentColorMode == mode,
                onCheckedChange = { if (it) onColorModeChange(mode) },
                modifier = Modifier
                    .weight(1f)
                    .semantics { role = Role.RadioButton },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
            ) {
                Icon(
                    imageVector = when (mode) {
                        ColorMode.SYSTEM -> MaterialSymbols.Filled.Rounded.BrightnessAuto
                        ColorMode.LIGHT -> MaterialSymbols.Filled.Rounded.Brightness5
                        ColorMode.DARK -> MaterialSymbols.Filled.Rounded.Brightness2
                        ColorMode.DARK_AMOLED -> MaterialSymbols.Filled.Rounded.Brightness1
                    },
                    contentDescription = label,
                )
            }
        }
    }
}

/**
 * Page-scale slider.
 *
 * Keyed on the range only: `rememberSliderState` keys on the value and drops drags mid-gesture
 * once the persisted setting comes back. The effect syncs non-drag changes.
 */
@Composable
private fun PageScaleCard(
    pageScale: Float,
    onPageScaleChange: (Float) -> Unit,
) {
    val sliderState = remember {
        SliderState(value = pageScale, steps = 0, trackRange = MinPageScale..MaxPageScale)
    }
    LaunchedEffect(pageScale) {
        if (sliderState.value != pageScale) sliderState.value = pageScale
    }

    TonalCard(
        modifier = Modifier.padding(top = 4.dp),
        containerColor = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = MaterialSymbols.Rounded.AspectRatio,
                    contentDescription = stringResource(R.string.settings_page_scale),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_page_scale),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.settings_page_scale_summary),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "${(sliderState.value * 100).roundToInt()}%",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Slider(
                state = sliderState,
                onValueChange = { sliderState.value = it },
                modifier = Modifier.fillMaxWidth(),
                onValueChangeFinished = { onPageScaleChange(sliderState.value) },
            )
        }
    }
}

@SuppressLint("ConfigurationScreenWidthHeight")
@Composable
private fun ThemePreviewCard(
    keyColor: Int,
    isDark: Boolean,
    isAmoled: Boolean,
    paletteStyle: PaletteStyle,
    colorSpec: ColorSpec.SpecVersion,
) {
    val configuration = LocalConfiguration.current
    val screenWidth = configuration.screenWidthDp.toFloat()
    val screenHeight = configuration.screenHeightDp.toFloat()
    val screenRatio = screenWidth / screenHeight
    val useRail = isRailNavbar()

    val colorScheme = rememberBreezeColorScheme(
        seedColor = if (keyColor == 0) Color.Unspecified else Color(keyColor),
        isDark = isDark,
        isAmoled = isAmoled,
        paletteStyle = paletteStyle,
        colorSpec = colorSpec,
    )

    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.4f)
                .aspectRatio(screenRatio),
            color = colorScheme.surfaceContainer,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, color = colorScheme.outlineVariant),
        ) {
            val content: @Composable ColumnScope.() -> Unit = {
                Box(
                    modifier = Modifier
                        .height(if (useRail) 36.dp else 48.dp)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.TopStart,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                start = 12.dp,
                                top = if (useRail) 8.dp else 16.dp,
                                bottom = 8.dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(id = R.string.app_name),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.onSurface,
                        )
                    }
                }

                BoxWithConstraints(modifier = Modifier.weight(1f)) {
                    val showInfoCard = maxHeight >= 72.dp
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TonalCard(
                            containerColor = colorScheme.secondaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp),
                            shape = RoundedCornerShape(8.dp),
                            content = {},
                        )
                        if (showInfoCard) {
                            TonalCard(
                                containerColor = colorScheme.surfaceBright,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                shape = RoundedCornerShape(8.dp),
                                content = {},
                            )
                        }
                    }
                }
            }

            if (useRail) {
                Row {
                    Surface(
                        color = colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(36.dp),
                            verticalArrangement = Arrangement.spacedBy(
                                10.dp,
                                Alignment.CenterVertically,
                            ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                imageVector = MaterialSymbols.Filled.Rounded.Home,
                                contentDescription = null,
                                tint = colorScheme.primary,
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) { content() }
                }
            } else {
                Column {
                    content()

                    Surface(
                        color = colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .height(40.dp)
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(
                                    imageVector = MaterialSymbols.Filled.Rounded.Home,
                                    contentDescription = null,
                                    tint = colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One selectable seed color rendered as the palette it would produce. */
@Composable
private fun ColorButtonBreeze(
    color: Color,
    isSelected: Boolean,
    isDark: Boolean,
    isAmoled: Boolean,
    paletteStyle: PaletteStyle,
    colorSpec: ColorSpec.SpecVersion,
    onClick: () -> Unit,
) {
    val colorScheme = rememberBreezeColorScheme(
        seedColor = color,
        isDark = isDark,
        isAmoled = isAmoled,
        paletteStyle = paletteStyle,
        colorSpec = colorSpec,
    )

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = colorScheme.surfaceContainer,
        modifier = Modifier.size(72.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.size(48.dp)) {
                drawArc(
                    color = colorScheme.primaryContainer,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = true,
                )
                drawArc(
                    color = colorScheme.tertiaryContainer,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = true,
                )
            }

            val scale by animateFloatAsState(targetValue = if (isSelected) 1.1f else 1.0f)
            Box(
                modifier = Modifier.graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
                contentAlignment = Alignment.Center,
            ) {
                AnimatedVisibility(
                    visible = isSelected,
                    enter = fadeIn() + scaleIn(initialScale = 0.8f),
                    exit = fadeOut() + scaleOut(targetScale = 0.8f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .border(2.dp, colorScheme.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(colorScheme.primary, CircleShape),
                        ) {
                            Icon(
                                imageVector = MaterialSymbols.Filled.Rounded.Check,
                                contentDescription = null,
                                tint = colorScheme.onPrimary,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(16.dp),
                            )
                        }
                    }
                }
                AnimatedVisibility(
                    visible = !isSelected,
                    enter = fadeIn() + scaleIn(initialScale = 0.8f),
                    exit = fadeOut() + scaleOut(targetScale = 0.8f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .background(colorScheme.primary, CircleShape),
                    )
                }
            }
        }
    }
}
