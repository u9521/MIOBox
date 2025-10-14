package u9521.mioBox.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.ui.NavDisplay
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch
import u9521.mioBox.MIOBoxApp
import u9521.mioBox.R
import u9521.mioBox.config.tree.ConfigTree
import u9521.mioBox.foundation.system.LspServiceState
import u9521.mioBox.ui.animation.navPopTransitionSpec
import u9521.mioBox.ui.animation.navPredictivePopTransitionSpec
import u9521.mioBox.ui.animation.navTransitionSpec
import u9521.mioBox.ui.nav.BreezeIntentRouter
import u9521.mioBox.ui.nav.BreezeMainHostContentKey
import u9521.mioBox.ui.nav.BreezeNavigator
import u9521.mioBox.ui.nav.BreezeRoute
import u9521.mioBox.ui.nav.LocalBreezeNavigator
import u9521.mioBox.ui.nav.currentPageIndex
import u9521.mioBox.ui.nav.paneMarkers
import u9521.mioBox.ui.nav.rememberBreezeListDetailSceneStrategy
import u9521.mioBox.ui.nav.rememberBreezeNavigator
import u9521.mioBox.ui.nav.withDimmedUnderneath
import u9521.mioBox.ui.screen.about.AboutEntry
import u9521.mioBox.ui.screen.colorpalette.ColorPaletteEntry
import u9521.mioBox.ui.screen.main.MainEntry
import u9521.mioBox.ui.screen.playground.PlaygroundEntry
import u9521.mioBox.ui.screen.scope.ScopeEntry
import u9521.mioBox.ui.screen.subpage.SubPageEntry

/**
 * Composition root: settings, density scaling, navigator, main pager and the navigation host.
 *
 * The host is wrapped in `movableContentOf` so a skin swap around [BreezeShell] keeps the back
 * stack, the pager and every `NavEntry` view model store alive.
 */
@Composable
fun BreezeApp(
    intentChannel: ReceiveChannel<Intent>,
    onContentReady: () -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.applicationContext as MIOBoxApp
    val settingsRepository = app.settingsRepository

    val currentContext by rememberUpdatedState(context)
    val previewWriteMessage by rememberUpdatedState(stringResource(R.string.preview_write_toast))
    var warnedInCycle by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(app) {
        launch {
            app.lspService.state.collect { state ->
                if (state == LspServiceState.Ready) warnedInCycle = false
            }
        }
        app.configStore.writeEvents.collect {
            if (app.lspService.state.value != LspServiceState.Ready && !warnedInCycle) {
                warnedInCycle = true
                Toast.makeText(currentContext, previewWriteMessage, Toast.LENGTH_SHORT).show()
            }
        }
    }
    val configTree = app.configTree
    val playgroundTree = remember(app) { { app.playgroundHost.tree } }
    val settings by settingsRepository.settings.collectAsStateWithLifecycle()

    val navigator = rememberBreezeNavigator(BreezeRoute.TabRoute.Home)
    // Owned above NavDisplay: replacing the tab entry must not recreate the pager.
    val pagerState = rememberPagerState(
        initialPage = navigator.currentPageIndex() ?: 0,
        pageCount = { BreezeRoute.TabRoute.entries.size },
    )

    val baseDensity = LocalDensity.current
    val density = remember(baseDensity, settings.pageScale) {
        Density(baseDensity.density * settings.pageScale, baseDensity.fontScale)
    }

    val navHost = remember {
        movableContentOf {
            AppNavHost(
                navigator = navigator,
                pagerState = pagerState,
                intentChannel = intentChannel,
                configTree = configTree,
                playgroundTree = playgroundTree,
                onContentReady = onContentReady,
            )
        }
    }

    CompositionLocalProvider(
        LocalSettingsRepository provides settingsRepository,
        LocalBreezeNavigator provides navigator,
        LocalDensity provides density,
    ) {
        BreezeShell(settings = settings) { navHost() }
    }
}

/**
 * Route table of the app. Every tab publishes `PaneGroup.MainHost` through
 * [paneMarkers], so all of them are owned by the same scene class, and they share
 * [BreezeMainHostContentKey] so navigation3 keys them as one scene: switching tabs never runs a
 * scene transition.
 */
@Composable
private fun AppNavHost(
    navigator: BreezeNavigator,
    pagerState: PagerState,
    intentChannel: ReceiveChannel<Intent>,
    configTree: ConfigTree,
    playgroundTree: () -> ConfigTree,
    onContentReady: () -> Unit,
) {
    val mainHost = remember {
        movableContentOf<BreezeRoute.TabRoute> { page ->
            MainEntry(tabRoute = page, pagerState = pagerState)
        }
    }

    val provider = entryProvider<NavKey>(
        fallback = { key ->
            val route = key as? BreezeRoute.TabRoute ?: error("Unknown screen $key")
            NavEntry(
                key,
                BreezeMainHostContentKey,
                // Every tab shares this content key so navigation3 keeps them in one scene; the
                // route in the markers is what tells the strip that the tab underneath changed.
                key.paneMarkers(),
            ) { mainHost(route) }
        },
    ) {
        entry<BreezeRoute.About> { AboutEntry() }
        entry<BreezeRoute.ColorPalette> { ColorPaletteEntry() }
        entry<BreezeRoute.Scope>(
            metadata = { route: BreezeRoute.Scope -> route.paneMarkers() },
        ) { key ->
            ScopeEntry(key.scopeId, key.highlightNodeKey)
        }
        entry<BreezeRoute.Playground>(
            metadata = { route: BreezeRoute.Playground -> route.paneMarkers() },
        ) { key ->
            PlaygroundEntry(key.highlightNodeKey)
        }
        entry<BreezeRoute.SubPage>(
            metadata = { route: BreezeRoute.SubPage -> route.paneMarkers() },
        ) { key ->
            SubPageEntry(key.scopeId, key.subPageNodeKey, key.highlightNodeKey)
        }
    }

    val listDetailStrategy = rememberBreezeListDetailSceneStrategy<NavKey>()
    // Both strategies are dimmed so no screen is ever reached without an edge. This is a visual
    // decision only: the scene class is identical for every tab because every tab publishes
    // `PaneGroup.MainHost`, not because this wrapper makes them look the same.
    val sceneStrategies = remember(listDetailStrategy) {
        listOf(
            listDetailStrategy.withDimmedUnderneath(),
            SinglePaneSceneStrategy<NavKey>().withDimmedUnderneath(),
        )
    }
    // Cold and warm `miobox://` links land on the navigator from here.
    BreezeIntentRouter(
        intentChannel = intentChannel,
        pagerState = pagerState,
        configTree = configTree,
        playgroundTree = playgroundTree,
    )

    NavDisplay(
        backStack = navigator.backStack,
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        sceneStrategies = sceneStrategies,
        entryProvider = provider,
        onBack = { navigator.pop() },
        transitionSpec = navTransitionSpec(),
        popTransitionSpec = navPopTransitionSpec(),
        predictivePopTransitionSpec = navPredictivePopTransitionSpec(),
    )

    SideEffect { onContentReady() }
}
