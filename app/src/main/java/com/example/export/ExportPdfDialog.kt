package com.example.export

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.NoteDocument
import com.example.render.PageFonts
import com.example.ui.components.AppButton
import com.example.ui.components.AppDialog
import com.example.ui.components.AppIcons
import com.example.ui.components.ButtonLook
import com.example.ui.components.Segmented
import com.example.ui.components.SwitchRow
import kotlinx.coroutines.launch

/** @param currentPageIndex the page on screen, or null when the note isn't open. */
@Composable
fun ExportPdfDialog(document: NoteDocument, currentPageIndex: Int?, fonts: PageFonts, onMessage: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val canChoose = currentPageIndex != null && document.pages.size > 1
    var wholeNote by remember { mutableStateOf(true) }
    var paper by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    val options = PdfExportOptions(if (canChoose && !wholeNote) currentPageIndex else null, paper)

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val result = NotePdfExporter.saveTo(context, uri, document, options, fonts)
            busy = false
            onMessage(if (result.isSuccess) "PDF saved" else "Couldn't save the PDF there. Try another folder.")
            onDismiss()
        }
    }
    fun share() {
        busy = true
        scope.launch {
            val result = NotePdfExporter.shareable(context, document, options, fonts)
            busy = false
            result.onSuccess { sharePdf(context, it, document.title) }.onFailure { onMessage("Couldn't make the PDF. Check that your device has free space.") }
            onDismiss()
        }
    }

    AppDialog(
        "Save or share as PDF", { if (!busy) onDismiss() }, modifier = Modifier.testTag("export_pdf_dialog"),
        confirm = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton(
                    "Save",
                    {
                        try {
                            save.launch(NotePdfExporter.fileName(document.title, options, document.pages.size))
                        } catch (e: ActivityNotFoundException) {
                            onMessage("This device has no app for saving files. Use Share instead.")
                        }
                    },
                    Modifier.testTag("export_save"), icon = AppIcons.Save, enabled = !busy,
                )
                AppButton("Share", ::share, Modifier.testTag("export_share"), ButtonLook.MAIN, AppIcons.Share, enabled = !busy)
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (canChoose) {
                Segmented(listOf(true, false), wholeNote, { if (it) "All ${document.pages.size} pages" else "This page" }, { wholeNote = it }, Modifier.fillMaxWidth())
            }
            SwitchRow("Show the paper's lines", paper, { paper = it }, inset = 0.dp)
            if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            else Text("A4 pages with sharp lines, ready to print.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun sharePdf(context: Context, uri: Uri, title: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "application/pdf"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, title)
        clipData = ClipData.newRawUri(title, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
