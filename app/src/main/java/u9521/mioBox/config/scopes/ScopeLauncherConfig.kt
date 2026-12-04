package u9521.mioBox.config.scopes

import u9521.mioBox.R
import u9521.mioBox.config.dsl.buildConfig
import u9521.mioBox.config.dsl.switch
import u9521.mioBox.config.model.ApplyEffect
import u9521.mioBox.config.model.Keys
import u9521.mioBox.config.model.NodeMeta
import u9521.mioBox.config.model.t

/**
 * Launcher scope configuration.
 * Scope ID: "launcher"
 */
val scopeLauncherConfig = buildConfig {

    category(
        key = "cat_launcher_features",
        name = R.string.features.t,
    ) {
        switch(
            key = Keys.Launcher.forceSupportResizeActivity,
            name = R.string.launcher_force_support_resize_activity.t,
            summary = R.string.launcher_force_support_resize_activity_tips.t,
        )
        switch(
            key = Keys.Launcher.forceShowBlacklistApps,
            name = R.string.launcher_force_show_blacklist_apps.t,
            summary = R.string.launcher_force_show_blacklist_apps_tips.t,
        )
        switch(
            key = Keys.Launcher.allowRemoveMinorsIcon,
            name = R.string.launcher_allow_remove_minors_icon.t,
            summary = R.string.launcher_allow_remove_minors_icon_tips.t,
        )
        switch(
            key = Keys.Launcher.restoreAssistantGesture,
            name = R.string.launcher_restore_assistant_gesture.t,
            summary = R.string.launcher_restore_assistant_gesture_tips.t,
        )
        switch(
            key = Keys.Launcher.fixPredictiveBackHomeScale,
            name = R.string.launcher_fix_predictive_back_home_scale.t,
            summary = R.string.launcher_fix_predictive_back_home_scale_tips.t,
        )
        switch(
            key = Keys.Launcher.addDrawerScrim,
            name = R.string.launcher_add_drawer_scrim.t,
            summary = R.string.launcher_add_drawer_scrim_tips.t,
            meta = NodeMeta(applyEffect = ApplyEffect.RestartScope),
        )
        switch(
            key = Keys.Launcher.fixThirdPartyRecentsWallpaper,
            name = R.string.launcher_fix_third_party_recents_wallpaper.t,
            summary = R.string.launcher_fix_third_party_recents_wallpaper_tips.t,
            meta = NodeMeta(applyEffect = ApplyEffect.HotReload),
        )
        switch(
            key = Keys.Launcher.hideDefaultHomeInRecents,
            name = R.string.launcher_hide_default_home_in_recents.t,
            summary = R.string.launcher_hide_default_home_in_recents_tips.t,
            meta = NodeMeta(applyEffect = ApplyEffect.HotReload),
        )
    }
}
