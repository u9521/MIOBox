package u9521.mioBox.ui.util

import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.compositionLocalOf

/**
 * Live start-column ratio of the split scene the calling content sits in; `null` when no split
 * scene is active. The owning scene provides the state it got from [SplitRatioSource], so writing to
 * it resizes the columns.
 */
val LocalSplitRatio = compositionLocalOf<MutableFloatState?> { null }
