package app.anots.android.ui.editor

import app.anots.core.model.Align
import app.anots.core.model.Block
import app.anots.core.model.Mark
import app.anots.core.model.TextStyle
import java.util.UUID

/** Kinds of text block the toolbar can switch between. */
enum class TextKind { BODY, TITLE, HEADING, SUBHEADING, BULLET, NUMBERED, CHECK, QUOTE, CODE }

fun newId(): String = UUID.randomUUID().toString()

val Block.marks: List<Mark>
    get() = when (this) {
        is Block.Paragraph -> marks
        is Block.Bullet -> marks
        is Block.Numbered -> marks
        is Block.Check -> marks
        is Block.Quote -> marks
        else -> emptyList()
    }

val Block.kind: TextKind?
    get() = when (this) {
        is Block.Paragraph -> when (style) {
            TextStyle.TITLE -> TextKind.TITLE
            TextStyle.HEADING -> TextKind.HEADING
            TextStyle.SUBHEADING -> TextKind.SUBHEADING
            else -> TextKind.BODY
        }
        is Block.Bullet -> TextKind.BULLET
        is Block.Numbered -> TextKind.NUMBERED
        is Block.Check -> TextKind.CHECK
        is Block.Quote -> TextKind.QUOTE
        is Block.Code -> TextKind.CODE
        else -> null
    }

val Block.indentLevel: Int
    get() = when (this) {
        is Block.Paragraph -> indent
        is Block.Bullet -> indent
        is Block.Numbered -> indent
        is Block.Check -> indent
        else -> 0
    }

/** True for blocks where Enter continues the same kind (lists). */
val Block.continuesOnEnter: Boolean get() = this is Block.Bullet || this is Block.Numbered || this is Block.Check

object BlockOps {
    const val MAX_INDENT = 6

    fun withText(b: Block, text: String, marks: List<Mark>): Block = when (b) {
        is Block.Paragraph -> b.copy(text = text, marks = marks)
        is Block.Bullet -> b.copy(text = text, marks = marks)
        is Block.Numbered -> b.copy(text = text, marks = marks)
        is Block.Check -> b.copy(text = text, marks = marks)
        is Block.Quote -> b.copy(text = text, marks = marks)
        is Block.Code -> b.copy(text = text)
        else -> b
    }

    /** Changes the block kind, keeping id, text, marks and indent where they apply. */
    fun convert(b: Block, kind: TextKind): Block {
        val text = b.richTextOrEmpty()
        val marks = b.marks
        val indent = b.indentLevel
        val align = (b as? Block.Paragraph)?.align ?: Align.START
        return when (kind) {
            TextKind.BODY -> Block.Paragraph(b.id, text, marks, TextStyle.BODY, align, indent)
            TextKind.TITLE -> Block.Paragraph(b.id, text, marks, TextStyle.TITLE, align, indent)
            TextKind.HEADING -> Block.Paragraph(b.id, text, marks, TextStyle.HEADING, align, indent)
            TextKind.SUBHEADING -> Block.Paragraph(b.id, text, marks, TextStyle.SUBHEADING, align, indent)
            TextKind.BULLET -> Block.Bullet(b.id, text, marks, indent)
            TextKind.NUMBERED -> Block.Numbered(b.id, text, marks, indent)
            TextKind.CHECK -> Block.Check(b.id, text, marks, (b as? Block.Check)?.checked ?: false, indent)
            TextKind.QUOTE -> Block.Quote(b.id, text, marks)
            TextKind.CODE -> Block.Code(b.id, text)
        }
    }

    fun indent(b: Block, delta: Int): Block {
        val v = (b.indentLevel + delta).coerceIn(0, MAX_INDENT)
        return when (b) {
            is Block.Paragraph -> b.copy(indent = v)
            is Block.Bullet -> b.copy(indent = v)
            is Block.Numbered -> b.copy(indent = v)
            is Block.Check -> b.copy(indent = v)
            else -> b
        }
    }

    /** Block created by pressing Enter at the end of [b]. Headings are followed by body text. */
    fun successor(b: Block, text: String, marks: List<Mark>): Block = when (b) {
        is Block.Bullet -> Block.Bullet(newId(), text, marks, b.indent)
        is Block.Numbered -> Block.Numbered(newId(), text, marks, b.indent)
        is Block.Check -> Block.Check(newId(), text, marks, false, b.indent)
        is Block.Paragraph -> Block.Paragraph(newId(), text, marks, if (b.style == TextStyle.MONO) TextStyle.MONO else TextStyle.BODY, b.align, b.indent)
        else -> Block.Paragraph(newId(), text, marks)
    }

    /** Ordinal shown for a numbered item: counts consecutive numbered blocks at the same indent. */
    fun numberFor(blocks: List<Block>, index: Int): Int {
        val b = blocks[index] as? Block.Numbered ?: return 0
        var n = 1
        var i = index - 1
        while (i >= 0) {
            val p = blocks[i]
            if (p is Block.Numbered && p.indent == b.indent) n++
            else if (p is Block.Numbered && p.indent > b.indent) Unit
            else if (p.indentLevel > b.indent && (p is Block.Bullet || p is Block.Check)) Unit
            else break
            i--
        }
        return n
    }

    fun wordCount(text: String): Int = text.split(Regex("\\s+")).count { it.isNotBlank() }
}

fun Block.richTextOrEmpty(): String = when (this) {
    is Block.Paragraph -> text
    is Block.Bullet -> text
    is Block.Numbered -> text
    is Block.Check -> text
    is Block.Quote -> text
    is Block.Code -> text
    else -> ""
}
