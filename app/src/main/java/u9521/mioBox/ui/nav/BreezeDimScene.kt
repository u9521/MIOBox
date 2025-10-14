package u9521.mioBox.ui.nav

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import u9521.mioBox.ui.animation.IosCoveredPageEasing
import u9521.mioBox.ui.animation.IosScrimEasing
import u9521.mioBox.ui.animation.NAV_TRANSITION_DURATION

private const val DIM_ALPHA = 0.12f
private const val SHADOW_ALPHA = 0.05f
private const val SHADOW_WIDTH_FRACTION = 0.05f

/**
 * Wraps a [SceneStrategy] to draw an iOS-style scrim and leading-edge shadow to the left of
 * the top page (`x < 0`), dimming the covered page during horizontal push/pop transitions.
 */
internal fun <T : Any> SceneStrategy<T>.withDimmedUnderneath(): SceneStrategy<T> =
    DimSceneStrategy(this)

private class DimSceneStrategy<T : Any>(
    private val delegate: SceneStrategy<T>,
) : SceneStrategy<T> {

    override fun SceneStrategyScope<T>.calculateScene(entries: List<NavEntry<T>>): Scene<T>? =
        with(delegate) { calculateScene(entries) }?.let { DimScene(it) }
}

private class DimScene<T : Any>(
    private val delegate: Scene<T>,
) : Scene<T> by delegate {

    override val content: @Composable () -> Unit = {
        val transition = LocalNavAnimatedContentScope.current.transition

        // Only the top sliding page has `x > 0`, so drawing at negative x from active pages only
        // ever lands on the covered page underneath.
        val paints = transition.targetState != EnterExitState.PreEnter
        val dimFraction by transition.animateFloat(
            transitionSpec = { tween(NAV_TRANSITION_DURATION, easing = IosScrimEasing) },
        ) { state -> if (state == EnterExitState.Visible) 1f else 0f }
        val shadowFraction by transition.animateFloat(
            transitionSpec = { tween(NAV_TRANSITION_DURATION, easing = IosCoveredPageEasing) },
        ) { state -> if (state == EnterExitState.Visible) 1f else 0f }

        val scrimColor = MaterialTheme.colorScheme.scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithContent {
                    if (paints) {
                        val dim = dimFraction * DIM_ALPHA
                        if (dim > 0f) {
                            drawRect(
                                color = scrimColor,
                                alpha = dim,
                                topLeft = Offset(-size.width, 0f),
                                size = Size(size.width, size.height),
                            )
                        }
                        val shadow = size.width * SHADOW_WIDTH_FRACTION
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    scrimColor.copy(alpha = shadowFraction * SHADOW_ALPHA),
                                ),
                                startX = -shadow,
                                endX = 0f,
                            ),
                            topLeft = Offset(-shadow, 0f),
                            size = Size(shadow, size.height),
                        )
                    }
                    drawContent()
                },
        ) {
            delegate.content()
        }
    }

    // Delegate equality so recomposition during a transition does not create a distinct Scene.
    override fun equals(other: Any?): Boolean =
        other is DimScene<*> && delegate == other.delegate

    override fun hashCode(): Int = delegate.hashCode()
}
