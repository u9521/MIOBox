package u9521.mioBox.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

@Suppress("CheckReturnValue")
internal val styleFilled: MaterialSymbol = MaterialSymbol(
    name = "style",
    style = SymbolStyle.FilledRounded,
) {
    ImageVector.Builder(
        name = "Style",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = SolidColor(Color.Black),
            fillAlpha = 1f,
            stroke = null,
            strokeAlpha = 1f,
            strokeLineWidth = 1f,
            strokeLineCap = StrokeCap.Butt,
            strokeLineJoin = StrokeJoin.Bevel,
            strokeLineMiter = 1f,
            pathFillType = PathFillType.NonZero,
        ) {
            moveTo(3.98f, 19.8f)
            lineTo(3.13f, 19.45f)
            quadTo(2.35f, 19.13f, 2.09f, 18.33f)
            quadTo(1.83f, 17.52f, 2.18f, 16.75f)
            lineToRelative(1.8f, -3.9f)
            verticalLineTo(19.8f)
            close()
            moveToRelative(4f, 2.2f)
            quadTo(7.15f, 22f, 6.56f, 21.41f)
            reflectiveQuadTo(5.98f, 20f)
            verticalLineTo(14f)
            lineToRelative(2.65f, 7.35f)
            quadToRelative(0.08f, 0.17f, 0.15f, 0.34f)
            reflectiveQuadTo(8.98f, 22f)
            horizontalLineToRelative(-1f)
            close()
            moveToRelative(5.15f, -0.1f)
            quadToRelative(-0.8f, 0.3f, -1.55f, -0.07f)
            reflectiveQuadTo(10.53f, 20.65f)
            lineTo(6.08f, 8.45f)
            quadTo(5.78f, 7.65f, 6.13f, 6.89f)
            reflectiveQuadTo(7.28f, 5.85f)
            lineTo(14.83f, 3.1f)
            quadToRelative(0.8f, -0.3f, 1.55f, 0.07f)
            reflectiveQuadToRelative(1.05f, 1.18f)
            lineToRelative(4.45f, 12.2f)
            quadToRelative(0.3f, 0.8f, -0.05f, 1.56f)
            reflectiveQuadToRelative(-1.15f, 1.04f)
            lineTo(13.13f, 21.9f)
            close()
            moveTo(11.69f, 9.71f)
            quadTo(11.98f, 9.42f, 11.98f, 9f)
            quadToRelative(0f, -0.43f, -0.29f, -0.71f)
            reflectiveQuadTo(10.98f, 8f)
            reflectiveQuadTo(10.26f, 8.29f)
            reflectiveQuadTo(9.98f, 9f)
            quadToRelative(0f, 0.42f, 0.29f, 0.71f)
            reflectiveQuadTo(10.98f, 10f)
            reflectiveQuadTo(11.69f, 9.71f)
            close()
        }
    }.build()
}
