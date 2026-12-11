package app.anots.android

import app.anots.android.ui.editor.MarkSpec
import app.anots.android.ui.editor.RichText
import app.anots.core.model.Mark
import app.anots.core.model.MarkStyle.BOLD
import app.anots.core.model.MarkStyle.COLOR
import app.anots.core.model.MarkStyle.ITALIC
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RichTextTest {
    private val bold = MarkSpec(BOLD)

    @Test
    fun typingInsideBoldExtendsIt() {
        val marks = listOf(Mark(0, 5, BOLD))
        val out = RichText.applyEdit("hello world", "helXlo world", marks, setOf(bold))
        assertEquals(listOf(Mark(0, 6, BOLD)), out)
    }

    @Test
    fun typingAfterBoldWithBoldOffIsPlain() {
        val marks = listOf(Mark(0, 5, BOLD))
        val out = RichText.applyEdit("hello", "hello!", marks, emptySet())
        assertEquals(listOf(Mark(0, 5, BOLD)), out)
    }

    @Test
    fun typingAtEndContinuesBold() {
        val out = RichText.applyEdit("hello", "hello!", listOf(Mark(0, 5, BOLD)), setOf(bold))
        assertEquals(listOf(Mark(0, 6, BOLD)), out)
    }

    @Test
    fun deletingShiftsAndShrinks() {
        val marks = listOf(Mark(6, 11, ITALIC))
        val out = RichText.applyEdit("hello world", "hello wd", marks, emptySet())
        // "orl" deleted at 7..10: italic now covers "wd" = 6..8
        assertEquals(listOf(Mark(6, 8, ITALIC)), out)
        val out2 = RichText.applyEdit("hello world", "world", marks, emptySet())
        assertEquals(listOf(Mark(0, 5, ITALIC)), out2)
    }

    @Test
    fun deletingWholeMarkRemovesIt() {
        assertTrue(RichText.applyEdit("ab cd", "ab ", listOf(Mark(3, 5, BOLD)), emptySet()).isEmpty())
    }

    @Test
    fun toggleAddsAndRemoves() {
        var m = RichText.toggle(emptyList(), 0, 5, bold, 10)
        assertEquals(listOf(Mark(0, 5, BOLD)), m)
        m = RichText.toggle(m, 2, 4, bold, 10)
        assertEquals(listOf(Mark(0, 2, BOLD), Mark(4, 5, BOLD)), m)
        m = RichText.toggle(m, 0, 5, bold, 10)
        assertEquals(listOf(Mark(0, 5, BOLD)), m)
    }

    @Test
    fun colorReplacesPreviousColor() {
        var m = RichText.toggle(emptyList(), 0, 4, MarkSpec(COLOR, "#FFFF0000"), 10)
        m = RichText.toggle(m, 2, 6, MarkSpec(COLOR, "#FF00FF00"), 10)
        assertEquals(listOf(Mark(0, 2, COLOR, "#FFFF0000"), Mark(2, 6, COLOR, "#FF00FF00")), m)
        m = RichText.toggle(m, 0, 6, MarkSpec(COLOR, null), 10)
        assertTrue(m.isEmpty())
    }

    @Test
    fun splitAndConcatRoundTrip() {
        val marks = listOf(Mark(1, 7, BOLD), Mark(8, 10, ITALIC))
        val (l, r) = RichText.split(marks, 5, 10)
        assertEquals(listOf(Mark(1, 5, BOLD)), l)
        assertEquals(listOf(Mark(0, 2, BOLD), Mark(3, 5, ITALIC)), r)
        assertEquals(marks, RichText.concat(l, 5, r, 5))
    }

    @Test
    fun segmentsCombineOverlaps() {
        val segs = RichText.segments(listOf(Mark(0, 4, BOLD), Mark(2, 6, ITALIC)), 8)
        assertEquals(3, segs.size)
        assertEquals(setOf(bold, MarkSpec(ITALIC)), segs[1].third)
    }

    @Test
    fun stylesAtCursor() {
        val marks = listOf(Mark(0, 3, BOLD))
        assertEquals(setOf(bold), RichText.stylesAt(marks, 3))
        assertEquals(emptySet(), RichText.stylesAt(marks, 4))
        assertEquals(setOf(bold), RichText.stylesAt(marks, 0))
    }
}

class BlockOpsTest {
    @Test
    fun convertKeepsTextAndMarks() {
        val p = app.anots.core.model.Block.Paragraph("x", "abc", listOf(Mark(0, 1, BOLD)))
        val c = app.anots.android.ui.editor.BlockOps.convert(p, app.anots.android.ui.editor.TextKind.CHECK) as app.anots.core.model.Block.Check
        assertEquals("abc", c.text)
        assertEquals("x", c.id)
        assertEquals(1, c.marks.size)
    }

    @Test
    fun numbering() {
        val n = { id: String, i: Int -> app.anots.core.model.Block.Numbered(id, indent = i) }
        val blocks = listOf(n("a", 0), n("b", 0), n("c", 1), n("d", 0), app.anots.core.model.Block.Paragraph("p"), n("e", 0))
        val nums = blocks.indices.map { app.anots.android.ui.editor.BlockOps.numberFor(blocks, it) }
        assertEquals(listOf(1, 2, 1, 3, 0, 1), nums)
    }
}

class InheritTest {
    @Test
    fun inheritsBoldButNotLinkAtEnd() {
        val marks = listOf(Mark(0, 3, BOLD), Mark(0, 3, app.anots.core.model.MarkStyle.LINK, "https://x"))
        val out = RichText.applyEdit("abc", "abcd", marks, null)
        assertEquals(listOf(Mark(0, 4, BOLD), Mark(0, 3, app.anots.core.model.MarkStyle.LINK, "https://x")), out)
    }
}
