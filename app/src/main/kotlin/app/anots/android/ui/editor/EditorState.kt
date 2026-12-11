package app.anots.android.ui.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import app.anots.core.model.Align
import app.anots.core.model.AttachmentRef
import app.anots.core.model.Block
import app.anots.core.model.Mark
import app.anots.core.model.MarkStyle
import app.anots.core.model.NoteContent

/**
 * Invisible sentinel placed before every text block's content. Soft keyboards do not send key
 * events for Backspace, so deleting this character is how "Backspace at the start of a block"
 * (merge with the previous block / leave a list) is detected.
 */
const val ZW = '​'

/** One editable block. [value] holds the sentinel + content and the IME state; [block] the document data. */
class EditBlock(initial: Block) {
    val id: String = initial.id
    var block by mutableStateOf(initial)
    var value by mutableStateOf(TextFieldValue(ZW + initial.richTextOrEmpty(), TextRange(1 + initial.richTextOrEmpty().length)))

    val content: String get() = value.text.drop(1)

    /** Selection in content coordinates. */
    val selection: TextRange
        get() = TextRange((value.selection.start - 1).coerceAtLeast(0), (value.selection.end - 1).coerceAtLeast(0))

    fun setContent(text: String, marks: List<Mark>, cursor: Int) {
        block = BlockOps.withText(block, text, marks)
        value = TextFieldValue(ZW + text, TextRange(1 + cursor.coerceIn(0, text.length)))
    }
}

private data class Snapshot(val title: String, val blocks: List<Block>)

/** Editor model: pure state transitions, no I/O. Saving is done by the screen. */
class EditorState(content: NoteContent) {
    var base by mutableStateOf(content)
        private set
    var title by mutableStateOf(TextFieldValue(content.title))
    val blocks = mutableStateListOf<EditBlock>()
    var focusedId by mutableStateOf<String?>(null)

    /** Styles chosen with a collapsed selection, applied to the next typed text. Null = inherit. */
    var typing by mutableStateOf<Set<MarkSpec>?>(null)

    /** Incremented whenever the document changes; the screen autosaves on it. */
    var version by mutableIntStateOf(0)
        private set

    /** Incremented when blocks are replaced wholesale (undo/redo/reload) so cell editors reset. */
    var generation by mutableIntStateOf(0)
        private set

    /** Id of the block that should receive focus (consumed by the UI). */
    var focusRequest by mutableStateOf<String?>(null)

    private val undo = ArrayDeque<Snapshot>()
    private val redo = ArrayDeque<Snapshot>()
    private var lastUndoPush = 0L
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    init {
        load(content)
    }

    fun load(content: NoteContent) {
        base = content
        title = TextFieldValue(content.title, TextRange(content.title.length))
        blocks.clear()
        val list = content.blocks.ifEmpty { listOf(Block.Paragraph(newId())) }
        blocks.addAll(list.map { EditBlock(it) })
        ensureTrailingText()
        generation++
    }

    fun toContent(now: Long): NoteContent = base.copy(
        title = title.text.replace('\n', ' ').trim().take(500),
        blocks = blocks.map { it.block },
        attachments = base.attachments.filter { a -> blocks.any { b -> b.block.refersTo(a.id) } },
        updatedAt = now,
    )

    fun updateMeta(change: (NoteContent) -> NoteContent) {
        base = change(base)
        version++
    }

    private fun changed() {
        version++
        canUndo = undo.isNotEmpty()
        canRedo = redo.isNotEmpty()
    }

    // ---------- undo / redo ----------

    private fun snapshot() = Snapshot(title.text, blocks.map { it.block })

    /** Records the state before a change. Typing bursts within 800 ms share one undo step. */
    fun checkpoint(force: Boolean = false, now: Long = System.currentTimeMillis()) {
        if (!force && now - lastUndoPush < 800) return
        undo.addLast(snapshot())
        if (undo.size > 200) undo.removeFirst()
        redo.clear()
        lastUndoPush = now
        canUndo = true
        canRedo = false
    }

    fun undo() {
        val s = undo.removeLastOrNull() ?: return
        redo.addLast(snapshot())
        restore(s)
    }

    fun redo() {
        val s = redo.removeLastOrNull() ?: return
        undo.addLast(snapshot())
        restore(s)
    }

