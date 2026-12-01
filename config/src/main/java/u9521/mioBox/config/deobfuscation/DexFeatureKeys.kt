package u9521.mioBox.config.deobfuscation

import u9521.mioBox.config.model.Keys
import u9521.mioBox.config.model.PrefKey

/** Maps a config source key to the DexKit queryId(s) the feature depends on. */
object DexFeatureKeys {
    // MockDeviceInfo relies on both the MO read dispatch and legacy SyncML send methods.
    private val MOCK_SYNC_QUERIES = listOf(
        DexQueries.ZDM_MO_DISPATCH,
        DexQueries.ZDM_LEGACY_SYNCML_SEND,
    )

    private val map: Map<String, List<String>> = buildMap {
        put(Keys.Android.removeWindowReplyCountRestriction.name, listOf(DexQueries.RECOMMEND_WR_ICON_LIMIT))
        put(Keys.Launcher.forceShowBlacklistApps.name, listOf(DexQueries.LAUNCHER_UNHIDE_BLACKLIST))
        put(Keys.Launcher.allowRemoveMinorsIcon.name, listOf(DexQueries.LAUNCHER_ALLOW_REMOVE_MINORS))
        put(Keys.Launcher.restoreAssistantGesture.name, listOf(DexQueries.LAUNCHER_ASSIST_GATE))
        put(Keys.Other.allowThirdpartyLauncher.name, listOf(DexQueries.PERMCTRL_THIRDPARTY_LAUNCHER))
        put(Keys.SystemUI.networkSpeedRefreshSpeed.name, listOf(DexQueries.SYSTEMUI_NETSPEED_RUNNER))
        put(
            Keys.SystemUpdate.logInfo.name,
            listOf(DexQueries.ZDM_LOG_HTTP_EXEC, DexQueries.ZDM_LEGACY_SYNCML_SEND),
        )

        listOf<PrefKey<*>>(
            Keys.SystemUpdate.mockModelSw, Keys.SystemUpdate.mockModel,
            Keys.SystemUpdate.mockManufactureSw, Keys.SystemUpdate.mockManufacture,
            Keys.SystemUpdate.mockImeiSw, Keys.SystemUpdate.mockImei,
            Keys.SystemUpdate.mockLocalSw, Keys.SystemUpdate.mockLocal,
            Keys.SystemUpdate.mockSignSw, Keys.SystemUpdate.mockSign,
            Keys.SystemUpdate.mockFingerprintSw, Keys.SystemUpdate.mockFingerprint,
            Keys.SystemUpdate.mockInnerVSw, Keys.SystemUpdate.mockInnerV,
            Keys.SystemUpdate.mockSwvSw, Keys.SystemUpdate.mockSwv,
            Keys.SystemUpdate.mockCorrelatorSw, Keys.SystemUpdate.mockCorrelator,
            Keys.SystemUpdate.mockErrcodeSw, Keys.SystemUpdate.mockErrcode,
            Keys.SystemUpdate.mockAutoUpdateSw, Keys.SystemUpdate.mockAutoUpdate,
            Keys.SystemUpdate.mockDownloadTimeSw, Keys.SystemUpdate.mockDownloadTime,
            Keys.SystemUpdate.mockUpdateTimeSw, Keys.SystemUpdate.mockUpdateTime,
            Keys.SystemUpdate.mockAutoUpdateTimeSw, Keys.SystemUpdate.mockAutoUpdateTime,
        ).forEach { put(it.name, MOCK_SYNC_QUERIES) }
    }

    fun queriesFor(key: PrefKey<*>): List<String> = map[key.name] ?: emptyList()

    fun queriesFor(key: String): List<String> = map[key] ?: emptyList()
}
