package u9521.mioBox.config.deobfuscation

/** Stable ids for the precomputed deobfuscation-table queries. */
object DexQueries {
    const val LAUNCHER_UNHIDE_BLACKLIST = "launcher_unhide_blacklist"
    const val LAUNCHER_ALLOW_REMOVE_MINORS = "launcher_allow_remove_minors"
    const val LAUNCHER_ASSIST_GATE = "launcher_assist_gate"
    const val LAUNCHER_ALL_APPS_STATE = "launcher_all_apps_state"
    const val LAUNCHER_STATE_MANAGER_GET_STATE = "launcher_state_manager_get_state"
    const val LAUNCHER_STATE_MANAGER_GET_TARGET_STATE = "launcher_state_manager_get_target_state"
    const val LAUNCHER_STATE_MANAGER_GET_STABLE_STATE = "launcher_state_manager_get_stable_state"
    const val LAUNCHER_ALL_APPS_UPDATE_COLORS = "launcher_all_apps_update_colors"
    const val LAUNCHER_ALL_APPS_ADAPTER_STYLE = "launcher_all_apps_adapter_style"
    const val LAUNCHER_ALL_APPS_ADAPTER_BIND = "launcher_all_apps_adapter_bind"
    const val LAUNCHER_MFV_UTILS_SYSUI_FLAGS = "launcher_mfv_utils_sysui_flags"
    const val LAUNCHER_TEXT_SHADOW_HELPER = "launcher_text_shadow_helper"
    const val LAUNCHER_BUBBLE_TEXT_COLOR_FIELD = "launcher_bubble_text_color_field"
    const val LAUNCHER_BUBBLE_TEXT_COLOR_LIST_FIELD = "launcher_bubble_text_color_list_field"
    const val LAUNCHER_BUBBLE_TEXT_ALPHA_FIELD = "launcher_bubble_text_alpha_field"
    const val PERMCTRL_THIRDPARTY_LAUNCHER = "permctrl_thirdparty_launcher"
    const val SYSTEMUI_NETSPEED_RUNNER = "systemui_netspeed_runner_class"
    const val ZDM_LOG_HTTP_EXEC = "zdm_log_http_exec"

    // MO read dispatch methods: all int a(String, int, byte[]) under com.zte.zdm.mo (name-independent).
    const val ZDM_MO_DISPATCH = "zdm_mo_dispatch"

    // Legacy SyncML report sender: public static String *(SyncML, *) matched by signature and log strings.
    const val ZDM_LEGACY_SYNCML_SEND = "zdm_legacy_syncml_send"

    // Mini-window floating icon limit check in com.zte.recommend: private boolean *(int).
    const val RECOMMEND_WR_ICON_LIMIT = "recommend_wr_icon_limit"
}
