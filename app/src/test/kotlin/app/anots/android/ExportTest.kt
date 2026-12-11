package app.anots.android

import app.anots.android.data.MarkdownExport
import app.anots.core.model.Block
import app.anots.core.model.Mark
import app.anots.core.model.MarkStyle
import app.anots.core.model.NoteContent
import app.anots.core.model.TextStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExportTest {
    @Test
    fun inlineMarks() {
        assertEquals("**he**llo", MarkdownExport.inline("hello", listOf(Mark(0, 2, MarkStyle.BOLD))))
        assertEquals("[site](https://a.b)", MarkdownExport.inline("site", listOf(Mark(0, 4, MarkStyle.LINK, "https://a.b"))))
        assertEquals("a\\*b", MarkdownExport.inline("a*b", emptyList()))
    }

    @Test
    fun noteToMarkdown() {
        val md = MarkdownExport.note(
            NoteContent(
                title = "T", createdAt = 0, updatedAt = 0, tags = listOf("x"),
                blocks = listOf(
                    Block.Paragraph("1", "Cab", style = TextStyle.HEADING),
                    Block.Check("2", "feito", checked = true),
                    Block.Numbered("3", "um"), Block.Numbered("4", "dois"),
                    Block.Table("5", listOf(listOf("a", "b"), listOf("1", "2"))),
                ),
            ),
        ) { null }
        assertTrue(md.startsWith("# T\n\nEtiquetas: #x"))
        assertTrue("## Cab" in md)
        assertTrue("- [x] feito" in md)
        assertTrue("1. um\n2. dois" in md)
        assertTrue("| a | b |\n| --- | --- |\n| 1 | 2 |" in md)
    }
}
