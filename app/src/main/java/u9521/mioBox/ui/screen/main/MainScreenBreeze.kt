package u9521.mioBox.ui.screen.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import u9521.mioBox.ui.component.breeze.bottombar.BottomBarBreeze
import u9521.mioBox.ui.component.breeze.bottombar.BreezeNavigationLayout
import u9521.mioBox.ui.component.breeze.bottombar.NavigationLayoutType
import u9521.mioBox.ui.component.breeze.bottombar.NavigationRailBreeze
import u9521.mioBox.ui.component.breeze.bottombar.rememberBreezeNavLayoutState
import u9521.mioBox.ui.component.breeze.bottombar.rememberMainPagerState
import u9521.mioBox.ui.component.common.pager.BreezeHorizontalPager
import u9521.mioBox.ui.component.common.pager.rememberBreezePagerOverscroll
import u9521.mioBox.ui.nav.BreezeRoute
import u9521.mioBox.ui.util.NavTabSpec
import u9521.mioBox.ui.util.bottomBarHazeStyle
import u9521.mioBox.ui.util.defaultHazeEffect
import u9521.mioBox.ui.util.isRail
import u9521.mioBox.ui.util.onlyHorizontal
import u9521.mioBox.ui.util.rememberNavigationBarType

/**
 * Breeze skin of the main tab host: navigation bar or rail around the tab pager.
 *
 * Owns the tab-route to pager sync, the back gesture that returns a non-home tab to Home, and the
 * pager itself. The page bodies arrive through [content] so they stay skin-agnostic.
 */
@Composable
fun MainScreenBreeze(
    tabRouteIndex: Int,
    tabs: List<NavTabSpec>,
    pagerState: PagerState,
    isTopRoute: Boolean,
    onSelectTab: (Int) -> Unit,
    onSettledPageChanged: (Int) -> Unit,
    onBackToHome: () -> Unit,
    content: @Composable (pageIndex: Int, isActiveTab: Boolean) -> Unit,
) {
    val navBarType = rememberNavigationBarType()
    val useNavigationRail = navBarType.isRail()
    val mainScreenHazeState = rememberHazeState()
    val navState = rememberBreezeNavLayoutState(
        initialValue = if (useNavigationRail) {
            NavigationLayoutType.SIDE
        } else {
            NavigationLayoutType.BOTTOM
        },
    )

    val mainPagerState = rememberMainPagerState(pagerState = pagerState, animatePageChanges = true)
    // One overscroll state shared by pager drawing and programmatic spring scrolls.
    val pagerOverscroll = rememberBreezePagerOverscroll()
    SideEffect { mainPagerState.overscroll = pagerOverscroll }

    // Route -> pager
    LaunchedEffect(tabRouteIndex) { mainPagerState.animateToPage(tabRouteIndex) }

    // Pager -> route: read `settledPage` (not `currentPage`, which fires on intermediate pages).
    // Guard with `!isNavigating` (keep programmatic scrolls) and `isTopRoute` (predictive back
    // pre-composes the underlying tab).
    val settledPage = pagerState.settledPage
    LaunchedEffect(settledPage) {
        if (!mainPagerState.isNavigating && isTopRoute) onSettledPageChanged(settledPage)
    }

    // Keep the tab highlight in sync during user swipes.
    val currentPage = pagerState.currentPage
    LaunchedEffect(currentPage) { mainPagerState.syncPage() }

    // Back on a non-home tab, or mid tab scroll, returns to Home instead of leaving the app.
    val isPagerBackHandlerEnabled = isTopRoute &&
        (tabRouteIndex != 0 || mainPagerState.selectedPage != 0 || mainPagerState.isNavigating)
    val navEventState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = navEventState,
        isBackEnabled = isPagerBackHandlerEnabled,
        onBackCompleted = onBackToHome,
    )

    LaunchedEffect(navState.targetValue, isTopRoute, useNavigationRail) {
        when {
            !isTopRoute -> navState.hideNavController()
            useNavigationRail -> navState.showRail()
            else -> navState.showBar()
        }
    }

    val isNavVisible = isTopRoute && navState.targetValue != NavigationLayoutType.HIDDEN

    BreezeNavigationLayout(
        state = navState,
        bottomBar = {
            Box(modifier = Modifier.fillMaxWidth()) {
                BottomBarBreeze(
                    tabs = tabs,
                    selectedIndex = mainPagerState.selectedPage,
                    onTabSelected = onSelectTab,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .defaultHazeEffect(mainScreenHazeState, bottomBarHazeStyle()),
                    navBarType = navBarType,
                )
            }
        },
        sideBar = {
            NavigationRailBreeze(
                tabs = tabs,
                selectedIndex = mainPagerState.selectedPage,
                onTabSelected = onSelectTab,
                navBarType = navBarType,
            )
        },
    ) { contentPadding ->
        BreezeHorizontalPager(
            modifier = Modifier
                .hazeSource(mainScreenHazeState)
                .padding(contentPadding.onlyHorizontal()),
            state = pagerState,
            userScrollEnabled = isNavVisible,
            key = { page -> BreezeRoute.TabRoute.entries[page].name },
            overscroll = pagerOverscroll,
        ) { page ->
            content(page, mainPagerState.selectedPage == page)
        }
    }
}
