package com.example.ui.aistudio

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.ChatRolePreset
import com.example.ai.StudioImageMode
import com.example.ai.StudioResearchMode
import com.example.model.NotePageData
import com.example.render.PageFonts
import com.example.ui.components.BottomInsetSpacer
import com.example.ui.components.ChoiceRow
import com.example.ui.components.ScreenScaffold
import com.example.ui.components.ToolButton
import com.example.ui.components.copyText
import com.example.ui.components.isCramped
import com.example.ui.viewmodel.AiStudioUiState
import com.example.ui.viewmodel.AiStudioViewModel
import com.example.ui.viewmodel.StudioMessage
import com.example.ui.viewmodel.StudioProblem
import com.example.ui.viewmodel.StudioTab
import java.io.File
import java.io.FileOutputStream

@Composable
fun AiStudioScreen(
    viewModel: AiStudioViewModel,
    page: NotePageData?,
    fonts: PageFonts,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onPutOnPage: (String) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var notice by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = onBack)
    val tools = StudioTools(viewModel, page, fonts, onOpenSettings, onPutOnPage, onNotice = { notice = it })

    ScreenScaffold("AI assistant", "ai_studio_screen", onBack, maxWidth = 760.dp, actions = { ModelMenu(viewModel, state.chosenModel) }) {
        if (!isCramped()) ChoiceRow(StudioTab.entries, state.tab, { it.label }, viewModel::setTab, Modifier.padding(horizontal = 14.dp).padding(bottom = 8.dp), tag = { "studio_tab_${it.name.lowercase()}" })
        notice?.let {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp)) {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                TextButton({ notice = null }) { Text("OK") }
            }
        }
        when (state.tab) {
            StudioTab.CHAT -> ChatTab(state, tools)
            StudioTab.DRAW -> DrawTab(state, tools)
            StudioTab.RESEARCH -> ResearchTab(state, tools)
        }
    }
}

private class StudioTools(
    val viewModel: AiStudioViewModel,
    val page: NotePageData?,
    val fonts: PageFonts,
    val openSettings: () -> Unit,
    val putOnPage: (String) -> Unit,
    val onNotice: (String?) -> Unit,
) {
    fun attachPage() {
        if (page != null) viewModel.attachPage(page, fonts, onBlank = ::blankPage) else blankPage()
    }

    fun askAboutPage(question: String) {
        if (page != null) viewModel.askAboutPage(question, page, fonts, onBlank = ::blankPage) else blankPage()
    }

    private fun blankPage() = onNotice("The page is empty. Write something on it first.")
}

@Composable
private fun ModelMenu(viewModel: AiStudioViewModel, chosen: String?) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val models = remember(settings.pairedProviders) { viewModel.models() }
    if (models.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true }, Modifier.testTag("model_menu")) {
            Text(models.firstOrNull { it.first == chosen }?.second ?: "Automatic", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 170.dp))
            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose a model")
        }
        DropdownMenu(open, { open = false }) {
            @Composable
            fun item(id: String?, label: String) = DropdownMenuItem({ Text(label) }, { viewModel.chooseModel(id); open = false }, leadingIcon = { RadioButton(id == chosen, onClick = null) })
            item(null, "Automatic")
            for ((id, label) in models) item(id, label)
        }
    }
}

// --- Chat ---

@Composable
private fun ColumnScope.ChatTab(state: AiStudioUiState, tools: StudioTools) {
    val viewModel = tools.viewModel
    val list = rememberLazyListState()
    LaunchedEffect(state.messages.size, state.isReplying) {
        val count = list.layoutInfo.totalItemsCount
        if (state.messages.isNotEmpty() && count > 0) list.animateScrollToItem(count - 1)
    }
    LazyColumn(
        state = list, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        modifier = Modifier.weight(1f).fillMaxWidth().testTag("chat_messages"),
    ) {
        if (state.messages.isEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 12.dp)) {
                    Text("Ask about maths, or about the page you have open.", style = MaterialTheme.typography.titleMedium)
                    for (question in listOf("Check my working on this page", "Explain this page step by step", "Give me a practice question like this one")) {
                        OutlinedButton({ tools.askAboutPage(question) }, shape = RoundedCornerShape(14.dp)) { Text(question) }
                    }
                }
            }
        }
        items(state.messages, key = { it.id }) { message -> Bubble(message, tools) }
        if (state.isReplying) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Thinking…", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if (!isCramped()) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
        ChoiceMenu("Style", state.role, ChatRolePreset.entries, { it.title }, viewModel::setRole)
        TextButton({ viewModel.setThinkLonger(!state.thinkLonger) }) { Text(if (state.thinkLonger) "Think longer: on" else "Think longer: off") }
        if (state.messages.isNotEmpty()) TextButton(viewModel::clearChat) { Text("New chat") }
    }
    PromptBar("Ask a question", state, tools, busy = state.isReplying, onStop = viewModel::stopReply, onSend = viewModel::send, sendWithoutText = true)
}

