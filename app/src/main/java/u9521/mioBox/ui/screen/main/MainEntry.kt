package u9521.mioBox.ui.screen.main

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import u9521.mioBox.ui.nav.BreezeRoute
import u9521.mioBox.ui.nav.LocalBreezeNavigator
import u9521.mioBox.ui.nav.isTopRoute
import u9521.mioBox.ui.nav.mainPageRoute
import u9521.mioBox.ui.nav.setPage
import u9521.mioBox.ui.screen.home.HomeEntry
import u9521.mioBox.ui.screen.scopelist.ScopeListEntry
import u9521.mioBox.ui.screen.settings.SettingsEntry
import u9521.mioBox.ui.util.NavTabSpec

/**
 * Skin-agnostic main tab host: resolves tab data, syncs the route with the pager and routes each
 * page to its entry. Swapping the skin replaces the single [MainScreenBreeze] call only.
 */
@Composable
fun MainEntry(
    tabRoute: BreezeRoute.TabRoute,
    pagerState: PagerState,
) {
    val navigator = LocalBreezeNavigator.current
    val tabs = BreezeRoute.TabRoute.entries.map { route ->
        NavTabSpec(
            label = stringResource(route.labelRes),
            selectedIcon = route.selectedIcon,
            unselectedIcon = route.unselectedIcon,
        )
    }

    MainScreenBreeze(
        tabRouteIndex = tabRoute.ordinal,
        tabs = tabs,
        pagerState = pagerState,
        isTopRoute = navigator.isTopRoute(),
        onSelectTab = { navigator.push(mainPageRoute(it)) },
        // Read the stack at call time, not the snapshot passed down as `isTopRoute`: a push
        // landing during the first frame would otherwise be overwritten by a stale page index.
        onSettledPageChanged = { index ->
            if (navigator.isTopRoute()) navigator.setPage(index)
        },
        onBackToHome = { navigator.push(BreezeRoute.TabRoute.Home) },
    ) { pageIndex, _ ->
        when (BreezeRoute.TabRoute.entries[pageIndex]) {
            BreezeRoute.TabRoute.Home -> HomeEntry()
            BreezeRoute.TabRoute.Scope -> ScopeListEntry()
            BreezeRoute.TabRoute.Settings -> SettingsEntry()
        }
    }
}
