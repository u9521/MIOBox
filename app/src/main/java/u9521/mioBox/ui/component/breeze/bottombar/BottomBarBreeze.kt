package u9521.mioBox.ui.component.breeze.bottombar

import androidx.compose.material3.BottomAppBarDefaults
import androidx.compose.material3.FlexibleBottomAppBar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import u9521.mioBox.ui.theme.LocalEnableBlur
import u9521.mioBox.ui.util.NavTabSpec
import u9521.mioBox.ui.util.NavigationBarType

/**
 * Height the floating bar occupies above the navigation-bar inset.
 *
 * The bar is a `FlexibleBottomAppBar` expanded to this height and adds the system navigation inset
 * itself, so a page that avoids the bar clears `BottomBarHeight + navigationBars.bottom`.
 * `BreezeScaffold` reads this to lift a floating
 * action button clear of the bar.
 */
val BottomBarHeight = 80.dp

/** Floating bottom bar over [tabs]; transparent when blur is enabled so the page shows through. */
@Composable
fun BottomBarBreeze(
    tabs: List<NavTabSpec>,
    selectedIndex: Int,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    navBarType: NavigationBarType = NavigationBarType.Bar,
) {
    val blurEnabled = LocalEnableBlur.current

    val compactBarHeight = BottomAppBarDefaults.FlexibleBottomAppBarHeight

    FlexibleBottomAppBar(
        modifier = modifier,
        containerColor = if (blurEnabled) {
            Color.Transparent
        } else {
            MaterialTheme.colorScheme.surfaceBright
        },
        expandedHeight = if (navBarType == NavigationBarType.Bar) BottomBarHeight else compactBarHeight,
    ) {
        tabs.forEachIndexed { index, tab ->
            val selected = selectedIndex == index
            NavigationBarItem(
                selected = selected,
                onClick = { if (!selected) onTabSelected(index) },
                icon = {
                    Icon(
                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                        contentDescription = tab.label,
                    )
                },
                label = {
                    Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
            )
        }
    }
}
