package com.example.ui.aistudio

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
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
import com.example.ui.components.AppButton
import com.example.ui.components.AppField
import com.example.ui.components.AppIcons
import com.example.ui.components.AppMenu
import com.example.ui.components.AppMenuItem
import com.example.ui.components.BottomInsetSpacer
import com.example.ui.components.ButtonLook
import com.example.ui.components.ChoiceRow
import com.example.ui.components.EmptyState
import com.example.ui.components.Group
import com.example.ui.components.MenuRow
import com.example.ui.components.RoundButton
import com.example.ui.components.SCREEN_EDGE
import com.example.ui.components.ScreenScaffold
import com.example.ui.components.Segmented
import com.example.ui.components.Toggle
import com.example.ui.components.ToolButton
import com.example.ui.components.copyText
import com.example.ui.components.isCramped
import com.example.ui.components.paperEdge
import com.example.ui.components.pressable
import com.example.ui.components.softShadow
import com.example.ui.components.windowHeight
import com.example.ui.theme.Handwritten
import com.example.ui.viewmodel.AiStudioUiState
import com.example.ui.viewmodel.AiStudioViewModel
import com.example.ui.viewmodel.StudioMessage
import com.example.ui.viewmodel.StudioProblem
import com.example.ui.viewmodel.StudioTab
import java.io.File
import java.io.FileOutputStream

/** @param onBack null when it was opened from the bar of places. */
@Composable
fun AiStudioScreen(
    viewModel: AiStudioViewModel,
    page: NotePageData?,
    fonts: PageFonts,
    onBack: (() -> Unit)?,
    onOpenSettings: () -> Unit,
    onPutOnPage: (String) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var notice by remember { mutableStateOf<String?>(null) }
    if (onBack != null) BackHandler(onBack = onBack)
    val tools = StudioTools(viewModel, page, fonts, onOpenSettings, onPutOnPage, onNotice = { notice = it })

    ScreenScaffold("Assistant", "ai_studio_screen", onBack, maxWidth = 760.dp, actions = { ModelMenu(viewModel, state.chosenModel) }) {
        if (!isCramped()) ChoiceRow(StudioTab.entries, state.tab, { it.label }, viewModel::setTab, Modifier.padding(bottom = 6.dp), tag = { "studio_tab_${it.name.lowercase()}" }, inset = SCREEN_EDGE)
        notice?.let {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = SCREEN_EDGE, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                Icon(AppIcons.Problem, contentDescription = null, modifier = Modifier.size(22.dp))
                Text(it, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                AppButton("OK", { notice = null }, look = ButtonLook.PAPER, small = true)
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
        MenuButton(models.firstOrNull { it.first == chosen }?.second ?: "Automatic", "Choose a model", { open = true }, Modifier.testTag("model_menu").widthIn(max = 190.dp))
        AppMenu(open, { open = false }) {
            AppMenuItem("Automatic", { viewModel.chooseModel(null); open = false }, chosen = chosen == null)
            for ((id, label) in models) AppMenuItem(label, { viewModel.chooseModel(id); open = false }, chosen = id == chosen)
        }
    }
}

/** Shows the current choice and opens the others. */
@Composable
private fun MenuButton(text: String, action: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val source = remember { MutableInteractionSource() }
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier.pressable(source, 0.96f).clip(RoundedCornerShape(12.dp))
            .clickable(source, ripple(), role = Role.Button, onClickLabel = action, onClick = onClick).padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Icon(AppIcons.CaretDown, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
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
        state = list, verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = SCREEN_EDGE, vertical = 10.dp),
        modifier = Modifier.weight(1f).fillMaxWidth().testTag("chat_messages"),
    ) {
        if (state.messages.isEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 18.dp)) {
                    Text("Ask me anything", fontFamily = Handwritten, style = MaterialTheme.typography.displaySmall)
                    Text("Any subject, or the page you have open:", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Group {
                        for ((icon, question) in SUGGESTIONS) row { MenuRow(icon, question, { tools.askAboutPage(question) }) }
                    }
                }
            }
        }
        items(state.messages, key = { it.id }) { message -> Bubble(message, tools) }
        if (state.isReplying) item { Working("Thinking…") }
    }
    if (!isCramped()) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
        var choosing by remember { mutableStateOf(false) }
        Box {
            MenuButton(state.role.title, "Choose how it answers", { choosing = true })
            AppMenu(choosing, { choosing = false }) {
                for (role in ChatRolePreset.entries) AppMenuItem(role.title, { viewModel.setRole(role); choosing = false }, chosen = role == state.role)
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).toggleable(state.thinkLonger, role = Role.Switch, onValueChange = viewModel::setThinkLonger).padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            Text("Think longer", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Toggle(state.thinkLonger, Modifier.graphicsLayer { scaleX = 0.76f; scaleY = 0.76f })
        }
        if (state.messages.isNotEmpty()) AppButton("New chat", viewModel::clearChat, Modifier.padding(start = 6.dp), ButtonLook.PAPER, small = true)
    }
    PromptBar("Ask a question", state, tools, busy = state.isReplying, onStop = viewModel::stopReply, onSend = viewModel::send, sendWithoutText = true)
}

