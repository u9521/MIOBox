package u9521.mioBox.data.repository

import kotlinx.coroutines.flow.StateFlow
import u9521.mioBox.data.UiSettings

/** Observable appearance settings; every write publishes a new immutable snapshot. */
interface SettingsRepository {
    val settings: StateFlow<UiSettings>

    /** Applies [transform] atomically and persists only the keys it changed. */
    fun update(transform: (UiSettings) -> UiSettings)
}
