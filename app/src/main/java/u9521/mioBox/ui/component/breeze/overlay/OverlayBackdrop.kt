package u9521.mioBox.ui.component.breeze.overlay

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scrim
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import dev.chrisbanes.haze.HazeState
import u9521.mioBox.R

/** Scrim opacity matching `Theme.Material.Dialog.Alert` (`backgroundDimAmount = 0.6`). */
internal const val DialogScrimAlpha = 0.6f

/** Scrim opacity for a modal bottom sheet (`ScrimTokens.ContainerOpacity`). */
internal const val SheetScrimAlpha = 0.32f

/**
 * What a layer paints behind its card.
 *
 * One implementation slot instead of a pile of appearance flags: a component needing a different
 * backdrop supplies its own rather than asking for another parameter. The overlay keeps owning what
 * must not vary — back press, outside taps, keeping the scrim composed through enter and exit, and
 * the stacked dim — and hands the results to [Backdrop] through [OverlayBackdropScope].
 *
 * Implementations recompose whenever layer state changes: keep them cheap and free of their own
 * animation state.
 */
@Stable
interface OverlayBackdrop {
    /**
     * True when this backdrop samples the host's recorded content.
     *
     * Recording is what makes the page and the layers below blurrable. A backdrop that needs them
     * declares `true` and gets them for free: the host registers the page, full-screen layers, and
     * the layers below this one as sources. A backdrop that draws its own effect and never samples
     * the host declares `false`, and nothing is recorded.
     */
    val samplesHost: Boolean

    /** Scrim opacity while this backdrop paints no host blur. */
    val scrimAlpha: Float get() = DialogScrimAlpha

    /** Scrim opacity while host blur is painting; `0f` so the blur alone separates the card. */
    val scrimAlphaBlurred: Float get() = 0f

    /**
     * Extra scrim applied to each layer above the bottom one while blur is painting.
     *
     * Blur alone makes a stack read brighter rather than deeper. The overlay multiplies this in, so
     * a custom backdrop inherits the behaviour; honour [OverlayBackdropScope.scrimAlpha] to keep it.
     */
    val scrimAlphaStacked: Float get() = 0.12f

    /** Paints the backdrop and hosts the card. [content] is the card slot. */
    @Composable
    fun Backdrop(scope: OverlayBackdropScope, content: @Composable BoxScope.() -> Unit)

    companion object {
        /**
         * Not specified: this layer follows [BreezeOverlayHost]'s backdrop, and a host given this
         * falls back to [Blur].
         *
         * Painting belongs to whoever resolves it, so [Backdrop] fails rather than guessing.
         */
        val Unspecified: OverlayBackdrop = UnspecifiedBackdrop

        /** Host blur with a dialog's scrim strengths, fading on the layer's progress. */
        val Blur: OverlayBackdrop = blur()

        /** Opaque dialog-strength scrim, no blur, nothing recorded. */
        val Scrim: OverlayBackdrop = scrim(DialogScrimAlpha)

        /** Opaque scrim at [alpha], no blur, nothing recorded. [color] defaults to the theme scrim. */
        fun scrim(alpha: Float = DialogScrimAlpha, color: Color? = null): OverlayBackdrop =
            ScrimOnly(alpha, color)

        /**
         * Host blur, fading with [OverlayBackdropScope.progress].
         *
         * @param blur the effect to paint; the stock page blur by default.
         * @param radius blur radius at full progress.
         */
        fun blur(
            blur: OverlayBlur = OverlayBlur.Default,
            radius: Dp = OverlayBlurRadius,
            scrimAlpha: Float = DialogScrimAlpha,
            scrimAlphaBlurred: Float = 0f,
            stackedAlpha: Float = 0.12f,
            scrimColor: Color? = null,
        ): OverlayBackdrop =
            BlurBackdrop(blur, radius, scrimAlpha, scrimAlphaBlurred, stackedAlpha, scrimColor)

        /** Host blur with a sheet's scrim strengths. */
        fun sheetBlur(
            blur: OverlayBlur = OverlayBlur.Default,
            radius: Dp = OverlayBlurRadius,
        ): OverlayBackdrop = blur(
            blur = blur,
            radius = radius,
            scrimAlpha = SheetScrimAlpha,
            scrimAlphaBlurred = 0f,
        )
    }
}