    private fun restore(s: Snapshot) {
        title = TextFieldValue(s.title, TextRange(s.title.length))
        val focus = focusedId
        blocks.clear()
        blocks.addAll(s.blocks.map { EditBlock(it) })
        ensureTrailingText()
        generation++
        lastUndoPush = 0
        if (focus != null && blocks.any { it.id == focus }) focusRequest = focus
        changed()
    }

    // ---------- text editing ----------

    /** Returns true when Enter was pressed (the caller moves focus to the body). */
    fun onTitleChange(v: TextFieldValue): Boolean {
        val enter = v.text.contains('\n')
        val clean = v.text.replace("\n", "")
        if (clean != title.text) {
            checkpoint()
            title = TextFieldValue(clean, TextRange(minOf(v.selection.start, clean.length), minOf(v.selection.end, clean.length)), if (enter) null else v.composition)
            changed()
        } else {
            title = if (enter) title else v
        }
        if (enter) blocks.firstOrNull()?.let { focusRequest = it.id }
        return enter
    }

    fun index(id: String) = blocks.indexOfFirst { it.id == id }

    /** Handles every value change of a text block (typing, IME, paste, Enter, Backspace-at-start). */
    fun onBlockValue(id: String, newValue: TextFieldValue) {
        val i = index(id)
        if (i < 0) return
        val eb = blocks[i]
        val old = eb.value
        val oldContent = eb.content

        // Backspace at the very start: the sentinel was deleted.
        if (!newValue.text.startsWith(ZW)) {
            if (old.selection.collapsed && old.selection.start <= 1 && newValue.text == old.text.drop(1)) {
                backspaceAtStart(i)
                return
            }
        }
        var raw = newValue.text.replace(ZW.toString(), "")
        val isCode = eb.block is Block.Code
        var sel = newValue.selection
        // Map selection to content coordinates: positions before the (possibly removed) sentinel clamp to 0.
        val shift = if (newValue.text.startsWith(ZW)) 1 else 0
        var cs = (sel.start - shift).coerceIn(0, raw.length)
        var ce = (sel.end - shift).coerceIn(0, raw.length)

        if (raw == oldContent) {
            // Selection / composition change only.
            if (sel != old.selection) typing = null
            eb.value = TextFieldValue(ZW + raw, TextRange(cs + 1, ce + 1), newValue.composition?.let { TextRange((it.start - shift + 1).coerceAtLeast(1), (it.end - shift + 1).coerceAtLeast(1)) })
            return
        }

        checkpoint()
        if (!isCode && raw.contains('\n')) {
            enter(i, oldContent, raw)
            return
        }
        val marks = if (isCode) emptyList() else RichText.applyEdit(oldContent, raw, eb.block.marks, typing)
        eb.block = BlockOps.withText(eb.block, raw, marks)
        eb.value = TextFieldValue(
            ZW + raw,
            TextRange(cs + 1, ce + 1),
            newValue.composition?.let { TextRange((it.start - shift + 1).coerceIn(1, raw.length + 1), (it.end - shift + 1).coerceIn(1, raw.length + 1)) },
        )
        changed()
    }

    private fun enter(i: Int, oldContent: String, raw: String) {
        val eb = blocks[i]
        val b = eb.block
        // Enter on an empty list item / quote leaves the list.
        if (oldContent.isEmpty() && raw == "\n" && (b.continuesOnEnter || b is Block.Quote || b.indentLevel > 0)) {
            eb.block = if (b.indentLevel > 0 && b.continuesOnEnter) BlockOps.indent(b, -1) else BlockOps.convert(b, TextKind.BODY)
            eb.setContent("", emptyList(), 0)
            changed()
            return
        }
        // Enter at the start of a non-empty block: open an empty line above, keep this block as is.
        if (oldContent.isNotEmpty() && raw == "\n" + oldContent) {
            val above = if (b.continuesOnEnter) BlockOps.successor(b, "", emptyList()) else Block.Paragraph(newId())
            blocks.add(i, EditBlock(above))
            eb.setContent(oldContent, b.marks, 0)
            focusRequest = eb.id
            changed()
            return
        }
        val marks = RichText.applyEdit(oldContent, raw, b.marks, typing)
        val parts = mutableListOf<Pair<String, List<Mark>>>()
        var rest = raw
        var restMarks = marks
        while (true) {
            val nl = rest.indexOf('\n')
            if (nl < 0) break
            val (l, r) = RichText.split(restMarks, nl, rest.length)
            parts += rest.substring(0, nl) to l
            val after = rest.substring(nl + 1)
            restMarks = RichText.normalize(r.map { it.copy(start = it.start - 1, end = it.end - 1) }, after.length)
            rest = after
        }
        parts += rest to restMarks
        eb.setContent(parts[0].first, parts[0].second, parts[0].first.length)
        var at = i
        var last = eb
        for (p in parts.drop(1)) {
            val nb = EditBlock(BlockOps.successor(last.block, p.first, p.second))
            nb.setContent(p.first, p.second, 0)
            blocks.add(at + 1, nb)
            at++
            last = nb
        }
        typing = null
        focusRequest = last.id
        changed()
    }