@Composable
private fun <T> ChoiceMenu(name: String, value: T, options: List<T>, label: (T) -> String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true }) { Text("$name: ${label(value)}") }
        DropdownMenu(open, { open = false }) {
            for (option in options) DropdownMenuItem({ Text(label(option)) }, { onSelect(option); open = false }, leadingIcon = { RadioButton(option == value, onClick = null) })
        }
    }
}

@Composable
private fun Bubble(message: StudioMessage, tools: StudioTools) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Column(horizontalAlignment = if (message.isUser) Alignment.End else Alignment.Start, modifier = Modifier.fillMaxWidth()) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = when { message.failed -> colors.errorContainer; message.isUser -> colors.primaryContainer; else -> colors.surface },
            contentColor = when { message.failed -> colors.onErrorContainer; message.isUser -> colors.onPrimaryContainer; else -> colors.onSurface },
            border = if (message.isUser || message.failed) null else BorderStroke(1.dp, colors.outlineVariant),
            modifier = Modifier.widthIn(max = 600.dp).then(if (message.isUser) Modifier.padding(start = 44.dp) else Modifier).testTag(if (message.isUser) "chat_question" else "chat_answer"),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                message.picture?.let { Picture(it, "Attached picture", Modifier.heightIn(max = 160.dp)) }
                val text = remember(message.text) { if (message.isUser) androidx.compose.ui.text.AnnotatedString(message.text) else richText(message.text) }
                SelectionContainer { Text(text, style = MaterialTheme.typography.bodyLarge) }
            }
        }
        if (!message.isUser) {
            message.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (message.failed) {
                    if (message.needsKey) TextButton(tools.openSettings) { Text("Open settings") }
                    TextButton(tools.viewModel::askAgain) { Text("Try again") }
                } else {
                    TextButton({ context.copyText(richText(message.text).text) }) { Text("Copy") }
                    TextButton({ tools.putOnPage(richText(message.text).text) }, Modifier.testTag("chat_put_on_page")) { Text("Put on page") }
                    message.badge?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
}

@Composable
private fun Picture(bitmap: Bitmap, description: String, modifier: Modifier = Modifier) =
    Image(remember(bitmap) { bitmap.asImageBitmap() }, contentDescription = description, contentScale = ContentScale.Fit, modifier = modifier.clip(RoundedCornerShape(12.dp)))

/** Text field with attachment and send buttons, always just above the keyboard. */
@Composable
private fun PromptBar(
    hint: String, state: AiStudioUiState, tools: StudioTools, busy: Boolean, onStop: () -> Unit, onSend: (String) -> Unit, sendWithoutText: Boolean = false,
) {
    val viewModel = tools.viewModel
    var text by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.attachPhoto(uri, onUnreadable = { tools.onNotice("That picture couldn't be opened.") })
    }
    val canSend = text.isNotBlank() || (sendWithoutText && state.attachment != null)
    Column(Modifier.padding(horizontal = 10.dp)) {
        state.attachment?.let { picture ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(6.dp)) {
                Picture(picture, state.attachmentLabel, Modifier.size(56.dp))
                Text(state.attachmentLabel, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                ToolButton(Icons.Filled.Close, "Remove the picture", viewModel::removeAttachment)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                ToolButton(Icons.Filled.AddPhotoAlternate, "Add a picture", { menu = true }, Modifier.testTag("studio_attach"))
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("The open page") }, { menu = false; tools.attachPage() }, modifier = Modifier.testTag("attach_page"))
                    DropdownMenuItem({ Text("A photo") }, { menu = false; runCatching { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } })
                }
            }
            OutlinedTextField(
                text, { text = it }, placeholder = { Text(hint) }, maxLines = 5, shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.weight(1f).testTag("studio_prompt"),
            )
            if (busy) {
                ToolButton(Icons.Filled.Stop, "Stop", onStop, Modifier.testTag("studio_stop"))
            } else {
                ToolButton(Icons.AutoMirrored.Filled.Send, "Send", { onSend(text); text = "" }, Modifier.testTag("studio_send"), enabled = canSend, tint = MaterialTheme.colorScheme.primary)
            }
        }
        BottomInsetSpacer()
    }
}