/** Everything a backdrop may read while painting. */
@Stable
interface OverlayBackdropScope {
    /** 0 gone, 1 fully shown, already clamped. */
    val progress: Float

    /**
     * What the host recorded this frame, or `null` when nothing is sampled.
     *
     * A fact about this frame, not a missing setting: a backdrop without it paints its scrim only.
     */
    val hazeState: HazeState?

    /**
     * Opacity of this layer's scrim, resolved for its position in the stack.
     *
     * Falls back to [OverlayBackdrop.scrimAlpha] when no blur paints, and adds
     * [OverlayBackdrop.scrimAlphaStacked] for every layer above the bottom one.
     */
    val scrimAlpha: Float

    /** The layer the stack opened with; never carries outside-tap semantics of its own. */
    val isTopmost: Boolean

    /** Outside-tap callback, or `null` when this layer does not dismiss on outside taps. */
    val onClickOutside: (() -> Unit)?
}

@Immutable
private object UnspecifiedBackdrop : OverlayBackdrop {
    override val samplesHost: Boolean = false

    @Composable
    override fun Backdrop(scope: OverlayBackdropScope, content: @Composable BoxScope.() -> Unit) {
        error("OverlayBackdrop.Unspecified must be resolved before it is painted")
    }
}

@Immutable
private class BlurBackdrop(
    private val blur: OverlayBlur,
    private val radius: Dp,
    override val scrimAlpha: Float,
    override val scrimAlphaBlurred: Float,
    override val scrimAlphaStacked: Float,
    private val scrimColor: Color?,
) : OverlayBackdrop {
    override val samplesHost: Boolean = true

    override fun equals(other: Any?): Boolean =
        this === other ||
            (
                other is BlurBackdrop && other.blur === blur && other.radius == radius &&
                    other.scrimAlpha == scrimAlpha &&
                    other.scrimAlphaBlurred == scrimAlphaBlurred &&
                    other.scrimAlphaStacked == scrimAlphaStacked &&
                    other.scrimColor == scrimColor
                )

    override fun hashCode(): Int {
        var result = blur.hashCode()
        result = 31 * result + radius.hashCode()
        result = 31 * result + scrimAlpha.hashCode()
        result = 31 * result + scrimAlphaBlurred.hashCode()
        result = 31 * result + scrimAlphaStacked.hashCode()
        result = 31 * result + scrimColor.hashCode()
        return result
    }

    @Composable
    override fun Backdrop(scope: OverlayBackdropScope, content: @Composable BoxScope.() -> Unit) {
        val hazeState = scope.hazeState
        val painted = if (hazeState != null) {
            blur.apply(Modifier, hazeState, radius * scope.progress)
        } else {
            Modifier
        }
        Box(modifier = painted.fillMaxSize()) {
            OverlayScrim(scope, scrimColor, content)
        }
    }
}

@Immutable
private class ScrimOnly(
    override val scrimAlpha: Float,
    private val scrimColor: Color?,
) : OverlayBackdrop {
    override val samplesHost: Boolean = false

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is ScrimOnly && other.scrimAlpha == scrimAlpha && other.scrimColor == scrimColor)

    override fun hashCode(): Int = 31 * scrimAlpha.hashCode() + scrimColor.hashCode()

    @Composable
    override fun Backdrop(scope: OverlayBackdropScope, content: @Composable BoxScope.() -> Unit) {
        Box(modifier = Modifier.fillMaxSize()) {
            OverlayScrim(scope, scrimColor, content)
        }
    }
}

/**
 * Scrim plus the card slot, shared by the built-in backdrops.
 *
 * The scrim stays composed at alpha 0 so taps cannot fall through during enter and exit.
 */
@Composable
private fun OverlayScrim(
    scope: OverlayBackdropScope,
    scrimColor: Color?,
    content: @Composable BoxScope.() -> Unit,
) {
    Scrim(
        contentDescription = stringResource(R.string.close),
        onClick = scope.onClickOutside,
        alpha = { scope.progress * scope.scrimAlpha },
        color = scrimColor ?: MaterialTheme.colorScheme.scrim,
        modifier = if (scope.isTopmost) Modifier else Modifier.clearAndSetSemantics {},
    )
    Box(modifier = Modifier.fillMaxSize()) { content() }
}