private val SUGGESTIONS = listOf(
    AppIcons.Done to "Check my working on this page",
    AppIcons.Steps to "Explain this page step by step",
    AppIcons.Exam to "Give me a practice question like this one",
)

@Composable
private fun Working(text: String, modifier: Modifier = Modifier) = Row(
    modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    CircularProgressIndicator(Modifier.size(19.dp), strokeWidth = 2.dp)
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Questions are grey slips at the side, answers a white sheet as wide as the screen allows. */
@Composable
private fun Bubble(message: StudioMessage, tools: StudioTools) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Column(horizontalAlignment = if (message.isUser) Alignment.End else Alignment.Start, modifier = Modifier.fillMaxWidth()) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = if (message.isUser) colors.surfaceContainerHighest else colors.surface,
            contentColor = colors.onSurface,
            modifier = Modifier.widthIn(max = 640.dp).then(if (message.isUser) Modifier.padding(start = 48.dp) else Modifier.fillMaxWidth()).testTag(if (message.isUser) "chat_question" else "chat_answer"),
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                message.picture?.let { Picture(it, "Attached picture", Modifier.heightIn(max = 160.dp)) }
                val text = remember(message.text) { if (message.isUser) AnnotatedString(message.text) else richText(message.text) }
                if (message.failed) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(AppIcons.Problem, contentDescription = null, tint = colors.error, modifier = Modifier.padding(top = 1.dp).size(21.dp))
                        Text(text, style = MaterialTheme.typography.bodyLarge)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (message.needsKey) AppButton("Open settings", tools.openSettings, look = ButtonLook.MAIN, small = true)
                        AppButton("Try again", tools.viewModel::askAgain, icon = AppIcons.Again, small = true)
                    }
                } else {
                    SelectionContainer { Text(text, style = MaterialTheme.typography.bodyLarge) }
                    if (!message.isUser) {
                        message.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppButton("Put on page", { tools.putOnPage(richText(message.text).text) }, Modifier.testTag("chat_put_on_page"), icon = AppIcons.Edit, small = true)
                            AppButton("Copy", { context.copyText(richText(message.text).text) }, icon = AppIcons.Copy, small = true)
                            message.badge?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = colors.outline, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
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
    val colors = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = 12.dp).padding(top = 4.dp)) {
        Column(Modifier.softShadow(RoundedCornerShape(26.dp), 6.dp).background(colors.surface, RoundedCornerShape(26.dp)).border(paperEdge(), RoundedCornerShape(26.dp)).padding(5.dp)) {
            state.attachment?.let { picture ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(6.dp)) {
                    Picture(picture, state.attachmentLabel, Modifier.size(54.dp).border(0.8.dp, colors.outlineVariant, RoundedCornerShape(12.dp)))
                    Text(state.attachmentLabel, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    ToolButton(AppIcons.Close, "Remove the picture", viewModel::removeAttachment, iconSize = 20.dp)
                }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Box {
                    ToolButton(AppIcons.Picture, "Add a picture", { menu = true }, Modifier.testTag("studio_attach"))
                    AppMenu(menu, { menu = false }) {
                        AppMenuItem("The open page", { menu = false; tools.attachPage() }, Modifier.testTag("attach_page"), AppIcons.Notes)
                        AppMenuItem("A photo", { menu = false; runCatching { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }, icon = AppIcons.Picture)
                    }
                }
                BasicTextField(
                    text, { text = it }, maxLines = 5, textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface), cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.weight(1f).align(Alignment.CenterVertically).testTag("studio_prompt"),
                    decorationBox = { field ->
                        Box(Modifier.padding(horizontal = 4.dp, vertical = 11.dp)) {
                            if (text.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                            field()
                        }
                    },
                )
                if (busy) RoundButton(AppIcons.Stop, "Stop", onStop, Modifier.testTag("studio_stop"), size = 46.dp)
                else RoundButton(AppIcons.Send, "Send", { onSend(text); text = "" }, Modifier.testTag("studio_send"), size = 46.dp, enabled = canSend)
            }
        }
        if (windowHeight() > 480.dp) Spacer(Modifier.height(8.dp))
        BottomInsetSpacer()
    }
}

