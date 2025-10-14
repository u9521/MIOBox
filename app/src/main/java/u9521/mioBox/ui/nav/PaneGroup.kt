package u9521.mioBox.ui.nav

import androidx.navigation3.runtime.NavKey

/** A subject a pane can talk about, plus [MainHost], which is a scene identity rather than a subject. */
enum class PaneGroup {
    /**
     * Identity of the main tab scene, not a pairing group. It belongs in [PaneRoles.hostGroups]
     * only: it says "this route lives in the strip" and never pairs.
     */
    MainHost,
    Scope,

    /** A sub page that sits to the left of a nested sub page. */
    SubPage,
}

/**
 * The two halves of a directed split: adjacent entries pair when the older one's [hostGroups]
 * intersect the newer one's [detailGroups]. An empty set means that direction never holds.
 */
interface PaneRoles {
    /** Groups this route can sit to the left of. */
    val hostGroups: Set<PaneGroup>

    /** Groups this route can sit to the right of. */
    val detailGroups: Set<PaneGroup>
}

/**
 * Pane markers of one route, published as `NavEntry` metadata. A
 * strategy cannot read the route back out of an entry, so this is its only channel.
 */
data class PaneMarkers(
    val hostGroups: Set<PaneGroup>,
    val detailGroups: Set<PaneGroup>,
)

/** Metadata key holding [PaneMarkers]; unused by navigation3 itself. */
const val PANE_MARKERS_KEY: String = "Breeze.Pane.Markers"

/**
 * Metadata key holding the route an entry stands for. Tabs share one content key, so the strip
 * needs this to see that the page at the bottom of the stack changed.
 */
const val PANE_ROUTE_KEY: String = "Breeze.Pane.Route"

/**
 * Pane metadata for this route, or an empty map when it takes no part in a split - which keeps the
 * split scene away from a screen that could only ever show one page.
 *
 * @throws IllegalStateException if [PaneGroup.MainHost] appears in [PaneRoles.detailGroups], which
 *   would pair the route with every main tab.
 */
fun NavKey.paneMarkers(): Map<String, Any> {
    val roles = this as? PaneRoles ?: return emptyMap()
    if (roles.hostGroups.isEmpty() && roles.detailGroups.isEmpty()) return emptyMap()
    if (PaneGroup.MainHost in roles.detailGroups) {
        error(
            "Breeze: ${this::class.simpleName} lists PaneGroup.MainHost in detailGroups, so it " +
                "would pair with every main tab. MainHost belongs in hostGroups only.",
        )
    }
    return mapOf(
        PANE_MARKERS_KEY to PaneMarkers(roles.hostGroups, roles.detailGroups),
        PANE_ROUTE_KEY to this,
    )
}