    private fun backspaceAtStart(i: Int) {
        val eb = blocks[i]
        val b = eb.block
        checkpoint(force = true)
        val content = eb.content
        when {
            b is Block.Code && content.isNotEmpty() -> eb.setContent(content, emptyList(), 0)
            b.kind != TextKind.BODY -> {
                // Leave list / heading / quote / empty code: becomes body text, same content.
                eb.block = BlockOps.convert(b, TextKind.BODY)
                eb.setContent(content, eb.block.marks, 0)
            }
            b.indentLevel > 0 -> {
                eb.block = BlockOps.indent(b, -1)
                eb.setContent(content, b.marks, 0)
            }
            i == 0 -> eb.setContent(content, b.marks, 0)
            else -> {
                val prev = blocks[i - 1]
                if (prev.block.kind == null) {
                    // Previous is a divider / image / file / table: a divider is removed, others stay.
                    if (prev.block is Block.Divider) blocks.removeAt(i - 1)
                    eb.setContent(content, b.marks, 0)
                } else if (prev.block is Block.Code) {
                    val pc = prev.content
                    prev.setContent(pc + content, emptyList(), pc.length)
                    blocks.removeAt(i)
                    focusRequest = prev.id
                } else {
                    val pc = prev.content
                    val merged = RichText.concat(prev.block.marks, pc.length, b.marks, content.length)
                    prev.setContent(pc + content, merged, pc.length)
                    blocks.removeAt(i)
                    focusRequest = prev.id
                }
            }
        }
        ensureTrailingText()
        changed()
    }

    // ---------- formatting ----------

    val focused: EditBlock? get() = focusedId?.let { id -> blocks.firstOrNull { it.id == id } }

    fun isActive(spec: MarkSpec): Boolean {
        val eb = focused ?: return false
        val s = eb.selection
        return if (s.collapsed) (typing ?: RichText.stylesAt(eb.block.marks, s.start)).any { it.style == spec.style && (spec.value == null || it.value == spec.value) }
        else RichText.covers(eb.block.marks, s.min, s.max, spec)
    }

    fun toggleMark(spec: MarkSpec) {
        val eb = focused ?: return
        if (eb.block is Block.Code) return
        val s = eb.selection
        if (s.collapsed) {
            val cur = typing ?: RichText.stylesAt(eb.block.marks, s.start)
            val sameStyle = cur.filter { it.style == spec.style }
            typing = when {
                spec.style == MarkStyle.COLOR || spec.style == MarkStyle.HIGHLIGHT || spec.style == MarkStyle.LINK ->
                    (cur - sameStyle.toSet()) + (if (spec.value != null) setOf(spec) else emptySet())
                sameStyle.isNotEmpty() -> cur - sameStyle.toSet()
                else -> cur + spec
            }
            return
        }
        checkpoint(force = true)
        val marks = RichText.toggle(eb.block.marks, s.min, s.max, spec, eb.content.length)
        eb.block = BlockOps.withText(eb.block, eb.content, marks)
        changed()
    }

    fun linkAtCursor(): Mark? {
        val eb = focused ?: return null
        val p = eb.selection.start
        return eb.block.marks.firstOrNull { it.style == MarkStyle.LINK && it.start <= p && it.end >= p && it.end > it.start }
    }

