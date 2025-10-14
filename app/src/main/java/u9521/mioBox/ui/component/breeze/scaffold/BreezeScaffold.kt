package u9521.mioBox.ui.component.breeze.scaffold

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FabPosition
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarScrollBehavior
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberSearchBarScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import u9521.mioBox.ui.component.breeze.bottombar.BottomBarHeight
import u9521.mioBox.ui.component.breeze.bottombar.LocalNavigationBottomInset
import u9521.mioBox.ui.component.breeze.feedback.BreezeSnackBarHost
import u9521.mioBox.ui.component.breeze.list.BreezeVerticalScrollbar
import u9521.mioBox.ui.theme.LocalEnableBlur
import u9521.mioBox.ui.util.UiMessage
import u9521.mioBox.ui.util.onlyHorizontal

/** State shared by every slot of one [BreezeScaffold]. */
@Stable
class BreezeScaffoldScope internal constructor(
    val scrollBehavior: TopAppBarScrollBehavior,
    val searchBarScrollBehavior: SearchBarScrollBehavior,
    val hazeState: HazeState,
    val snackbarHostState: SnackbarHostState,
)

/**
 * Full-screen Breeze page scaffold managing navigation-bar insets, FAB clearance,
 * [UiMessage] snackbars, and the backdrop [HazeState] shared with top/bottom bars.
 *
 * @param fabLift raises the FAB, snackbar, and bottom padding to clear `BottomBarHeight` on pushed pages.
 * @param fabVisible pair with [fabLift] so hiding the FAB drops its clearance simultaneously.
 * @param message one-shot message to show; [onMessageShown] fires with its id once handled.
 */
@Composable
fun BreezeScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable BreezeScaffoldScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    floatingActionButtonPosition: FabPosition = FabPosition.End,
    fabLift: Boolean = false,
    fabVisible: Boolean = true,
    message: UiMessage? = null,
    onMessageShown: (Long) -> Unit = {},
    scrollBehavior: TopAppBarScrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(),
    // `initialScrollOffsetLimit = 0f` is load-bearing: the default -Float.MAX_VALUE lets a search bar
    // consume pre-scroll on pages without one, silently killing upward scrolling there.
    searchBarScrollBehavior: SearchBarScrollBehavior = SearchBarDefaults.enterAlwaysSearchBarScrollBehavior(
        scrollState = rememberSearchBarScrollState(initialScrollOffsetLimit = 0f),
    ),
    hazeState: HazeState = rememberHazeState(),
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    snackbarHost: @Composable (SnackbarHostState) -> Unit = { BreezeSnackBarHost(hostState = it) },
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    contentColor: Color = contentColorFor(containerColor),
    contentWindowInsets: WindowInsets = ScaffoldDefaults.contentWindowInsets,
    content: @Composable BreezeScaffoldScope.(PaddingValues) -> Unit,
) {
    val scope = remember(scrollBehavior, searchBarScrollBehavior, hazeState, snackbarHostState) {
        BreezeScaffoldScope(scrollBehavior, searchBarScrollBehavior, hazeState, snackbarHostState)
    }

    // Union instead of consume: a tab page must clear the floating bar, and every page must still
    // clear the system navigation bar that the bar overlays. Union takes the larger inset per edge,
    // so the floating bar and the system bar cannot double-count.
    val navigationInset = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()
    val pageInsets = contentWindowInsets.union(
        WindowInsets(bottom = LocalNavigationBottomInset.current),
    )
    val pageBottomInset = pageInsets.asPaddingValues().calculateBottomPadding()

    // Clear BottomBarHeight + system navigation bar; add only the shortfall to pageBottomInset.
    val liftTarget = BottomBarHeight + navigationInset
    val liftAmount = if (fabLift && fabVisible) {
        (liftTarget - pageBottomInset).coerceAtLeast(0.dp)
    } else {
        0.dp
    }
    // Animate the inset so FAB, snackbar, and content padding stay aligned; critically damped to
    // prevent negative lift.
    val animatedLift by animateDpAsState(
        targetValue = liftAmount,
        animationSpec = spring(dampingRatio = 1f, stiffness = 400f),
        label = "FabLift",
    )
    val effectiveInsets = if (animatedLift > 0.dp) {
        pageInsets.add(WindowInsets(bottom = animatedLift))
    } else {
        pageInsets
    }

    if (message != null) {
        LaunchedEffect(message.id) {
            val result = snackbarHostState.showSnackbar(
                message = message.text,
                actionLabel = message.actionLabel,
            )
            if (result == SnackbarResult.ActionPerformed) message.onAction?.invoke()
            onMessageShown(message.id)
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .nestedScroll(searchBarScrollBehavior.nestedScrollConnection),
        topBar = { scope.topBar() },
        bottomBar = bottomBar,
        snackbarHost = { snackbarHost(snackbarHostState) },
        floatingActionButton = floatingActionButton,
        floatingActionButtonPosition = floatingActionButtonPosition,
        containerColor = containerColor,
        contentColor = contentColor,
        contentWindowInsets = effectiveInsets,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (LocalEnableBlur.current) Modifier.hazeSource(hazeState) else Modifier),
        ) {
            scope.content(innerPadding)
        }
    }
}

/**
 * Standard vertical scroll column for a [BreezeScaffold] page.
 *
 * Applies the scaffold's horizontal insets and reserves its top and bottom insets as spacers, so
 * content scrolls under the bars while the first and last items stay reachable.
 *
 * The bottom reservation is exactly [bottomExtraSpacing] past the scaffold's bottom inset: the
 * trailing spacer gives back the gap [verticalArrangement] would otherwise insert before it, so a
 * spacedBy column cannot add one more gap below an item nobody spaced.
 */
@Composable
fun BreezeScaffoldScope.BreezeScrollColumn(
    innerPadding: PaddingValues,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    showScrollbar: Boolean = false,
    horizontalPadding: Dp = 16.dp,
    topExtraSpacing: Dp = 0.dp,
    bottomExtraSpacing: Dp = 16.dp,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding.onlyHorizontal())
                .verticalScroll(scrollState)
                .padding(horizontal = horizontalPadding),
            verticalArrangement = verticalArrangement,
        ) {
            Spacer(Modifier.height(innerPadding.calculateTopPadding() + topExtraSpacing))

            content()

            // The arrangement already inserts a gap before this spacer; that gap is part of the
            // bottom reservation, not extra room under the last item.
            Spacer(
                Modifier.height(
                    (innerPadding.calculateBottomPadding() + bottomExtraSpacing - verticalArrangement.spacing)
                        .coerceAtLeast(0.dp),
                ),
            )
        }

        if (showScrollbar) {
            BreezeVerticalScrollbar(
                scrollState = scrollState,
                topBarScrollBehavior = scrollBehavior,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .padding(
                        top = innerPadding.calculateTopPadding(),
                        bottom = innerPadding.calculateBottomPadding(),
                    ),
            )
        }
    }
}
