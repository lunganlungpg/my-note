package com.example.ui.canvas

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.model.NotePageData
import com.example.model.PaperStyle
import com.example.render.InkPalette
import com.example.render.PageFonts
import com.example.render.PagePreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Space taken by toolbars, in pixels. */
data class ChromeInsets(val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0)

@Composable
fun InkCanvas(
    model: CanvasModel,
    listener: CanvasListener,
    insets: ChromeInsets,
    description: String,
    onViewReady: (InkCanvasView) -> Unit,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        factory = { context -> InkCanvasView(context).apply { id = R.id.math_ink_canvas }.also(onViewReady) },
        update = { view ->
            // Compose semantics don't reach an embedded view, so the description is set on the view itself
            if (view.contentDescription != description) view.contentDescription = description
            view.listener = listener
            view.setContentInsets(insets.left, insets.top, insets.right, insets.bottom)
            view.show(model)
        },
        onRelease = { it.release() },
        modifier = modifier.fillMaxSize().testTag("math_ink_canvas"),
    )
}

/** A small picture of a page, drawn in the background. */
@Composable
fun PageThumbnail(
    page: NotePageData?,
    paperStyle: PaperStyle,
    fonts: PageFonts,
    palette: InkPalette,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var size by remember { mutableStateOf(IntSize.Zero) }
    val picture by produceState<ImageBitmap?>(null, page, paperStyle, fonts, palette, size) {
        if (page == null || size.width == 0 || size.height == 0) return@produceState
        value = withContext(Dispatchers.Default) {
            runCatching { PagePreview.thumbnail(context, page, paperStyle, fonts, palette, size.width, size.height).asImageBitmap() }.getOrNull()
        }
    }
    Box(modifier.background(Color(palette.paper)).onSizeChanged { size = it }) {
        picture?.let {
            Image(it, contentDescription = null, contentScale = ContentScale.FillWidth, alignment = Alignment.TopStart, modifier = Modifier.fillMaxSize())
        }
    }
}
