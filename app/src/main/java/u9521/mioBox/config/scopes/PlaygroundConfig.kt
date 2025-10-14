package u9521.mioBox.config.scopes

import u9521.mioBox.config.dsl.buildConfig
import u9521.mioBox.config.dsl.colorPicker
import u9521.mioBox.config.dsl.floatRange
import u9521.mioBox.config.dsl.floatSlider
import u9521.mioBox.config.dsl.info
import u9521.mioBox.config.dsl.intInput
import u9521.mioBox.config.dsl.intRange
import u9521.mioBox.config.dsl.intSlider
import u9521.mioBox.config.dsl.longInput
import u9521.mioBox.config.dsl.longRange
import u9521.mioBox.config.dsl.macEditor
import u9521.mioBox.config.dsl.singleChoice
import u9521.mioBox.config.dsl.stringInput
import u9521.mioBox.config.dsl.switch
import u9521.mioBox.config.model.BoolKey
import u9521.mioBox.config.model.ChoiceOption
import u9521.mioBox.config.model.DisplayConditions
import u9521.mioBox.config.model.FloatKey
import u9521.mioBox.config.model.IntKey
import u9521.mioBox.config.model.LongKey
import u9521.mioBox.config.model.StringKey
import u9521.mioBox.config.model.t

private val debugSwitchKey = BoolKey("debug_switch", default = true)

/**
 * One node per DSL builder, bound to real keys so every control actually reads and writes.
 *
 * Hosted on an isolated `ConfigStore(MemoryConfigBackend())` (never writes to real SP or `RemotePreferences`),
 * so exercising controls here never persists or leaks `debug_` keys into production storage.
 */
val playgroundConfig = buildConfig {

    category(key = "debug_cat_boolean", name = "Boolean".t) {
        switch(
            key = debugSwitchKey,
            name = "Switch".t,
            summary = "Row-wide toggle; tapping anywhere flips it.".t,
        )
        switch(
            key = BoolKey("debug_gated"),
            name = "Gated switch".t,
            summary = "Disabled while \"Switch\" is off.".t,
        ) {
            display(DisplayConditions.disabledUnless(debugSwitchKey))
        }
        switch(
            key = BoolKey("debug_hidden"),
            name = "Conditionally hidden switch".t,
            summary = "Hidden while \"Switch\" is off.".t,
        ) {
            display(DisplayConditions.hiddenUnless(debugSwitchKey))
        }
    }

    category(key = "debug_cat_number", name = "Number".t) {
        intInput(
            key = IntKey("debug_int_input", default = 42),
            name = "Int input".t,
            summary = "Example with a summary: shown under the sheet field.".t,
            range = 0..100,
        )
        intSlider(
            key = IntKey("debug_int_slider", default = 50),
            name = "Int slider".t,
            summary = "Slider with a summary, shown in its sheet.".t,
            range = 0..100,
            step = 5,
        )
        longInput(
            key = LongKey("debug_long_input", default = 1_700_000_000_000L),
            name = "Long input".t,
        )
        floatSlider(
            key = FloatKey("debug_float_slider", default = 0.5f),
            name = "Float slider".t,
            range = 0f..1f,
            steps = 9,
        )
    }

    category(key = "debug_cat_text", name = "Text".t) {
        stringInput(
            key = StringKey("debug_string_input", default = "hello"),
            name = "String input".t,
        )
        stringInput(
            key = StringKey("debug_string_validated", default = "abc"),
            name = "Validated input".t,
            summary = "Rejects anything shorter than three characters.".t,
            validator = { it.length >= 3 },
        )
        singleChoice(
            key = StringKey("debug_single_choice", default = "medium"),
            name = "Single choice".t,
            options = listOf(
                ChoiceOption("low", "Low".t),
                ChoiceOption("medium", "Medium".t),
                ChoiceOption("high", "High".t),
            ),
        )
        macEditor(
            key = StringKey("debug_mac_editor", default = "02:00:00:00:00:00"),
            name = "MAC editor".t,
            summary = "Custom widget: edit a MAC by hand or generate a random one.".t,
        )
    }

    category(key = "debug_cat_range", name = "Ranges".t) {
        intRange(
            key = "debug_int_range",
            minKey = IntKey("debug_int_range_min", default = 60),
            maxKey = IntKey("debug_int_range_max", default = 120),
            name = "Int range".t,
            summary = "Range with a summary, shown below the min/max fields.".t,
            allowedRange = 30..240,
        )
        longRange(
            key = "debug_long_range",
            minKey = LongKey("debug_long_range_min", default = 1_000L),
            maxKey = LongKey("debug_long_range_max", default = 9_000L),
            name = "Long range".t,
            allowedRange = 0L..10_000L,
        )
        floatRange(
            key = "debug_float_range",
            minKey = FloatKey("debug_float_range_min", default = 0.25f),
            maxKey = FloatKey("debug_float_range_max", default = 0.75f),
            name = "Float range".t,
            allowedRange = 0f..1f,
        )
    }

    category(key = "debug_cat_color", name = "Color".t) {
        colorPicker(
            key = IntKey("debug_color_rgb", default = 0xFF4CAF50.toInt()),
            name = "RGB color".t,
            summary = "Opaque #RRGGBB color picker without alpha channel.".t,
            allowAlpha = false,
        )
        colorPicker(
            key = IntKey("debug_color_argb", default = 0xCC2196F3.toInt()),
            name = "ARGB color".t,
            summary = "Color picker with alpha slider and #AARRGGBB hex input.".t,
            allowAlpha = true,
        )
    }

    category(key = "debug_cat_other", name = "Other".t) {
        info(
            key = "debug_info",
            name = "Info node".t,
            summary = "Carries no value; it only exists to be read.".t,
        )
        subPage(
            key = "debug_sub_page",
            name = "Sub page with a master switch".t,
            summary = "Owns its own switch and nests a sub page; nesting only goes through sub pages.".t,
            switchKey = BoolKey("debug_sub_page_switch", default = true),
        ) {
            switch(
                key = BoolKey("debug_sub_child_a"),
                name = "Child A".t,
            )
            switch(
                key = BoolKey("debug_sub_child_b"),
                name = "Child B".t,
            )
            category("debug_sub_page_group") {
                subPage(
                    key = "debug_sub_page_nested",
                    name = "Nested sub page".t,
                    summary = "Opened from inside a sub page; categories never nest, sub pages do.".t,
                ) {
                    category("debug_sub_page_nested_group") {
                        switch(
                            key = BoolKey("debug_nested_switch"),
                            name = "Nested switch".t,
                        )
                        stringInput(
                            key = StringKey("debug_nested_input", default = "deep"),
                            name = "Nested input".t,
                        )
                    }
                    subPage(
                        key = "debug_sub_page_deep",
                        name = "Deeper sub page".t,
                        summary = "Third level — still just a sub page.".t,
                    ) {
                        switch(
                            key = BoolKey("debug_deep_switch"),
                            name = "Deep switch".t,
                        )
                    }
                }
                subPage(
                    key = "debug_sub_page_sibling",
                    name = "Sibling sub page".t,
                    summary = "A second child of the same parent; open it from the parent to swap the detail pane.".t,
                ) {
                    switch(
                        key = BoolKey("debug_sibling_switch"),
                        name = "Sibling switch".t,
                    )
                }
            }
        }
    }
}
