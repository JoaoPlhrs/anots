package app.anots.android.ui.editor

import app.anots.core.model.Mark
import app.anots.core.model.MarkStyle

/** A formatting style plus its optional value (URL / colour). */
data class MarkSpec(val style: MarkStyle, val value: String? = null)

val Mark.spec get() = MarkSpec(style, value)

/**
 * Pure functions that keep inline formatting ranges consistent while text is edited.
 * Ranges are [start, end) in content coordinates.
 */
object RichText {
    /** Styles whose value replaces other values of the same style (only one colour at a time). */
    private val exclusive = setOf(MarkStyle.COLOR, MarkStyle.HIGHLIGHT, MarkStyle.LINK)

    fun normalize(marks: List<Mark>, length: Int): List<Mark> {
        val clamped = marks.map { it.copy(start = it.start.coerceIn(0, length), end = it.end.coerceIn(0, length)) }.filter { it.start < it.end }
        val out = mutableListOf<Mark>()
        for ((spec, group) in clamped.groupBy { it.spec }) {
            val sorted = group.sortedBy { it.start }
            var cur = sorted.first()
            for (m in sorted.drop(1)) {
                cur = if (m.start <= cur.end) cur.copy(end = maxOf(cur.end, m.end)) else { out += cur; m }
            }
            out += cur
        }
        return out.sortedWith(compareBy({ it.start }, { it.style.ordinal }))
    }

    /** Removes [style] (any value, or only [value] if given) from [start, end), splitting ranges as needed. */
    fun remove(marks: List<Mark>, start: Int, end: Int, predicate: (Mark) -> Boolean): List<Mark> {
        if (start >= end) return marks
        val out = mutableListOf<Mark>()
        for (m in marks) {
            if (!predicate(m) || m.end <= start || m.start >= end) {
                out += m
                continue
            }
            if (m.start < start) out += m.copy(end = start)
            if (m.end > end) out += m.copy(start = end)
        }
        return out
    }

    fun covers(marks: List<Mark>, start: Int, end: Int, spec: MarkSpec): Boolean {
        if (start >= end) return false
        var pos = start
        for (m in marks.filter { it.spec == spec }.sortedBy { it.start }) {
            if (m.start > pos) return false
            if (m.end > pos) pos = m.end
            if (pos >= end) return true
        }
        return pos >= end
    }

    /** Toggles a simple style, or sets a valued style (colour/link) on the range; value null removes it. */
    fun toggle(marks: List<Mark>, start: Int, end: Int, spec: MarkSpec, length: Int): List<Mark> {
        if (start >= end) return marks
        if (spec.style in exclusive) {
            val cleared = remove(marks, start, end) { it.style == spec.style }
            return if (spec.value == null) normalize(cleared, length) else normalize(cleared + Mark(start, end, spec.style, spec.value), length)
        }
        return if (covers(marks, start, end, spec)) {
            normalize(remove(marks, start, end) { it.spec == spec }, length)
        } else {
            normalize(marks + Mark(start, end, spec.style, spec.value), length)
        }
    }

    /** Styles active for typing at [pos]: those covering the character before the cursor. */
    fun stylesAt(marks: List<Mark>, pos: Int): Set<MarkSpec> =
        if (pos <= 0) marks.filter { it.start == 0 && it.end > 0 }.map { it.spec }.toSet()
        else marks.filter { it.start < pos && it.end >= pos }.map { it.spec }.toSet()

    /**
     * Adjusts marks after the text changed from [old] to [new] (any single contiguous replacement:
     * typing, deleting, pasting, IME composition). Inserted text gets exactly the [typing] styles;
     * null means "inherit from the character before the insertion" (links do not extend at their end).
     */
    fun applyEdit(old: String, new: String, marks: List<Mark>, typing: Set<MarkSpec>?): List<Mark> {
        if (old == new) return marks
        var p = 0
        val maxP = minOf(old.length, new.length)
        while (p < maxP && old[p] == new[p]) p++
        var s = 0
        while (s < minOf(old.length, new.length) - p && old[old.length - 1 - s] == new[new.length - 1 - s]) s++
        val remStart = p
        val remEnd = old.length - s
        val inserted = new.length - s - p
        val delta = inserted - (remEnd - remStart)

        fun map(x: Int, isEnd: Boolean): Int = when {
            x < remStart -> x
            x == remStart -> if (isEnd || remEnd == remStart) x else x
            x >= remEnd -> x + delta
            else -> remStart
        }

        var out = marks.map { m ->
            val spansInsertion = m.start < remStart && m.end >= remEnd && m.end > remStart
            val start = map(m.start, false)
            val end = if (spansInsertion && m.end == remEnd) remEnd + delta else map(m.end, true)
            m.copy(start = start, end = end)
        }
        if (inserted > 0) {
            val insEnd = p + inserted
            val styles = typing ?: inherited(marks, p)
            out = remove(out, p, insEnd) { true }
            out = out + styles.map { Mark(p, insEnd, it.style, it.value) }
        }
        return normalize(out, new.length)
    }

    private fun inherited(marks: List<Mark>, pos: Int): Set<MarkSpec> =
        if (pos == 0) marks.filter { it.start == 0 && it.end > 0 && it.style != MarkStyle.LINK }.map { it.spec }.toSet()
        else marks.filter { it.start < pos && (it.end > pos || (it.end == pos && it.style != MarkStyle.LINK)) }.map { it.spec }.toSet()

    /** Splits marks at [at] (for Enter): returns marks of the left part and of the right part (rebased to 0). */
    fun split(marks: List<Mark>, at: Int, length: Int): Pair<List<Mark>, List<Mark>> {
        val left = normalize(marks.map { it.copy(end = minOf(it.end, at)) }, at)
        val right = normalize(marks.map { it.copy(start = maxOf(it.start, at) - at, end = it.end - at) }, length - at)
        return left to right
    }

    /** Concatenates two texts' marks (for Backspace merging blocks). */
    fun concat(a: List<Mark>, aLength: Int, b: List<Mark>, bLength: Int): List<Mark> =
        normalize(a + b.map { it.copy(start = it.start + aLength, end = it.end + aLength) }, aLength + bLength)

    /** Boundaries for building per-segment styles. */
    fun segments(marks: List<Mark>, length: Int): List<Triple<Int, Int, Set<MarkSpec>>> {
        val cuts = (marks.flatMap { listOf(it.start, it.end) } + 0 + length).filter { it in 0..length }.distinct().sorted()
        val out = mutableListOf<Triple<Int, Int, Set<MarkSpec>>>()
        for (i in 0 until cuts.size - 1) {
            val a = cuts[i]
            val b = cuts[i + 1]
            if (a >= b) continue
            val specs = marks.filter { it.start <= a && it.end >= b }.map { it.spec }.toSet()
            if (specs.isNotEmpty()) out += Triple(a, b, specs)
        }
        return out
    }
}
