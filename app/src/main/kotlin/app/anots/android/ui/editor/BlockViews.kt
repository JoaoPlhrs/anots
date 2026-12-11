package app.anots.android.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.anots.android.data.fileSizeLabel
import app.anots.android.ui.main.LocalMain
import app.anots.android.ui.theme.LocalGlass
import app.anots.android.ui.theme.Mono
import app.anots.android.ui.theme.parseColor
import app.anots.core.model.Align
import app.anots.core.model.AttachmentRef
import app.anots.core.model.Block
import app.anots.core.model.Mark
import app.anots.core.model.MarkStyle
import kotlinx.coroutines.launch

/** Renders inline marks (shifted by one for the sentinel) without changing offsets. */
class MarksTransformation(private val marks: List<Mark>, private val linkColor: Color, private val codeBg: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val out = buildAnnotatedString {
            append(text.text)
            val len = text.text.length - 1
            for ((a, b, specs) in RichText.segments(marks, len.coerceAtLeast(0))) {
                addStyle(spanFor(specs, linkColor, codeBg), a + 1, b + 1)
            }
        }
        return TransformedText(out, OffsetMapping.Identity)
    }

    override fun equals(other: Any?) = other is MarksTransformation && other.marks == marks && other.linkColor == linkColor
    override fun hashCode() = marks.hashCode()
}

fun spanFor(specs: Set<MarkSpec>, linkColor: Color, codeBg: Color): SpanStyle {
    var decorations = mutableListOf<TextDecoration>()
    var s = SpanStyle()
    for (m in specs) {
        when (m.style) {
            MarkStyle.BOLD -> s = s.copy(fontWeight = FontWeight.Bold)
            MarkStyle.ITALIC -> s = s.copy(fontStyle = FontStyle.Italic)
            MarkStyle.UNDERLINE -> decorations += TextDecoration.Underline
            MarkStyle.STRIKE -> decorations += TextDecoration.LineThrough
            MarkStyle.CODE -> s = s.copy(fontFamily = Mono, background = codeBg)
            MarkStyle.LINK -> { s = s.copy(color = linkColor); decorations += TextDecoration.Underline }
            MarkStyle.COLOR -> m.value?.let { s = s.copy(color = parseColor(it)) }
            MarkStyle.HIGHLIGHT -> m.value?.let { s = s.copy(background = parseColor(it).copy(alpha = 0.45f)) }
        }
    }
    if (decorations.isNotEmpty()) s = s.copy(textDecoration = TextDecoration.combine(decorations))
    return s
}

@Composable
fun textStyleFor(b: Block): TextStyle {
    val t = MaterialTheme.typography
    val base = when (b) {
        is Block.Paragraph -> when (b.style) {
            app.anots.core.model.TextStyle.TITLE -> t.headlineMedium
            app.anots.core.model.TextStyle.HEADING -> t.titleLarge
            app.anots.core.model.TextStyle.SUBHEADING -> t.titleMedium
            app.anots.core.model.TextStyle.MONO -> t.bodyLarge.copy(fontFamily = Mono)
            else -> t.bodyLarge
        }
        is Block.Quote -> t.bodyLarge.copy(fontStyle = FontStyle.Italic)
        is Block.Code -> t.bodyMedium.copy(fontFamily = Mono)
        else -> t.bodyLarge
    }
    val color = if (b is Block.Check && b.checked) LocalGlass.current.muted else MaterialTheme.colorScheme.onSurface
    val align = when ((b as? Block.Paragraph)?.align) { Align.CENTER -> TextAlign.Center; Align.END -> TextAlign.End; else -> TextAlign.Start }
    return base.copy(color = color, textAlign = align, textDecoration = if (b is Block.Check && b.checked) TextDecoration.LineThrough else null)
}

