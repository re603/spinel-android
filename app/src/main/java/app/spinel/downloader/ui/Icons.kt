package app.spinel.downloader.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The app's own line icons: one stroke weight, rounded ends. */
object Icons {
    private fun line(path: String, width: Float = 1.8f): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = addPathNodes(path),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()

    private fun solid(path: String): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black))
            .build()

    val Link by lazy { line("M10 13a5 5 0 0 0 7.5.5l3-3a5 5 0 0 0-7-7l-1.7 1.7M14 11a5 5 0 0 0-7.5-.5l-3 3a5 5 0 0 0 7 7l1.7-1.7") }
    val Close by lazy { line("M6 6l12 12M18 6L6 18") }
    val Download by lazy { line("M12 4v11m0 0l-4.5-4.5M12 15l4.5-4.5M5 19h14", 2f) }
    val Folder by lazy { line("M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z") }
    val Play by lazy { solid("M8 5.2v13.6a.8.8 0 0 0 1.2.7l11-6.8a.8.8 0 0 0 0-1.4l-11-6.8a.8.8 0 0 0-1.2.7z") }
    val Retry by lazy { line("M4 12a8 8 0 1 0 2.6-5.9M4 4v4.5h4.5") }
    val Settings by lazy { line("M4 7h9m4 0h3M4 17h3m4 0h9M15 4.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5zM9 14.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5z") }
    val Help by lazy { line("M9.2 9.3a2.9 2.9 0 1 1 4.4 2.5c-.9.6-1.6 1.2-1.6 2.4M12 17.4v.1M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18z") }
    val Back by lazy { line("M14.5 5.5L8 12l6.5 6.5", 2f) }
    val ChevronDown by lazy { line("M6.5 9.5L12 15l5.5-5.5", 2f) }
    val More by lazy { line("M12 5.5v.01M12 12v.01M12 18.5v.01", 2.8f) }
    val Share by lazy { line("M12 15V4m0 0L8 8m4-4l4 4M5 13v5a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-5") }
    val Check by lazy { line("M5 12.5l4.5 4.5L19 7.5", 2.2f) }
    val Music by lazy { line("M9 18V6l10-2v12M9 18a3 3 0 1 1-6 0 3 3 0 0 1 6 0zM19 16a3 3 0 1 1-6 0 3 3 0 0 1 6 0z") }
    val Picture by lazy { line("M5 4h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM3.5 16.5l4.3-4.3a2 2 0 0 1 2.8 0l7.4 7.4M14.5 15.5l1.3-1.3a2 2 0 0 1 2.8 0l2 2M14.4 8.6a1.1 1.1 0 1 0 2.2 0 1.1 1.1 0 0 0-2.2 0z") }
    val Trash by lazy { line("M5 7h14M10 7V5h4v2M7 7l1 12h8l1-12M10 11v5M14 11v5") }
}
