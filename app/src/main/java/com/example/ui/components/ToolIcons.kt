package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Line icons drawn for this app: writing tools have no good match in the standard set. */
object ToolIcons {
    private fun icon(name: String, vararg strokes: String, width: Float = 1.8f): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            for (path in strokes) {
                addPath(
                    pathData = addPathNodes(path),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = width,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    val Pen by lazy { icon("Pen", "M4 20 L5.2 15.4 L15.9 4.7 A1.9 1.9 0 0 1 18.6 4.7 L19.3 5.4 A1.9 1.9 0 0 1 19.3 8.1 L8.6 18.8 Z", "M13.9 6.7 L17.3 10.1") }
    val Calligraphy by lazy {
        icon("Calligraphy", "M12 3 L16.5 12.5 L12 21 L7.5 12.5 Z", "M12 21 L12 13.8", "M12 13.6 A1.2 1.2 0 1 0 12 11.2 A1.2 1.2 0 1 0 12 13.6")
    }
    val Highlighter by lazy {
        icon("Highlighter", "M6.5 13.6 L14.4 5.7 A1.8 1.8 0 0 1 17 5.7 L18.3 7 A1.8 1.8 0 0 1 18.3 9.6 L10.4 17.5 L6.5 17.5 Z", "M4.5 21 L19.5 21")
    }
    val Eraser by lazy {
        icon("Eraser", "M8.7 19.5 L4.3 15.1 A1.8 1.8 0 0 1 4.3 12.6 L12.9 4 A1.8 1.8 0 0 1 15.4 4 L19.7 8.3 A1.8 1.8 0 0 1 19.7 10.8 L11 19.5 Z", "M8.6 8.3 L15.4 15.1", "M11 19.5 L20 19.5")
    }
    val Lasso by lazy {
        icon("Lasso", "M7.6 14.9 C5.1 13.8 3.5 12.1 3.5 9.9 C3.5 6.6 7.3 4 12 4 C16.7 4 20.5 6.6 20.5 9.9 C20.5 13.2 16.7 15.8 12 15.8 C11 15.8 10.1 15.7 9.2 15.5", "M9.3 16.6 A1.9 1.9 0 1 1 6 18.2 A1.9 1.9 0 1 1 9.3 16.6 C9.8 18.4 8.8 20.3 6.9 21")
    }
    val Text by lazy { icon("Text", "M5.5 7 L5.5 5 L18.5 5 L18.5 7", "M12 5 L12 19", "M9.5 19 L14.5 19") }
    val Solve by lazy { icon("Solve", "M5 9 L14.5 9", "M5 15 L11 15", "M14 16.2 L16.3 18.5 L20.5 13.4", width = 2f) }
    val Maths by lazy { icon("Maths", "M3 13.2 L5.6 13.2 L8.3 19 L12.2 5 L21 5", "M14 10.8 L19.2 17.2", "M19.2 10.8 L14 17.2") }
    val Pages by lazy { icon("Pages", "M8 3.8 L17.4 3.8 A1.8 1.8 0 0 1 19.2 5.6 L19.2 16.4", "M6.6 7 L14.2 7 A1.8 1.8 0 0 1 16 8.8 L16 18.4 A1.8 1.8 0 0 1 14.2 20.2 L6.6 20.2 A1.8 1.8 0 0 1 4.8 18.4 L4.8 8.8 A1.8 1.8 0 0 1 6.6 7 Z") }
    val HideTools by lazy { icon("HideTools", "M4 8.5 L4 5.8 A1.8 1.8 0 0 1 5.8 4 L8.5 4", "M15.5 4 L18.2 4 A1.8 1.8 0 0 1 20 5.8 L20 8.5", "M20 15.5 L20 18.2 A1.8 1.8 0 0 1 18.2 20 L15.5 20", "M8.5 20 L5.8 20 A1.8 1.8 0 0 1 4 18.2 L4 15.5") }
}
