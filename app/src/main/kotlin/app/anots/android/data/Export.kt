package app.anots.android.data

import app.anots.core.model.Align
import app.anots.core.model.Block
import app.anots.core.model.Mark
import app.anots.core.model.MarkStyle
import app.anots.core.model.NoteContent
import app.anots.core.model.TextStyle
import app.anots.core.vault.Library
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Converts notes to Markdown. Pure functions so they can be unit tested. */
object MarkdownExport {
    fun inline(text: String, marks: List<Mark>): String {
        if (marks.isEmpty()) return escape(text)
        val opens = HashMap<Int, MutableList<String>>()
        val closes = HashMap<Int, MutableList<String>>()
        for (m in marks.sortedWith(compareBy({ it.start }, { -it.end }))) {
            val (o, c) = when (m.style) {
                MarkStyle.BOLD -> "**" to "**"
                MarkStyle.ITALIC -> "_" to "_"
                MarkStyle.STRIKE -> "~~" to "~~"
                MarkStyle.CODE -> "`" to "`"
                MarkStyle.UNDERLINE -> "<u>" to "</u>"
                MarkStyle.LINK -> "[" to "](${m.value ?: ""})"
                MarkStyle.HIGHLIGHT -> "==" to "=="
                MarkStyle.COLOR -> "" to ""
            }
            if (o.isEmpty()) continue
            opens.getOrPut(m.start) { mutableListOf() }.add(o)
            closes.getOrPut(m.end) { mutableListOf() }.add(0, c)
        }
        return buildString {
            for (i in 0..text.length) {
                closes[i]?.forEach { append(it) }
                opens[i]?.forEach { append(it) }
                if (i < text.length) append(escape(text[i].toString()))
            }
        }
    }

    private fun escape(s: String) = s.replace(Regex("([\\\\*_`~\\[\\]])"), "\\\\$1")

    fun note(c: NoteContent, attachmentPath: (String) -> String?): String = buildString {
        append("# ").append(c.title.ifBlank { "Sem título" }).append("\n\n")
        val meta = buildList {
            c.journalDate?.let { add("Data: $it") }
            if (c.tags.isNotEmpty()) add("Etiquetas: " + c.tags.joinToString(", ") { "#$it" })
        }
        if (meta.isNotEmpty()) append(meta.joinToString(" · ")).append("\n\n")
        var number = 0
        for (b in c.blocks) {
            if (b !is Block.Numbered) number = 0
            val pad = "  ".repeat(indent(b))
            when (b) {
                is Block.Paragraph -> {
                    val prefix = when (b.style) { TextStyle.TITLE -> "# "; TextStyle.HEADING -> "## "; TextStyle.SUBHEADING -> "### "; else -> "" }
                    val t = inline(b.text, b.marks)
                    append(if (b.align == Align.CENTER) "<p align=\"center\">$t</p>" else pad + prefix + t).append("\n\n")
                }
                is Block.Bullet -> append(pad).append("- ").append(inline(b.text, b.marks)).append('\n')
                is Block.Numbered -> { number++; append(pad).append("$number. ").append(inline(b.text, b.marks)).append('\n') }
                is Block.Check -> append(pad).append(if (b.checked) "- [x] " else "- [ ] ").append(inline(b.text, b.marks)).append('\n')
                is Block.Quote -> append("> ").append(inline(b.text, b.marks)).append("\n\n")
                is Block.Divider -> append("---\n\n")
                is Block.Code -> append("```").append(b.language ?: "").append('\n').append(b.text).append("\n```\n\n")
                is Block.Image -> {
                    val p = attachmentPath(b.attachmentId)
                    append(if (p != null) "![${b.caption}]($p)" else "[imagem indisponível]").append("\n\n")
                }
                is Block.File -> {
                    val ref = c.attachments.firstOrNull { it.id == b.attachmentId }
                    val p = attachmentPath(b.attachmentId)
                    append(if (p != null) "[📎 ${ref?.name ?: "anexo"}]($p)" else "[anexo indisponível]").append("\n\n")
                }
                is Block.Table -> {
                    val cols = b.rows.maxOfOrNull { it.size } ?: 0
                    b.rows.forEachIndexed { i, r ->
                        append("| ").append((r + List(cols - r.size) { "" }).joinToString(" | ") { it.replace("|", "\\|").replace("\n", " ") }).append(" |\n")
                        if (i == 0) append("|").append(" --- |".repeat(cols)).append('\n')
                    }
                    append('\n')
                }
            }
        }
    }.trimEnd() + "\n"

    private fun indent(b: Block) = when (b) {
        is Block.Bullet -> b.indent
        is Block.Numbered -> b.indent
        is Block.Check -> b.indent
        else -> 0
    }

    fun safeName(s: String, fallback: String) = s.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().take(80).ifBlank { fallback }
}

data class ExportResult(val notes: Int, val attachments: Int, val skippedLockedSpaces: Int, val missingAttachments: Int)

/** Writes a ZIP with one folder per space and one Markdown file per note (decrypted on this device). */
suspend fun exportZip(lib: Library, attachments: Attachments, out: OutputStream, includeAttachments: Boolean): ExportResult {
    var notes = 0
    var files = 0
    var missing = 0
    val spaces = lib.spaces()
    val (open, locked) = lib.notes()
    ZipOutputStream(out).use { zip ->
        val usedNames = HashSet<String>()
        fun unique(path: String): String {
            var p = path
            var i = 2
            while (!usedNames.add(p)) { p = path.substringBeforeLast('.') + " ($i)." + path.substringAfterLast('.'); i++ }
            return p
        }
        for (s in spaces) {
            val dir = MarkdownExport.safeName(s.meta.name, "Espaço")
            for (n in open.filter { it.spaceId == s.id && it.content.trashedAt == null }) {
                val paths = HashMap<String, String>()
                if (includeAttachments) {
                    for (a in n.content.attachments) {
                        val bytes = attachments.bytes(a)
                        if (bytes == null) { missing++; continue }
                        val p = unique("$dir/anexos/${a.id.take(8)}-${MarkdownExport.safeName(a.name, "arquivo")}")
                        zip.putNextEntry(ZipEntry(p))
                        zip.write(bytes)
                        zip.closeEntry()
                        app.anots.core.crypto.Bytes.wipe(bytes)
                        paths[a.id] = p.removePrefix("$dir/")
                        files++
                    }
                }
                val name = unique("$dir/" + MarkdownExport.safeName(n.content.title, "Sem título") + ".md")
                zip.putNextEntry(ZipEntry(name))
                zip.write(MarkdownExport.note(n.content) { paths[it] }.toByteArray())
                zip.closeEntry()
                notes++
            }
        }
    }
    return ExportResult(notes, files, locked.map { it.spaceId }.distinct().size, missing)
}
