package app.anots.android.data

import androidx.room.withTransaction
import app.anots.core.sync.ConflictEntry
import app.anots.core.sync.LocalRecord
import app.anots.core.sync.LocalStore

class RoomLocalStore(private val db: AnotsDatabase, private val files: AttachmentFiles) : LocalStore {
    private val dao = db.records()

    override suspend fun <T> transaction(block: suspend () -> T): T = db.withTransaction { block() }

    override suspend fun cursor(): Long = dao.meta(CURSOR)?.toLongOrNull() ?: 0
    override suspend fun setCursor(value: Long) = dao.setMeta(MetaEntity(CURSOR, value.toString()))

    override suspend fun get(id: String): LocalRecord? = dao.get(id)?.toCore()
    override suspend fun upsert(record: LocalRecord) = dao.upsert(record.toEntity())
    override suspend fun dirtyRecords(limit: Int) = dao.dirty(limit).map { it.toCore() }
    override suspend fun dirtyCount() = dao.dirtyCount()
    override suspend fun allByKind(kind: String) = dao.byKind(kind).map { it.toCore() }

    override suspend fun addConflict(entry: ConflictEntry) = dao.addConflict(
        ConflictEntity(entry.id, entry.recordId, entry.kind, entry.keyId, entry.payload, entry.deleted, entry.remoteRev, entry.createdAt),
    )

    override suspend fun conflicts() = dao.conflicts().map { ConflictEntry(it.id, it.recordId, it.kind, it.keyId, it.payload, it.deleted, it.remoteRev, it.createdAt) }
    override suspend fun removeConflict(id: String) = dao.removeConflict(id)

    override suspend fun pendingUploads() = dao.pendingUploads()
    override suspend fun markUploaded(id: String) = dao.markUploaded(id)
    override suspend fun readEncryptedAttachment(id: String): ByteArray? = files.readEncrypted(id)

    private fun RecordEntity.toCore() = LocalRecord(id, kind, keyId, payload, deleted, serverRev, dirty, localSeq, updatedAt)
    private fun LocalRecord.toEntity() = RecordEntity(id, kind, keyId, payload, deleted, serverRev, dirty, localSeq, updatedAt)

    companion object {
        private const val CURSOR = "sync_cursor"
    }
}
