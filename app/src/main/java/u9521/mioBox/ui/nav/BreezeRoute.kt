package u9521.mioBox.ui.nav

import android.os.Parcelable
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation3.runtime.NavKey
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable
import u9521.mioBox.R
import u9521.mioBox.ui.icons.MaterialSymbols

/**
 * Application navigation keys. Adding a main tab requires updating [TabRoute] only: the tab order,
 * labels and icons all derive from the enum.
 */
sealed interface BreezeRoute : NavKey, Parcelable {

    /** One main tab; declaration order is the pager order. */
    @Parcelize
    @Serializable
    enum class TabRoute : BreezeRoute, PaneRoles {
        Home,
        Scope,
        Settings;

        /**
         * Every tab carries [PaneGroup.MainHost], so every tab is owned by the split scene and
         * switching tabs never changes the scene class. A tab also lists the real groups it opens,
         * and only those: giving every tab the same group would let all three open the same detail.
         */
        override val hostGroups: Set<PaneGroup>
            get() = when (this) {
                // Only the scope list tab has a scope list to put a sub page beside.
                Scope -> setOf(PaneGroup.MainHost, PaneGroup.Scope)
                else -> setOf(PaneGroup.MainHost)
            }

        override val detailGroups: Set<PaneGroup> get() = emptySet()

        /** Label resource of this tab. */
        @get:StringRes
        val labelRes: Int
            get() = when (this) {
                Home -> R.string.tab_home
                Scope -> R.string.tab_scope
                Settings -> R.string.tab_settings
            }

        val selectedIcon: ImageVector
            get() = when (this) {
                Home -> MaterialSymbols.Filled.Rounded.Cottage
                Scope -> MaterialSymbols.Filled.Rounded.Extension
                Settings -> MaterialSymbols.Filled.Rounded.Settings
            }

        val unselectedIcon: ImageVector
            get() = when (this) {
                Home -> MaterialSymbols.Rounded.Cottage
                Scope -> MaterialSymbols.Rounded.Extension
                Settings -> MaterialSymbols.Rounded.Settings
            }
    }

    @Parcelize
    @Serializable
    data object About : BreezeRoute

    @Parcelize
    @Serializable
    data object ColorPalette : BreezeRoute

    /** Config DSL playground opened from Settings; hosts [SubPage] in split panes. */
    @Parcelize
    @Serializable
    data class Playground(
        val highlightNodeKey: String? = null,
    ) : BreezeRoute, PaneRoles {
        override val hostGroups: Set<PaneGroup> get() = setOf(PaneGroup.Scope)
        override val detailGroups: Set<PaneGroup> get() = emptySet()
    }

    /**
     * One configuration scope, pushed from the scope list tab. It is both a host (a sub page opens
     * beside it) and a detail of [TabRoute.Scope], which is why [PaneRoles] has a set for each
     * direction.
     *
     * @param highlightNodeKey node a search result pointed at; the page scrolls to it and pulses
     *   its row once. `null` for a plain scope visit, which is the common case.
     */
    @Parcelize
    @Serializable
    data class Scope(
        val scopeId: String,
        val highlightNodeKey: String? = null,
    ) : BreezeRoute, PaneRoles {
        override val hostGroups: Set<PaneGroup> get() = setOf(PaneGroup.Scope)
        override val detailGroups: Set<PaneGroup> get() = setOf(PaneGroup.Scope)
    }

    /**
     * One sub page. It is a detail of a [Scope] (or a parent sub page) and, at the same time, a host
     * for a nested sub page — so a chain of sub pages stays in the split strip instead of collapsing
     * to a full-screen page at the second level.
     */
    @Parcelize
    @Serializable
    data class SubPage(
        val scopeId: String,
        val subPageNodeKey: String,
        /** Node a search result pointed at; the page scrolls to it and pulses its row once. */
        val highlightNodeKey: String? = null,
    ) : BreezeRoute, PaneRoles {
        override val hostGroups: Set<PaneGroup> get() = setOf(PaneGroup.SubPage)
        override val detailGroups: Set<PaneGroup> get() = setOf(PaneGroup.Scope, PaneGroup.SubPage)
    }
}