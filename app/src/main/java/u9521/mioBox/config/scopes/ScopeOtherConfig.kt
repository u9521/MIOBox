package u9521.mioBox.config.scopes

import u9521.mioBox.R
import u9521.mioBox.config.dsl.buildConfig
import u9521.mioBox.config.dsl.stringInput
import u9521.mioBox.config.dsl.switch
import u9521.mioBox.config.model.DisplayConditions
import u9521.mioBox.config.model.Keys
import u9521.mioBox.config.model.t

/**
 * Other scope configuration.
 * Scope ID: "other"
 *
 * Categories: Permission Controller, NFC Service, App Clone, MTP Service.
 */
val scopeOtherConfig = buildConfig {

    // ─── Permission Controller ───────────────────────────────────
    category(
        key = "cat_other_permission_controller",
        name = R.string.scope_permission_controller.t,
    ) {
        switch(
            key = Keys.Other.allowThirdpartyLauncher,
            name = R.string.allow_thirdparty_launcher.t,
            summary = R.string.allow_thirdparty_launcher_tips.t,
        )
    }

    // ─── NFC Service ─────────────────────────────────────────────
    category(
        key = "cat_other_nfc",
        name = R.string.scope_nfc_service.t,
    ) {
        switch(
            key = Keys.Other.muteNfcSound,
            name = R.string.mute_nfc_sound.t,
        )
    }

    // ─── App Clone ───────────────────────────────────────────────
    category(
        key = "cat_other_doubleapp",
        name = R.string.scope_double_app.t,
    ) {
        switch(
            key = Keys.Other.rmDoubleLowMemoryLimit,
            name = R.string.rm_double_low_memory_limit.t,
            summary = R.string.rm_double_low_memory_limit_tips.t,
        )
        switch(
            key = Keys.Other.doubleAnyApp,
            name = R.string.double_any_app.t,
            summary = R.string.double_any_app_tips.t,
        )
    }

    // ─── MTP Service ─────────────────────────────────────────────
    category(
        key = "cat_other_mtp",
        name = R.string.mtp_service.t,
    ) {
        switch(
            key = Keys.Other.hideMtpCategoryBrowse,
            name = R.string.hide_mtp_category_browse.t,
            summary = R.string.hide_mtp_category_browse_tips.t,
        )
        switch(
            key = Keys.Other.renameMtpStorageRootNameSw,
            name = R.string.rename_mtp_storage_root_name.t,
            summary = R.string.rename_mtp_storage_root_name_tips.t,
        )
        stringInput(
            key = Keys.Other.mtpStorageRootName,
            name = R.string.mtp_storage_root_name.t,
            displayWhen = DisplayConditions.disabledUnless(Keys.Other.renameMtpStorageRootNameSw),
        )
    }
}
