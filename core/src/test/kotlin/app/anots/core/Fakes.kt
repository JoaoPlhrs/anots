package app.anots.core

import app.anots.core.api.ChangesResponse
import app.anots.core.api.PushRequest
import app.anots.core.api.PushResponse
import app.anots.core.api.PushResult
import app.anots.core.api.RecordDto
import app.anots.core.sync.ConflictEntry
import app.anots.core.sync.LocalRecord
import app.anots.core.sync.LocalStore
import app.anots.core.sync.SyncApi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class InMemoryLocalStore : LocalStore {
    val records = linkedMapOf<String, LocalRecord>()
    val conflictList = mutableListOf<ConflictEntry>()
    val attachments = mutableMapOf<String, ByteArray>()
    val pending = mutableSetOf<String>()
    private var cur = 0L
    private val lock = Mutex()
    private var inTx = false

    override suspend fun <T> transaction(block: suspend () -> T): T =
        if (inTx) block() else lock.withLock { inTx = true; try { block() } finally { inTx = false } }

    override suspend fun cursor() = cur
    override suspend fun setCursor(value: Long) { cur = value }
    override suspend fun get(id: String) = records[id]
    override suspend fun upsert(record: LocalRecord) { records[record.id] = record }
    override suspend fun dirtyRecords(limit: Int) = records.values.filter { it.dirty }.take(limit)
    override suspend fun dirtyCount() = records.values.count { it.dirty }
    override suspend fun allByKind(kind: String) = records.values.filter { it.kind == kind }
    override suspend fun addConflict(entry: ConflictEntry) { conflictList += entry }
    override suspend fun conflicts() = conflictList.toList()
    override suspend fun removeConflict(id: String) { conflictList.removeAll { it.id == id } }
    override suspend fun pendingUploads() = pending.toList()
    override suspend fun markUploaded(id: String) { pending.remove(id) }
    override suspend fun readEncryptedAttachment(id: String) = attachments[id]
}

/** In-memory server with the same semantics as backend/src/sync.ts. */
class FakeServer {
    private var seq = 0L
    val records = linkedMapOf<String, RecordDto>()
    val blobs = mutableMapOf<String, ByteArray>()
    var offline = false

    fun api(deviceId: String) = object : SyncApi {
        override suspend fun changes(since: Long, limit: Int): ChangesResponse {
            check(!offline) { "offline" }
            val list = records.values.filter { it.rev > since }.sortedBy { it.rev }.take(limit)
            return ChangesResponse(list, list.lastOrNull()?.rev ?: since, list.size == limit)
        }

        override suspend fun push(req: PushRequest): PushResponse {
            check(!offline) { "offline" }
            return PushResponse(req.changes.map { c ->
                val cur = records[c.id]
                val curRev = cur?.rev ?: 0
                if (curRev != c.baseRev) {
                    PushResult(c.id, "conflict", current = cur)
                } else {
                    val rev = ++seq
                    records[c.id] = RecordDto(c.id, c.kind, c.keyId, rev, c.deleted, if (c.deleted) null else c.payload, rev, deviceId)
                    PushResult(c.id, "ok", rev)
                }
            })
        }

        override suspend fun uploadAttachment(id: String, encrypted: ByteArray) {
            check(!offline) { "offline" }
            blobs[id] = encrypted
        }
    }
}
