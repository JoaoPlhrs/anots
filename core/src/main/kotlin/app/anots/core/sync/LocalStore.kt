package app.anots.core.sync

/** Record kinds replicated through the server. */
object RecordKind {
    const val SPACE = "space"
    const val NOTE = "note"
}

/**
 * A replicated record as stored on the device. [payload] is always ciphertext (base64url) and is
 * null only for tombstones. The local database therefore never holds private data in plain text.
 */
data class LocalRecord(
    val id: String,
    val kind: String,
    /** For notes: id of the space whose key encrypts the payload. Null for spaces. */
    val keyId: String?,
    val payload: String?,
    val deleted: Boolean,
    /** Last server revision this record is known to be based on (0 = never uploaded). */
    val serverRev: Long,
    /** True when the record has local changes not yet accepted by the server. */
    val dirty: Boolean,
    /** Incremented on every local write; lets the sync engine detect edits made during a push. */
    val localSeq: Long,
    val updatedAt: Long,
)

/** A local version that lost a race against a newer server version. Kept until resolved. */
data class ConflictEntry(
    val id: String,
    val recordId: String,
    val kind: String,
    val keyId: String?,
    val payload: String?,
    val deleted: Boolean,
    val remoteRev: Long,
    val createdAt: Long,
)

/**
 * Storage abstraction implemented by Room on Android (and by other engines on desktop / tests).
 * Implementations must make [transaction] atomic and durable.
 */
interface LocalStore {
    suspend fun <T> transaction(block: suspend () -> T): T

    suspend fun cursor(): Long
    suspend fun setCursor(value: Long)

    suspend fun get(id: String): LocalRecord?
    suspend fun upsert(record: LocalRecord)
    suspend fun dirtyRecords(limit: Int): List<LocalRecord>
    suspend fun dirtyCount(): Int
    suspend fun allByKind(kind: String): List<LocalRecord>

    suspend fun addConflict(entry: ConflictEntry)
    suspend fun conflicts(): List<ConflictEntry>
    suspend fun removeConflict(id: String)

    /** Attachment ids whose encrypted bytes exist locally but are not yet on the server. */
    suspend fun pendingUploads(): List<String>
    suspend fun markUploaded(id: String)
    suspend fun readEncryptedAttachment(id: String): ByteArray?
}

/** Local writes made by the UI layer. */
suspend fun LocalStore.writeLocal(id: String, kind: String, keyId: String?, payload: String?, deleted: Boolean, now: Long = System.currentTimeMillis()) {
    transaction {
        val existing = get(id)
        upsert(
            LocalRecord(
                id = id,
                kind = kind,
                keyId = keyId,
                payload = if (deleted) null else payload,
                deleted = deleted,
                serverRev = existing?.serverRev ?: 0,
                dirty = true,
                localSeq = (existing?.localSeq ?: 0) + 1,
                updatedAt = now,
            ),
        )
    }
}
