package u9521.mioBox.ui.nav

import androidx.navigation3.runtime.NavKey

/**
 * Shared `contentKey` for all [BreezeRoute.TabRoute] entries so navigation3 treats all tabs
 * as a single scene without running a scene transition when switching tabs.
 */
const val BreezeMainHostContentKey: String = "Breeze.MainHost"

/** The pager page this route shows, or `null` for anything that is not a page route. */
fun BreezeRoute.mainPageIndex(): Int? =
    BreezeRoute.TabRoute.entries.indexOf(this).takeIf { it >= 0 }

/** The route that shows [index] as the page. */
fun mainPageRoute(index: Int): BreezeRoute {
    return BreezeRoute.TabRoute.entries[index.coerceIn(0, BreezeRoute.TabRoute.entries.lastIndex)]
}

/** True if this key is one of the pages, i.e. a route that owns the whole back stack. */
internal fun NavKey.isMainPage(): Boolean = this is BreezeRoute.TabRoute

/** The page the top of the back stack is bound to, or `null` if it is not a page route. */
fun BreezeNavigator.currentPageIndex(): Int? = (current() as? BreezeRoute.TabRoute)?.mainPageIndex()

/** True when the top of the back stack is a [BreezeRoute.TabRoute]. */
fun BreezeNavigator.isTopRoute(): Boolean = currentPageIndex() != null

/** Syncs the back stack to the tab at [index] after a pager swipe settles. */
fun BreezeNavigator.setPage(index: Int) {
    push(mainPageRoute(index))
}
