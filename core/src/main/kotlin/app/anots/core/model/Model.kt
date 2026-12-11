package app.anots.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Note types offered when creating a note. FREE is the default. */
@Serializable
enum class NoteType { FREE, CHECKLIST, JOURNAL, LIST, TABLE, VISUAL, CODE }

/** Inline formatting applied to a range [start, end) of a block's text. */
@Serializable
data class Mark(
    val start: Int,
    val end: Int,
    val style: MarkStyle,
    /** URL for LINK, ARGB colour (as hex "#AARRGGBB") for COLOR / HIGHLIGHT. */
    val value: String? = null,
)

@Serializable
enum class MarkStyle { BOLD, ITALIC, UNDERLINE, STRIKE, CODE, LINK, COLOR, HIGHLIGHT }

@Serializable
enum class TextStyle { BODY, TITLE, HEADING, SUBHEADING, MONO }

@Serializable
enum class Align { START, CENTER, END }

/** Structured document blocks. Never arbitrary HTML. */
@Serializable
sealed interface Block {
    val id: String

    @Serializable
    @SerialName("p")
    data class Paragraph(
        override val id: String,
        val text: String = "",
        val marks: List<Mark> = emptyList(),
        val style: TextStyle = TextStyle.BODY,
        val align: Align = Align.START,
        val indent: Int = 0,
    ) : Block

    @Serializable
    @SerialName("bullet")
    data class Bullet(override val id: String, val text: String = "", val marks: List<Mark> = emptyList(), val indent: Int = 0) : Block

    @Serializable
    @SerialName("numbered")
    data class Numbered(override val id: String, val text: String = "", val marks: List<Mark> = emptyList(), val indent: Int = 0) : Block

    @Serializable
    @SerialName("check")
    data class Check(
        override val id: String,
        val text: String = "",
        val marks: List<Mark> = emptyList(),
        val checked: Boolean = false,
        val indent: Int = 0,
    ) : Block

    @Serializable
    @SerialName("quote")
    data class Quote(override val id: String, val text: String = "", val marks: List<Mark> = emptyList()) : Block

    @Serializable
    @SerialName("divider")
    data class Divider(override val id: String) : Block

    @Serializable
    @SerialName("code")
    data class Code(override val id: String, val text: String = "", val language: String? = null) : Block

    @Serializable
    @SerialName("image")
    data class Image(override val id: String, val attachmentId: String, val caption: String = "") : Block

    @Serializable
    @SerialName("file")
    data class File(override val id: String, val attachmentId: String) : Block

    @Serializable
    @SerialName("table")
    data class Table(override val id: String, val rows: List<List<String>> = listOf(listOf("", ""), listOf("", ""))) : Block
}

/** Blocks that hold editable rich text. */
val Block.richText: String?
    get() = when (this) {
        is Block.Paragraph -> text
        is Block.Bullet -> text
        is Block.Numbered -> text
        is Block.Check -> text
        is Block.Quote -> text
        is Block.Code -> text
        else -> null
    }

/** Reference to an encrypted attachment stored remotely. [fileKey] never leaves the device unencrypted. */
@Serializable
data class AttachmentRef(
    val id: String,
    val name: String,
    val mime: String,
    val size: Long,
    /** Base64url of the 32-byte per-file AES key. Lives only inside the encrypted note payload. */
    val fileKey: String,
    val width: Int? = null,
    val height: Int? = null,
)

/** Decrypted note content. Everything here is private and is encrypted before leaving memory. */
@Serializable
data class NoteContent(
    val v: Int = 1,
    val type: NoteType = NoteType.FREE,
    val title: String = "",
    val blocks: List<Block> = emptyList(),
    val tags: List<String> = emptyList(),
    val pinned: Boolean = false,
    val favorite: Boolean = false,
    val archived: Boolean = false,
    /** Epoch millis when moved to the trash; null when not trashed. */
    val trashedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
    /** For journal entries: the day the entry belongs to (ISO yyyy-MM-dd). */
    val journalDate: String? = null,
    val attachments: List<AttachmentRef> = emptyList(),
    /** Set on a copy created by conflict resolution: id of the original note. */
    val conflictOf: String? = null,
    val manualOrder: Double = 0.0,
)

@Serializable
enum class SortOrder { MODIFIED, CREATED, TITLE, MANUAL }

@Serializable
enum class SpaceLayout { LIST, GRID }

/** Decrypted space metadata (encrypted with the VMK-derived space-meta key). */
@Serializable
data class SpaceMeta(
    val v: Int = 1,
    val name: String,
    val description: String = "",
    /** Icon identifier from the app's icon set, or an emoji. */
    val icon: String = "notes",
    /** ARGB colour as "#AARRGGBB". */
    val color: String = "#FF4F7CFF",
    val coverAttachment: AttachmentRef? = null,
    val order: Double = 0.0,
    val favorite: Boolean = false,
    val archived: Boolean = false,
    val trashedAt: Long? = null,
    val layout: SpaceLayout = SpaceLayout.LIST,
    val sort: SortOrder = SortOrder.MODIFIED,
    val tags: List<String> = emptyList(),
    val createdAt: Long,
    val updatedAt: Long,
    /** Content-key protection. */
    val protection: SpaceProtection,
)

@Serializable
sealed interface SpaceProtection {
    /** Space key wrapped with the VMK-derived wrap key. */
    @Serializable
    @SerialName("vault")
    data class Vault(val wrappedKey: String) : SpaceProtection

    /** Space key wrapped with a key derived from VMK + space password (Argon2id). */
    @Serializable
    @SerialName("password")
    data class Password(
        val wrappedKey: String,
        val salt: String,
        val params: app.anots.core.crypto.Argon2Params,
        /** Optional auto-lock timeout for this space, in seconds. */
        val autoLockSeconds: Int = 300,
    ) : SpaceProtection
}

fun NoteContent.plainText(): String = buildString {
    for (b in blocks) {
        val t = when (b) {
            is Block.Table -> b.rows.joinToString("\n") { it.joinToString("\t") }
            is Block.Image -> b.caption
            else -> b.richText
        }
        if (!t.isNullOrEmpty()) { append(t); append('\n') }
    }
}.trimEnd()

fun NoteContent.preview(maxLen: Int = 160): String = plainText().replace('\n', ' ').take(maxLen)