@Composable
private fun Problem(problem: StudioProblem, tools: StudioTools, onDiagram: (() -> Unit)? = null) {
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(AppIcons.Problem, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 1.dp).size(21.dp))
                Text(problem.text, style = MaterialTheme.typography.bodyLarge)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (problem.needsKey) AppButton("Open settings", tools.openSettings, look = ButtonLook.MAIN, small = true)
                if (problem.tryDiagram && onDiagram != null) AppButton("Make a diagram instead", onDiagram, small = true)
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
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = SCREEN_EDGE)) {
        Segmented(StudioImageMode.entries, state.imageMode, { it.label }, viewModel::setImageMode, Modifier.widthIn(max = 420.dp).fillMaxWidth())
        Text(state.imageMode.explanation, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state.isDrawing) Working("Drawing. This can take a minute.", Modifier.padding(vertical = 12.dp))
        state.drawProblem?.let { Problem(it, tools, onDiagram = { viewModel.setImageMode(StudioImageMode.DIAGRAM) }) }
        state.drawing?.let { drawing ->
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Picture(drawing.bitmap, drawing.caption.ifBlank { "Drawing" }, Modifier.fillMaxWidth().testTag("studio_picture"))
                    if (drawing.caption.isNotBlank()) Text(drawing.caption, style = MaterialTheme.typography.bodyLarge)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppButton("Share", { if (!shareImage(context, drawing.bitmap)) tools.onNotice("The picture couldn't be shared.") }, icon = AppIcons.Share, small = true)
                        AppButton("Save", { runCatching { save.launch("Drawing.png") }.onFailure { tools.onNotice("This device has no app for saving files.") } }, icon = AppIcons.Save, small = true)
                        Text(drawing.badge, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (state.drawing == null && !state.isDrawing && state.drawProblem == null) {
            EmptyState("What should I draw?", "For example “unit circle with sin and cos marked at 30°”. Add your page to have a sketch redrawn neatly.")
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
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = SCREEN_EDGE)) {
        Segmented(StudioResearchMode.entries, state.researchMode, { it.label }, viewModel::setResearchMode, Modifier.widthIn(max = 420.dp).fillMaxWidth())
        Text(state.researchMode.explanation, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AppField(
            topic, { topic = it }, Modifier.fillMaxWidth().testTag("research_topic"), hint = "What do you want to know?", minLines = 2, maxLines = 5, container = MaterialTheme.colorScheme.surface,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        if (state.isResearching) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Working(state.researchStep ?: "Starting", Modifier.weight(1f))
                AppButton("Stop", viewModel::stopResearch, look = ButtonLook.PAPER, icon = AppIcons.Stop, small = true)
            }
        } else {
            AppButton("Research this", { viewModel.research(topic) }, Modifier.testTag("research_start"), ButtonLook.MAIN, AppIcons.Search, enabled = topic.isNotBlank())
        }
        state.researchProblem?.let { Problem(it, tools) }
        state.report?.let { report ->
            val text = remember(report.text) { richText(report.text) }
            val whole = text.text + if (report.sources.isEmpty()) "" else "\n\nSources\n" + report.sources.joinToString("\n") { "${it.title}: ${it.url}" }
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!report.usedWeb) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(AppIcons.Problem, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(21.dp))
                            Text("Web search wasn't available, so this comes from what the model knows. Check important facts.", style = MaterialTheme.typography.bodyMedium)
                        }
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppButton("Copy", { context.copyText(whole) }, icon = AppIcons.Copy, small = true)
                        AppButton("Share", { shareText(context, state.reportTopic, whole) }, icon = AppIcons.Share, small = true)
                        Text(report.badge, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        BottomInsetSpacer()
        Spacer(Modifier.height(12.dp))
    }
}

private fun shareText(context: Context, subject: String, text: String) {
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(intent, null)) }
}