@Composable
fun TextBlockView(state: EditorState, eb: EditBlock, number: Int) {
    val b = eb.block
    val focus = remember { FocusRequester() }
    val g = LocalGlass.current
    val primary = MaterialTheme.colorScheme.primary
    LaunchedEffect(state.focusRequest) {
        if (state.focusRequest == eb.id) {
            runCatching { focus.requestFocus() }
            state.focusRequest = null
        }
    }
    val transformation = remember(b.marks, primary) { MarksTransformation(b.marks, primary, g.stroke) }
    Row(Modifier.fillMaxWidth().padding(start = (b.indentLevel * 22).dp), verticalAlignment = Alignment.Top) {
        when (b) {
            is Block.Bullet -> Text(if (b.indent % 2 == 0) "•" else "◦", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(22.dp).padding(top = 2.dp), color = primary)
            is Block.Numbered -> Text("$number.", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.widthIn(min = 26.dp).padding(end = 4.dp, top = 2.dp), color = primary)
            is Block.Check -> Checkbox(checked = b.checked, onCheckedChange = { state.toggleCheck(eb.id) }, modifier = Modifier.size(30.dp))
            is Block.Quote -> Box(Modifier.width(4.dp).height(26.dp).background(primary.copy(alpha = 0.6f), RoundedCornerShape(2.dp)))
            else -> Unit
        }
        if (b is Block.Quote || b is Block.Check) Spacer(Modifier.width(8.dp))
        val container = if (b is Block.Code) Modifier.background(g.glassStrong, RoundedCornerShape(12.dp)).border(1.dp, g.stroke, RoundedCornerShape(12.dp)).padding(12.dp) else Modifier.padding(vertical = 4.dp)
        Column(Modifier.weight(1f).then(container)) {
            if (b is Block.Code) {
                var lang by remember(eb.id, state.generation) { mutableStateOf(b.language ?: "") }
                BasicTextField(
                    value = lang,
                    onValueChange = { lang = it; state.setCodeLanguage(eb.id, it) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.labelSmall.copy(color = g.muted),
                    cursorBrush = SolidColor(primary),
                    decorationBox = { inner -> if (lang.isEmpty()) Text("linguagem (opcional)", style = MaterialTheme.typography.labelSmall, color = g.muted.copy(alpha = 0.6f)); inner() },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                )
            }
            val scroll = if (b is Block.Code) Modifier.horizontalScroll(rememberScrollState()) else Modifier
            Box(scroll) {
                BasicTextField(
                    value = eb.value,
                    onValueChange = { state.onBlockValue(eb.id, it) },
                    textStyle = textStyleFor(b),
                    cursorBrush = SolidColor(primary),
                    visualTransformation = transformation,
                    modifier = Modifier
                        .then(if (b is Block.Code) Modifier.widthIn(min = 280.dp) else Modifier.fillMaxWidth())
                        .focusRequester(focus)
                        .onFocusChanged { if (it.isFocused) state.focusedId = eb.id else if (state.focusedId == eb.id && !it.hasFocus) Unit },
                    decorationBox = { inner ->
                        Box {
                            if (eb.content.isEmpty() && state.focusedId == eb.id) {
                                Text(placeholderFor(b), style = textStyleFor(b).copy(color = g.muted.copy(alpha = 0.55f)))
                            }
                            inner()
                        }
                    },
                )
            }
        }
    }
}

private fun placeholderFor(b: Block) = when (b) {
    is Block.Paragraph -> when (b.style) {
        app.anots.core.model.TextStyle.TITLE -> "Título"
        app.anots.core.model.TextStyle.HEADING -> "Cabeçalho"
        app.anots.core.model.TextStyle.SUBHEADING -> "Subcabeçalho"
        else -> "Escreva algo…"
    }
    is Block.Check -> "Tarefa"
    is Block.Bullet, is Block.Numbered -> "Item"
    is Block.Quote -> "Citação"
    is Block.Code -> "Código"
    else -> ""
}

@Composable
fun DividerView(state: EditorState, id: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f), color = LocalGlass.current.stroke, thickness = 1.5.dp)
        IconButton(onClick = { state.removeBlock(id) }, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Outlined.Close, contentDescription = "Remover divisória", modifier = Modifier.size(16.dp), tint = LocalGlass.current.muted)
        }
    }
}

