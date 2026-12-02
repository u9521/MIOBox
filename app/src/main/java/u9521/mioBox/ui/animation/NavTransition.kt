package u9521.mioBox.ui.animation

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.ui.geometry.Offset

internal const val NAV_TRANSITION_DURATION = 500

/** Flutter Cupertino `Curves.fastEaseInToSlowEaseOut` (iOS page transition curve). */
internal val IosPageEasing: Easing = ThreePointCubicEasing(
    a1 = Offset(0.056f, 0.024f),
    b1 = Offset(0.108f, 0.3085f),
    mid = Offset(0.198f, 0.541f),
    a2 = Offset(0.3655f, 1f),
    b2 = Offset(0.5465f, 0.989f),
)

/** Two cubic Beziers joined at [mid] (port of Flutter's `ThreePointCubic`). */
private class ThreePointCubicEasing(
    a1: Offset,
    b1: Offset,
    mid: Offset,
    a2: Offset,
    b2: Offset,
) : Easing {
    private val midX = mid.x
    private val midY = mid.y
    private val first = CubicBezierEasing(a1.x / midX, a1.y / midY, b1.x / midX, b1.y / midY)
    private val tailX = 1f - midX
    private val tailY = 1f - midY
    private val second = CubicBezierEasing(
        (a2.x - midX) / tailX,
        (a2.y - midY) / tailY,
        (b2.x - midX) / tailX,
        (b2.y - midY) / tailY,
    )

    override fun transform(fraction: Float): Float = if (fraction < midX) {
        first.transform(fraction / midX) * midY
    } else {
        second.transform((fraction - midX) / tailX) * tailY + midY
    }
}