@Composable
private fun Problem(problem: StudioProblem, tools: StudioTools, onDiagram: (() -> Unit)? = null) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
            Text(problem.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onErrorContainer)
            Row {
                if (problem.needsKey) TextButton(tools.openSettings) { Text("Open settings") }
                if (problem.tryDiagram && onDiagram != null) TextButton(onDiagram) { Text("Make a diagram instead") }
            }
        }
    }
}

// --- Drawings ---

@Composable
private fun ColumnScope.DrawTab(state: AiStudioUiState, tools: StudioTools) {
    val context = LocalContext.current
    val viewModel = tools.viewModel
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val picture = state.drawing?.bitmap
        if (uri != null && picture != null) {
            val saved = runCatching { context.contentResolver.openOutputStream(uri)?.use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } == true }.getOrDefault(false)
            if (!saved) tools.onNotice("The picture couldn't be saved there.")
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        ChoiceRow(StudioImageMode.entries, state.imageMode, { it.label }, viewModel::setImageMode)
        Text(state.imageMode.explanation, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state.isDrawing) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text("Drawing. This can take a minute.", style = MaterialTheme.typography.bodyLarge)
            }
        }
        state.drawProblem?.let { Problem(it, tools, onDiagram = { viewModel.setImageMode(StudioImageMode.DIAGRAM) }) }
        state.drawing?.let { drawing ->
            Picture(drawing.bitmap, drawing.caption.ifBlank { "Drawing" }, Modifier.fillMaxWidth().testTag("studio_picture"))
            if (drawing.caption.isNotBlank()) Text(drawing.caption, style = MaterialTheme.typography.bodyLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ if (!shareImage(context, drawing.bitmap)) tools.onNotice("The picture couldn't be shared.") }) { Text("Share") }
                TextButton({ runCatching { save.launch("Drawing.png") }.onFailure { tools.onNotice("This device has no app for saving files.") } }) { Text("Save") }
                Text(drawing.badge, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (state.drawing == null && !state.isDrawing && state.drawProblem == null) {
            Text("Describe a drawing, for example “unit circle with sin and cos marked at 30°”. Add your page to have a sketch redrawn neatly.", style = MaterialTheme.typography.bodyLarge)
        }
    }
    PromptBar("Describe the drawing", state, tools, busy = state.isDrawing, onStop = viewModel::stopDrawing, onSend = viewModel::draw)
}

private fun shareImage(context: Context, bitmap: Bitmap): Boolean = runCatching {
    val folder = File(context.cacheDir, "exports").apply { mkdirs() }
    val file = File(folder, "Drawing.png")
    FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri("Drawing", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, null))
}.isSuccess

// --- Research ---

@Composable
private fun ColumnScope.ResearchTab(state: AiStudioUiState, tools: StudioTools) {
    val context = LocalContext.current
    val links = LocalUriHandler.current
    val viewModel = tools.viewModel
    var topic by rememberSaveable { mutableStateOf(state.reportTopic) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        ChoiceRow(StudioResearchMode.entries, state.researchMode, { it.label }, viewModel::setResearchMode)
        Text(state.researchMode.explanation, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            topic, { topic = it }, label = { Text("What do you want to know?") }, minLines = 2, maxLines = 5,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth().testTag("research_topic"),
        )
        if (state.isResearching) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(state.researchStep ?: "Starting", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                TextButton(viewModel::stopResearch) { Text("Stop") }
            }
        } else {
            Button({ viewModel.research(topic) }, enabled = topic.isNotBlank(), modifier = Modifier.testTag("research_start")) { Text("Research this") }
        }
        state.researchProblem?.let { Problem(it, tools) }
        state.report?.let { report ->
            val text = remember(report.text) { richText(report.text) }
            if (!report.usedWeb) {
                Text("Web search wasn't available, so this comes from what the model knows. Check important facts.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            SelectionContainer { Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("research_report")) }
            if (report.sources.isNotEmpty()) {
                Text("Sources", style = MaterialTheme.typography.titleMedium)
                for (source in report.sources) {
                    Text(
                        source.title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { runCatching { links.openUri(source.url) } }.padding(vertical = 8.dp),
                    )
                }
            }
            val whole = text.text + if (report.sources.isEmpty()) "" else "\n\nSources\n" + report.sources.joinToString("\n") { "${it.title}: ${it.url}" }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ context.copyText(whole) }) { Text("Copy") }
                TextButton({ shareText(context, state.reportTopic, whole) }) { Text("Share") }
                Text(report.badge, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        BottomInsetSpacer()
    }
}

private fun shareText(context: Context, subject: String, text: String) {
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(intent, null)) }
}
