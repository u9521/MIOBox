package u9521.mioBox.config.scopes

import u9521.mioBox.R
import u9521.mioBox.config.dsl.buildConfig
import u9521.mioBox.config.dsl.singleChoice
import u9521.mioBox.config.dsl.stringInput
import u9521.mioBox.config.dsl.switch
import u9521.mioBox.config.model.ChoiceOption
import u9521.mioBox.config.model.DisplayConditions
import u9521.mioBox.config.model.Keys
import u9521.mioBox.config.model.NodeMeta
import u9521.mioBox.config.model.t

/**
 * System Update scope configuration.
 * Scope ID: "systemupdate"
 *
 * Features: Block update, log info, and mock device info (SubPage).
 */
val scopeSystemUpdateConfig = buildConfig {

    category(
        key = "cat_sysupdate_features",
        name = R.string.features.t,
    ) {
        switch(
            key = Keys.SystemUpdate.blockUpdate,
            name = R.string.system_update_block_update.t,
            summary = R.string.system_update_block_update_tips.t,
        )
        switch(
            key = Keys.SystemUpdate.logInfo,
            name = R.string.system_update_log_info.t,
            summary = R.string.system_update_log_info_tips.t,
        )

        // Spoof device info — a sub page grouped one switch+value pair per segment. Switch rows
        // carry the field name; value rows share a plain "Value" label. Defaults are the values
        // captured from a real device, so the placeholder doubles as the example.
        subPage(
            key = "subpage_mock_info",
            name = R.string.system_update_mock_info.t,
            meta = NodeMeta(helpNote = R.string.help_note_mock_info.t),
        ) {
            category("subpage_mock_info_group_model") {
                switch(
                    key = Keys.SystemUpdate.mockModelSw,
                    name = R.string.system_update_mock_model.t,
                )
                stringInput(
                    key = Keys.SystemUpdate.mockModel,
                    name = R.string.input_value.t,
                    displayWhen = DisplayConditions.disabledUnless(Keys.SystemUpdate.mockModelSw),
                )
            }

            category("subpage_mock_info_group_manufacture") {
                switch(
                    key = Keys.SystemUpdate.mockManufactureSw,
                    name = R.string.system_update_mock_manufacture.t,
                )
                singleChoice(
                    key = Keys.SystemUpdate.mockManufacture,
                    name = R.string.input_value.t,
                    options = listOf(
                        ChoiceOption("NUBIA", "NUBIA".t),
                        ChoiceOption("ZTE", "ZTE".t),
                    ),
                    displayWhen = DisplayConditions.disabledUnless(Keys.SystemUpdate.mockManufactureSw),
                )
            }

            category("subpage_mock_info_group_imei") {
                switch(
                    key = Keys.SystemUpdate.mockImeiSw,
                    name = R.string.system_update_mock_imei_sw.t,
                )
                stringInput(
                    key = Keys.SystemUpdate.mockImei,
                    name = R.string.input_value.t,
                    validator = { it.matches(Regex("\\d{15}")) },
                    displayWhen = DisplayConditions.disabledUnless(Keys.SystemUpdate.mockImeiSw),
                )
            }

            category("subpage_mock_info_group_local") {
                switch(
                    key = Keys.SystemUpdate.mockLocalSw,
                    name = R.string.system_update_mock_local.t,
                )
                stringInput(
                    key = Keys.SystemUpdate.mockLocal,
                    name = R.string.input_value.t,
                    validator = { it.matches(Regex("^[A-Za-z]{2,3}(_[A-Za-z]{2})?$")) },
                    displayWhen = DisplayConditions.disabledUnless(Keys.SystemUpdate.mockLocalSw),
                )
            }

            category("subpage_mock_info_group_sign") {
                switch(
                    key = Keys.SystemUpdate.mockSignSw,
                    name = R.string.system_update_mock_sign.t,
                )
                stringInput(
                    key = Keys.SystemUpdate.mockSign,
                    name = R.string.input_value.t,
                    multiline = true,
                    displayWhen = DisplayConditions.disabledUnless(Keys.SystemUpdate.mockSignSw),
                )
            }

            category("subpage_mock_info_group_fingerprint") {
                switch(
                    key = Keys.SystemUpdate.mockFingerprintSw,
                    name = R.string.system_update_mock_fingerprint.t,
                )
                stringInput(
                    key = Keys.SystemUpdate.mockFingerprint,
                    name = R.string.input_value.t,
                    multiline = true,
                    displayWhen = DisplayConditions.disabledUnless(Keys.SystemUpdate.mockFingerprintSw),
                )
            }

            category("subpage_mock_info_group_inner_v") {
                switch(
                    key = Keys.SystemUpdate.mockInnerVSw,
                    name = R.string.system_update_mock_inner_v.t,
                )
                stringInput(
                    key = Keys.SystemUpdate.mockInnerV,
                    name = R.string.input_value.t,
                    multiline = true,
                    displayWhen = DisplayConditions.disabledUnless(Keys.SystemUpdate.mockInnerVSw),
                )
            }

            category("subpage_mock_info_group_swv") {
                switch(
                    key = Keys.SystemUpdate.mockSwvSw,
                    name = R.string.system_update_mock_swv.t,
                )
                stringInput(
                    key = Keys.SystemUpdate.mockSwv,
                    name = R.string.input_value.t,
                    multiline = true,
                    displayWhen = DisplayConditions.disabledUnless(Keys.SystemUpdate.mockSwvSw),
                )
            }

            category("subpage_mock_info_group_correlator") {
                switch(
                    key = Keys.SystemUpdate.mockCorrelatorSw,
                    name = R.string.system_update_mock_correlator.t,
                )
                stringInput(
                    key = Keys.SystemUpdate.mockCorrelator,
                    name = R.string.input_value.t,
                    multiline = true,
                    displayWhen = DisplayConditions.disabledUnless(Keys.SystemUpdate.mockCorrelatorSw),
                )
            }

            category("subpage_mock_info_group_errcode") {
                switch(
                    key = Keys.SystemUpdate.mockErrcodeSw,
                    name = R.string.system_update_mock_errcode.t,
                )
                stringInput(
                    key = Keys.SystemUpdate.mockErrcode,
                    name = R.string.input_value.t,
                    validator = { it.matches(Regex("\\d+")) },
                    displayWhen = DisplayConditions.disabledUnless(Keys.SystemUpdate.mockErrcodeSw),
                )
            }

            category("subpage_mock_info_group_autoupdate") {
                switch(
                    key = Keys.SystemUpdate.mockAutoUpdateSw,
                    name = R.string.system_update_mock_autoupdate.t,
                )
                singleChoice(
                    key = Keys.SystemUpdate.mockAutoUpdate,
                    name = R.string.input_value.t,
                    options = listOf(
                        ChoiceOption("true", "True".t),
                        ChoiceOption("false", "False".t),
                    ),
                    displayWhen = DisplayConditions.disabledUnless(Keys.SystemUpdate.mockAutoUpdateSw),
                )
            }

            category("subpage_mock_info_group_download_time") {
                switch(
                    key = Keys.SystemUpdate.mockDownloadTimeSw,
                    name = R.string.system_update_mock_download_time.t,
                )
                stringInput(
                    key = Keys.SystemUpdate.mockDownloadTime,
                    name = R.string.input_value.t,
                    displayWhen = DisplayConditions.disabledUnless(Keys.SystemUpdate.mockDownloadTimeSw),
                )
            }

            category("subpage_mock_info_group_update_time") {
                switch(
                    key = Keys.SystemUpdate.mockUpdateTimeSw,
                    name = R.string.system_update_mock_update_time.t,
                )
                stringInput(
                    key = Keys.SystemUpdate.mockUpdateTime,
                    name = R.string.input_value.t,
                    displayWhen = DisplayConditions.disabledUnless(Keys.SystemUpdate.mockUpdateTimeSw),
                )
            }

            category("subpage_mock_info_group_autoupdate_time") {
                switch(
                    key = Keys.SystemUpdate.mockAutoUpdateTimeSw,
                    name = R.string.system_update_mock_autoupdate_time.t,
                )
                stringInput(
                    key = Keys.SystemUpdate.mockAutoUpdateTime,
                    name = R.string.input_value.t,
                    displayWhen = DisplayConditions.disabledUnless(Keys.SystemUpdate.mockAutoUpdateTimeSw),
                )
            }
        }
    }
}
