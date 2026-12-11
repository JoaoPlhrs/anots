package app.anots.android

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import app.anots.android.ui.editor.EditorState
import app.anots.android.ui.editor.MarkSpec
import app.anots.android.ui.editor.ZW
import app.anots.core.model.Block
import app.anots.core.model.MarkStyle
import app.anots.core.model.NoteContent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class EditorStateTest {
    private fun state(vararg blocks: Block) = EditorState(NoteContent(createdAt = 0, updatedAt = 0, blocks = blocks.toList()))

    private fun EditorState.type(i: Int, content: String, cursor: Int = content.length) =
        onBlockValue(blocks[i].id, TextFieldValue(ZW + content, TextRange(cursor + 1)))

    @Test
    fun enterSplitsParagraph() {
        val s = state(Block.Paragraph("a", "hello world"))
        s.type(0, "hello\n world", 6)
        assertEquals(listOf("hello", " world"), s.blocks.map { it.content })
    }

    @Test
    fun enterContinuesListAndEmptyItemLeavesIt() {
        val s = state(Block.Bullet("a", "one"))
        s.type(0, "one\n")
        assertEquals(2, s.blocks.size)
        assertIs<Block.Bullet>(s.blocks[1].block)
        s.type(1, "\n")
        assertIs<Block.Paragraph>(s.blocks[1].block)
    }

    @Test
    fun backspaceAtStartMergesWithPrevious() {
        val s = state(Block.Paragraph("a", "foo"), Block.Paragraph("b", "bar"))
        s.blocks[1].value = TextFieldValue(ZW + "bar", TextRange(1))
        s.onBlockValue("b", TextFieldValue("bar", TextRange(0)))
        assertEquals(listOf("foobar"), s.blocks.map { it.content })
    }

    @Test
    fun backspaceAtStartOfChecklistConvertsToText() {
        val s = state(Block.Check("a", "task"))
        s.blocks[0].value = TextFieldValue(ZW + "task", TextRange(1))
        s.onBlockValue("a", TextFieldValue("task", TextRange(0)))
        assertIs<Block.Paragraph>(s.blocks[0].block)
        assertEquals("task", s.blocks[0].content)
    }

    @Test
    fun boldSelectionAndUndo() {
        val s = state(Block.Paragraph("a", "hello"))
        s.focusedId = "a"
        s.blocks[0].value = TextFieldValue(ZW + "hello", TextRange(1, 4))
        s.toggleMark(MarkSpec(MarkStyle.BOLD))
        assertEquals(1, (s.blocks[0].block as Block.Paragraph).marks.size)
        assertTrue(s.canUndo)
        s.undo()
        assertEquals(0, (s.blocks[0].block as Block.Paragraph).marks.size)
        s.redo()
        assertEquals(1, (s.blocks[0].block as Block.Paragraph).marks.size)
    }

    @Test
    fun pasteMultipleLinesCreatesBlocks() {
        val s = state(Block.Paragraph("a", ""))
        s.type(0, "l1\nl2\nl3")
        assertEquals(listOf("l1", "l2", "l3"), s.blocks.map { it.content })
    }

    @Test
    fun emptyDetection() {
        val s = state(Block.Paragraph("a", ""))
        assertTrue(s.isEmpty)
        s.type(0, "x")
        assertTrue(!s.isEmpty)
        assertEquals("x", (s.toContent(1).blocks[0] as Block.Paragraph).text)
    }
}