    fun setKind(kind: TextKind) {
        val eb = focused ?: return
        checkpoint(force = true)
        val target = if (eb.block.kind == kind && kind != TextKind.BODY) TextKind.BODY else kind
        val cursor = eb.selection.start
        eb.block = BlockOps.convert(eb.block, target)
        eb.setContent(eb.content, eb.block.marks, cursor)
        changed()
    }

    fun indent(delta: Int) {
        val eb = focused ?: return
        checkpoint(force = true)
        eb.block = BlockOps.indent(eb.block, delta)
        changed()
    }

    fun cycleAlign() {
        val eb = focused ?: return
        val p = eb.block as? Block.Paragraph ?: return
        checkpoint(force = true)
        eb.block = p.copy(align = when (p.align) { Align.START -> Align.CENTER; Align.CENTER -> Align.END; Align.END -> Align.START })
        changed()
    }

    fun toggleCheck(id: String) {
        val eb = blocks.firstOrNull { it.id == id } ?: return
        val c = eb.block as? Block.Check ?: return
        checkpoint(force = true)
        eb.block = c.copy(checked = !c.checked)
        changed()
    }

    fun setCodeLanguage(id: String, lang: String) {
        val eb = blocks.firstOrNull { it.id == id } ?: return
        val c = eb.block as? Block.Code ?: return
        eb.block = c.copy(language = lang.take(24).ifBlank { null })
        changed()
    }

    // ---------- non-text blocks ----------

    /** Inserts [b] after the focused block (or at the end) and keeps a text block after it. */
    fun insert(b: Block) {
        checkpoint(force = true)
        val i = focusedId?.let { index(it) }?.takeIf { it >= 0 }
        val at = if (i == null) blocks.size else i + 1
        // If the focused block is an empty paragraph, replace it instead of leaving a gap.
        val focusedEmpty = i != null && blocks[i].block is Block.Paragraph && blocks[i].content.isEmpty()
        if (focusedEmpty) blocks[i!!] = EditBlock(b) else blocks.add(at, EditBlock(b))
        val pos = if (focusedEmpty) i!! else at
        if (pos + 1 >= blocks.size || blocks[pos + 1].block.kind == null) {
            val p = EditBlock(Block.Paragraph(newId()))
            blocks.add(pos + 1, p)
            focusRequest = p.id
        } else {
            focusRequest = blocks[pos + 1].id
        }
        changed()
    }

    fun addAttachment(ref: AttachmentRef, image: Boolean) {
        base = base.copy(attachments = base.attachments + ref)
        insert(if (image) Block.Image(newId(), ref.id) else Block.File(newId(), ref.id))
    }

    fun attachment(id: String): AttachmentRef? = base.attachments.firstOrNull { it.id == id }

    fun removeBlock(id: String) {
        val i = index(id)
        if (i < 0) return
        checkpoint(force = true)
        blocks.removeAt(i)
        ensureTrailingText()
        changed()
    }

    fun replaceBlock(id: String, b: Block, undoable: Boolean = true) {
        val i = index(id)
        if (i < 0) return
        if (undoable) checkpoint()
        blocks[i].block = b
        changed()
    }

    private fun ensureTrailingText() {
        if (blocks.isEmpty() || blocks.last().block.kind == null) blocks.add(EditBlock(Block.Paragraph(newId())))
    }

    // ---------- stats ----------

    fun plainText(): String = buildString {
        append(title.text).append('\n')
        for (b in blocks) {
            when (val x = b.block) {
                is Block.Table -> x.rows.forEach { r -> append(r.joinToString(" ")).append('\n') }
                is Block.Image -> append(x.caption).append('\n')
                else -> append(b.content).append('\n')
            }
        }
    }

    val isEmpty: Boolean
        get() = title.text.isBlank() && base.attachments.isEmpty() && blocks.all { b ->
            when (val x = b.block) {
                is Block.Table -> x.rows.all { r -> r.all { it.isBlank() } }
                is Block.Divider -> false
                is Block.Image, is Block.File -> false
                else -> b.content.isBlank()
            }
        }
}

fun Block.refersTo(attachmentId: String) = (this is Block.Image && this.attachmentId == attachmentId) || (this is Block.File && this.attachmentId == attachmentId)
