package u9521.mioBox.config.scopes

import u9521.mioBox.R
import u9521.mioBox.config.model.ConfigNode
import u9521.mioBox.config.model.UiText
import u9521.mioBox.config.model.t
import u9521.mioBox.config.tree.ConfigTree

/**
 * Scope metadata: maps scopeId to display info.
 */
data class ScopeInfo(
    val scopeId: String,
    val title: UiText,
    val summary: UiText? = null,
    val nodes: List<ConfigNode>,
    val packageName: String = "",
    /** Packages to force-stop when this scope is stopped; empty falls back to [packageName]. */
    val packageNames: List<String> = emptyList(),
) {
    override fun equals(other: Any?): Boolean {
        return other is ScopeInfo && other.scopeId == this.scopeId
    }

    override fun hashCode(): Int {
        val result = scopeId.hashCode()
        return result
    }
}

/**
 * Packages the «Other» scope force-stops one by one when it is stopped. The scope has no single
 * owning app: its features hook several system components, so each is stopped in turn.
 */
private val OtherScopePackages = listOf(
    "com.android.nfc",                  // NFC service
    "com.zte.cn.doubleapp",             // App Clone
    "cn.nubia.filebrowser",             // MTP service
    "com.android.permissioncontroller", // Permission Controller
)

/**
 * All scopes in the order they should appear on the scope list tab.
 */
val allScopes = listOf(
    ScopeInfo(
        scopeId = "android",
        title = R.string.scope_android.t,
        summary = R.string.scope_android_summary.t,
        nodes = scopeAndroidConfig,
        packageName = "android",
    ),
    ScopeInfo(
        scopeId = "systemui",
        title = R.string.scope_systemui.t,
        summary = R.string.scope_systemui_summary.t,
        nodes = scopeSystemUIConfig,
        packageName = "com.android.systemui",
    ),
    ScopeInfo(
        scopeId = "installer",
        title = R.string.scope_packageinstaller.t,
        nodes = scopeInstallerConfig,
        packageName = "com.android.packageinstaller",
    ),
    ScopeInfo(
        scopeId = "launcher",
        title = R.string.scope_launcher.t,
        nodes = scopeLauncherConfig,
        packageName = "com.zte.mifavor.launcher",
    ),
    ScopeInfo(
        scopeId = "settings",
        title = R.string.scope_system_settings.t,
        nodes = scopeSettingsConfig,
        packageName = "com.android.settings",
    ),
    ScopeInfo(
        scopeId = "systemupdate",
        title = R.string.scope_system_update.t,
        nodes = scopeSystemUpdateConfig,
        packageName = "com.zte.zdm",
    ),
    ScopeInfo(
        scopeId = "other",
        title = R.string.scope_other.t,
        nodes = scopeOtherConfig,
        summary = R.string.scope_other_summary.t,
        packageNames = OtherScopePackages,
    ),
)

/** Scope ID for the isolated playground [ConfigTree] (`miobox://playground`). */
const val PLAYGROUND_SCOPE_ID = "playground"

private val playgroundScope = ScopeInfo(
    scopeId = PLAYGROUND_SCOPE_ID,
    title = R.string.debug_title.t,
    nodes = playgroundConfig,
)

/**
 * Registers all production scope configs into the given [ConfigTree] and calls [ConfigTree.build].
 */
fun ConfigTree.registerAllScopes(): ConfigTree {
    allScopes.forEach { scopeInfo ->
        registerScope(scopeInfo)
    }
    return build()
}

/**
 * Registers the playground scope into an isolated [ConfigTree] and calls [ConfigTree.build].
 */
fun ConfigTree.registerPlaygroundScope(): ConfigTree = registerScope(playgroundScope).build()
