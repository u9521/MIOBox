package u9521.mioBox.ui.util

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector

/** Skin-agnostic description of one navigation destination, rendered by any navigation bar or rail. */
@Immutable
data class NavTabSpec(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val badgeCount: Int = 0,
)