@Composable
fun ImageView(state: EditorState, b: Block.Image, onOpen: (AttachmentRef) -> Unit) {
    val m = LocalMain.current
    val ref = state.attachment(b.attachmentId)
    var bmp by remember(b.attachmentId) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(b.attachmentId) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(b.attachmentId, attempt) {
        if (ref == null) { failed = true; return@LaunchedEffect }
        failed = false
        bmp = runCatching { m.c.attachments.bitmap(ref) }.getOrNull()
        failed = bmp == null
    }
    val g = LocalGlass.current
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Box(Modifier.fillMaxWidth().heightIn(min = 120.dp).background(g.glass, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
            val image = bmp
            when {
                image != null -> Image(
                    image.asImageBitmap(), contentDescription = b.caption.ifBlank { "Imagem" },
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth().clickable { ref?.let(onOpen) },
                )
                failed -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(20.dp)) {
                    Icon(Icons.Outlined.Image, contentDescription = null, tint = g.muted)
                    Text("Imagem ainda não disponível neste aparelho. Ela aparece quando o aparelho de origem terminar de enviar.", style = MaterialTheme.typography.bodySmall, color = g.muted, textAlign = TextAlign.Center)
                    TextButton(onClick = { attempt++ }) { Icon(Icons.Outlined.Refresh, null); Text("Tentar de novo") }
                }
                else -> CircularProgressIndicator(Modifier.size(28.dp))
            }
            IconButton(onClick = { state.removeBlock(b.id) }, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).background(g.glassStrong, RoundedCornerShape(50))) {
                Icon(Icons.Outlined.Close, contentDescription = "Remover imagem")
            }
        }
        var caption by remember(b.id, state.generation) { mutableStateOf(b.caption) }
        BasicTextField(
            value = caption,
            onValueChange = { caption = it.take(300); state.replaceBlock(b.id, b.copy(caption = caption)) },
            textStyle = MaterialTheme.typography.bodySmall.copy(color = g.muted, textAlign = TextAlign.Center),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorationBox = { inner -> Box(contentAlignment = Alignment.Center) { if (caption.isEmpty()) Text("Adicionar legenda", style = MaterialTheme.typography.bodySmall, color = g.muted.copy(alpha = 0.5f)); inner() } },
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
    }
}

@Composable
fun FileView(state: EditorState, b: Block.File, onOpen: (AttachmentRef) -> Unit) {
    val ref = state.attachment(b.attachmentId)
    val g = LocalGlass.current
    val ctx = LocalContext.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).background(g.glass, RoundedCornerShape(14.dp)).border(1.dp, g.stroke, RoundedCornerShape(14.dp))
            .clickable(enabled = ref != null) { ref?.let(onOpen) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.AttachFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(ref?.name ?: "Anexo indisponível", style = MaterialTheme.typography.bodyMedium)
            if (ref != null) Text(ctx.fileSizeLabel(ref.size) + " · " + ref.mime, style = MaterialTheme.typography.bodySmall, color = g.muted)
        }
        if (ref != null) Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Abrir", tint = g.muted)
        IconButton(onClick = { state.removeBlock(b.id) }) { Icon(Icons.Outlined.Close, contentDescription = "Remover anexo") }
    }
}

@Composable
fun TableView(state: EditorState, b: Block.Table) {
    val g = LocalGlass.current
    val cols = b.rows.maxOfOrNull { it.size } ?: 1
    val rows = b.rows.map { r -> r + List(cols - r.size) { "" } }
    fun update(newRows: List<List<String>>, undoable: Boolean = true) = state.replaceBlock(b.id, b.copy(rows = newRows), undoable)
    var active by remember(b.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Box(Modifier.horizontalScroll(rememberScrollState())) {
            Column(Modifier.border(1.dp, g.stroke, RoundedCornerShape(10.dp)).width(IntrinsicSize.Max)) {
                rows.forEachIndexed { ri, r ->
                    Row(Modifier.height(IntrinsicSize.Min)) {
                        r.forEachIndexed { ci, cell ->
                            var v by remember(b.id, ri, ci, state.generation) { mutableStateOf(cell) }
                            BasicTextField(
                                value = v,
                                onValueChange = { nv ->
                                    v = nv.take(2000)
                                    update(rows.mapIndexed { i, row -> if (i == ri) row.mapIndexed { j, x -> if (j == ci) v else x } else row })
                                },
                                textStyle = (if (ri == 0) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium).copy(color = MaterialTheme.colorScheme.onSurface),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .widthIn(min = 110.dp, max = 240.dp)
                                    .background(if (ri == 0) g.glassStrong else Color.Transparent)
                                    .border(0.5.dp, g.stroke)
                                    .padding(8.dp)
                                    .onFocusChanged { if (it.isFocused) { active = true; state.focusedId = null } },
                            )
                        }
                    }
                }
            }
        }
        if (active) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                TextButton(onClick = { update(rows + listOf(List(cols) { "" })) }) { Icon(Icons.Outlined.Add, null); Text("Linha") }
                TextButton(onClick = { update(rows.map { it + "" }) }, enabled = cols < 12) { Icon(Icons.Outlined.Add, null); Text("Coluna") }
                TextButton(onClick = { update(rows.dropLast(1)) }, enabled = rows.size > 1) { Icon(Icons.Outlined.Remove, null); Text("Linha") }
                TextButton(onClick = { update(rows.map { it.dropLast(1) }) }, enabled = cols > 1) { Icon(Icons.Outlined.Remove, null); Text("Coluna") }
                TextButton(onClick = { state.removeBlock(b.id) }) { Icon(Icons.Outlined.Close, null); Text("Tabela") }
            }
        }
    }
}

