package u9521.mioBox

import android.app.Application
import android.os.UserManager
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import u9521.mioBox.config.scopes.PLAYGROUND_SCOPE_ID
import u9521.mioBox.config.scopes.registerAllScopes
import u9521.mioBox.config.scopes.registerPlaygroundScope
import u9521.mioBox.config.store.ConfigStore
import u9521.mioBox.config.store.MemoryConfigBackend
import u9521.mioBox.config.tree.ConfigHost
import u9521.mioBox.config.tree.ConfigTree
import u9521.mioBox.data.repository.SettingsRepository
import u9521.mioBox.data.repository.SettingsRepositoryImpl
import u9521.mioBox.foundation.system.LspServiceManager
import u9521.mioBox.ui.config.widget.validateFieldWidgets

/**
 * Application entry point and pure composition root.
 *
 * Owns [settingsRepository] (local appearance), [configStore] / [configTree] (module config),
 * isolated [playgroundHost], and [lspService] (LSPosed binding lifecycle).
 */
class MIOBoxApp : Application(), ViewModelStoreOwner {

    private val appViewModelStore by lazy { ViewModelStore() }

    /** Single source of persisted appearance settings for every screen. */
    val settingsRepository: SettingsRepository by lazy { SettingsRepositoryImpl(this) }

    /** Reactive config layer. Starts in memory; switches to SP when [lspService] binds. */
    val configStore: ConfigStore = ConfigStore(MemoryConfigBackend())

    /** Configuration node tree. Built once; never rebuilt. */
    val configTree: ConfigTree by lazy { ConfigTree(configStore).registerAllScopes() }

    /** Production configuration host pairing [configTree] and [configStore]. */
    val configHost: ConfigHost by lazy { ConfigHost(configTree, configStore) }

    /** Isolated playground host backed by [MemoryConfigBackend]; never writes to RemotePreferences. */
    val playgroundHost: ConfigHost by lazy {
        val store = ConfigStore(MemoryConfigBackend())
        val tree = ConfigTree(store).registerPlaygroundScope()
        validateFieldWidgets(tree.allLeafNodes())
        ConfigHost(tree, store)
    }

    /** Lifecycle manager for libxposed service binding and RemotePreferences attachment. */
    val lspService = LspServiceManager()

    private fun isUserUnlocked(): Boolean =
        getSystemService(UserManager::class.java)?.isUserUnlocked == true

    override fun onCreate() {
        super.onCreate()
        instance = this
        if (!isUserUnlocked()) return
        validateFieldWidgets(configTree.allLeafNodes())
        if (BuildConfig.DEBUG) playgroundHost
        lspService.start(this, configStore)
    }

    /** Returns the [ConfigHost] owning [scopeId] (isolated playground vs. production host). */
    fun configHostOf(scopeId: String): ConfigHost =
        if (scopeId == PLAYGROUND_SCOPE_ID) playgroundHost else configHost

    override val viewModelStore: ViewModelStore
        get() = appViewModelStore

    companion object {
        lateinit var instance: MIOBoxApp
            private set
    }
}
