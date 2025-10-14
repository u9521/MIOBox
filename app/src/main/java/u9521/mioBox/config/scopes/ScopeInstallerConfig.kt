package u9521.mioBox.config.scopes

import u9521.mioBox.R
import u9521.mioBox.config.dsl.buildConfig
import u9521.mioBox.config.dsl.switch
import u9521.mioBox.config.model.Keys
import u9521.mioBox.config.model.t

/**
 * Package Installer scope configuration.
 * Scope ID: "installer"
 */
val scopeInstallerConfig = buildConfig {

    category(
        key = "cat_installer_features",
        name = R.string.features.t,
    ) {
        switch(
            key = Keys.Installer.hideStoreHint,
            name = R.string.installer_hide_store_hint.t,
        )
        switch(
            key = Keys.Installer.hidePurifySwitch,
            name = R.string.hide_purify_switch.t,
            summary = R.string.hide_purify_switch_summery.t,
        )
        switch(
            key = Keys.Installer.skipApkScan,
            name = R.string.skip_apk_scan.t,
        )
        switch(
            key = Keys.Installer.ctsMode,
            name = R.string.installer_cts_mode.t,
            summary = R.string.installer_cts_mode_tips.t,
        )
    }
}
