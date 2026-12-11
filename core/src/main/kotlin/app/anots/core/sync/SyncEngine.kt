package app.anots.core.sync

import app.anots.core.api.ApiClient
import app.anots.core.api.ApiException
import app.anots.core.api.ChangesResponse
import app.anots.core.api.PushChange
import app.anots.core.api.PushRequest
import app.anots.core.api.PushResponse
import app.anots.core.api.RecordDto
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** The part of the backend the sync engine needs; implemented by [ApiClient] and by test fakes. */
interface SyncApi {
    suspend fun changes(since: Long, limit: Int): ChangesResponse
    suspend fun push(req: PushRequest): PushResponse
    suspend fun uploadAttachment(id: String, encrypted: ByteArray)
}

fun ApiClient.asSyncApi(): SyncApi = object : SyncApi {
    override suspend fun changes(since: Long, limit: Int) = this@asSyncApi.changes(since, limit)
    override suspend fun push(req: PushRequest) = this@asSyncApi.push(req)
    override suspend fun uploadAttachment(id: String, encrypted: ByteArray) = this@asSyncApi.uploadAttachment(id, encrypted)
}

data class SyncReport(
    val pulled: Int,
    val pushed: Int,
    val conflicts: Int,
    val uploaded: Int,
    val pendingAfter: Int,
    /** Attachments that could not be uploaded because of a size or quota limit (kept locally). */
    val blockedUploads: Int = 0,
    val blockedReason: String? = null,
)

/**
 * Local-first replication of encrypted records.
 *
 * Algorithm (see docs/ARCHITECTURE.md, "Sincronização"):
 * 1. upload pending encrypted attachments (so notes never reference missing blobs);
 * 2. pull every change after the local cursor; remote versions replace clean local records;
 *    a dirty local record whose base is older than the remote revision is saved as a conflict entry;
 * 3. push dirty records with their base revision; the server accepts only if the base matches
 *    (optimistic concurrency), otherwise it returns the current version and the local one becomes
 *    a conflict entry. Nothing is overwritten silently: conflict entries are turned into
 *    "conflict copies" by [ConflictResolver] once the vault is unlocked.
 *
 * The engine only handles ciphertext, so it can run while the vault is locked.
 */
class SyncEngine(
    private val api: SyncApi,
    private val store: LocalStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    suspend fun sync(): SyncReport = mutex.withLock {
        val (uploaded, blocked) = uploadAttachments()
        var conflicts = 0
        val pull1 = pull().also { conflicts += it.second }
        val push = push().also { conflicts += it.second }
        // A second pull picks up versions returned by conflicts and keeps the cursor fresh.
        val pull2 = if (push.first > 0 || push.second > 0) pull().also { conflicts += it.second } else 0 to 0
        SyncReport(pull1.first + pull2.first, push.first, conflicts, uploaded, store.dirtyCount(), blocked.size, blocked.firstOrNull())
    }

    /**
     * Uploads pending encrypted attachments. A quota/size refusal does not block note sync:
     * the file stays on the device (still pending) and the reason is reported to the UI.
     */
    private suspend fun uploadAttachments(): Pair<Int, List<String>> {
        var n = 0
        val blocked = mutableListOf<String>()
        for (id in store.pendingUploads()) {
            val bytes = store.readEncryptedAttachment(id)
            if (bytes == null) {
                store.markUploaded(id) // file vanished locally; nothing to upload
                continue
            }
            try {
                api.uploadAttachment(id, bytes)
            } catch (e: ApiException) {
                if (e.isQuota || e.status == 413) {
                    blocked += e.code
                    continue
                }
                throw e
            }
            store.markUploaded(id)
            n++
        }
        return n to blocked
    }

    /** Returns (records applied, conflicts found). */
    private suspend fun pull(): Pair<Int, Int> {
        var applied = 0
        var conflicts = 0
        while (true) {
            val since = store.cursor()
            val page = api.changes(since, PAGE)
            store.transaction {
                for (r in page.changes) {
                    when (applyRemote(r)) {
                        Apply.APPLIED -> applied++
                        Apply.CONFLICT -> { applied++; conflicts++ }
                        Apply.SKIPPED -> {}
                    }
                }
                if (page.cursor > since) store.setCursor(page.cursor)
            }
            if (!page.hasMore || page.changes.isEmpty()) break
        }
        return applied to conflicts
    }

    private enum class Apply { APPLIED, SKIPPED, CONFLICT }

    private suspend fun applyRemote(r: RecordDto): Apply {
        val local = store.get(r.id)
        if (local == null || !local.dirty) {
            if (local != null && local.serverRev >= r.rev) return Apply.SKIPPED
            store.upsert(fromRemote(r, local))
            return Apply.APPLIED
        }
        if (r.rev <= local.serverRev) return Apply.SKIPPED // our base already includes this revision
        if (local.deleted && r.deleted) {
            store.upsert(fromRemote(r, local))
            return Apply.APPLIED
        }
        keepAsConflict(local, r.rev)
        store.upsert(fromRemote(r, local))
        return Apply.CONFLICT
    }

    /** Returns (accepted, conflicts). */
    private suspend fun push(): Pair<Int, Int> {
        var accepted = 0
        var conflicts = 0
        val failed = mutableSetOf<String>()
        repeat(MAX_PUSH_ROUNDS) {
            val dirty = store.dirtyRecords(PAGE).filter { it.id !in failed }
            if (dirty.isEmpty()) return accepted to conflicts
            val toSend = mutableListOf<LocalRecord>()
            for (rec in dirty) {
                if (rec.deleted && rec.serverRev == 0L) {
                    // Created and deleted before ever reaching the server: nothing to tell it.
                    store.transaction {
                        val cur = store.get(rec.id)
                        if (cur != null && cur.localSeq == rec.localSeq) store.upsert(cur.copy(dirty = false))
                    }
                } else {
                    toSend += rec
                }
            }
            if (toSend.isEmpty()) return@repeat
            // Respect the backend limits: at most MAX_PUSH changes and ~MAX_PUSH_BYTES per request.
            var bytes = 0
            val batch = toSend.takeWhile { bytes += (it.payload?.length ?: 0) + 200; bytes <= MAX_PUSH_BYTES }
                .ifEmpty { toSend.take(1) }
                .take(MAX_PUSH)
            toSend.retainAll(batch.toSet())
            val resp = api.push(
                PushRequest(toSend.map { PushChange(it.id, it.kind, it.keyId, it.serverRev, it.deleted, it.payload) }),
            )
            val byId = toSend.associateBy { it.id }
            store.transaction {
                for (res in resp.results) {
                    val sent = byId[res.id] ?: continue
                    when (res.status) {
                        "ok" -> {
                            val cur = store.get(res.id) ?: continue
                            val rev = res.rev ?: continue
                            store.upsert(cur.copy(serverRev = rev, dirty = cur.localSeq != sent.localSeq))
                            accepted++
                        }
                        "conflict" -> {
                            val cur = store.get(res.id) ?: continue
                            val remote = res.current
                            if (remote == null) {
                                // Server lost/purged the record: re-create it from our version.
                                store.upsert(cur.copy(serverRev = 0))
                            } else {
                                if (!(cur.deleted && remote.deleted)) keepAsConflict(cur, remote.rev)
                                store.upsert(fromRemote(remote, cur))
                                conflicts++
                            }
                        }
                        else -> failed += res.id // rejected (too large, invalid): keep local, retry later
                    }
                }
            }
        }
        return accepted to conflicts
    }

    private suspend fun keepAsConflict(local: LocalRecord, remoteRev: Long) {
        store.addConflict(
            ConflictEntry(
                id = UUID.randomUUID().toString(),
                recordId = local.id,
                kind = local.kind,
                keyId = local.keyId,
                payload = local.payload,
                deleted = local.deleted,
                remoteRev = remoteRev,
                createdAt = clock(),
            ),
        )
    }

    private fun fromRemote(r: RecordDto, local: LocalRecord?) = LocalRecord(
        id = r.id,
        kind = r.kind,
        keyId = r.keyId,
        payload = if (r.deleted) null else r.payload,
        deleted = r.deleted,
        serverRev = r.rev,
        dirty = false,
        localSeq = local?.localSeq ?: 0,
        updatedAt = r.updatedAt,
    )

    companion object {
        const val PAGE = 200
        const val MAX_PUSH = 40
        const val MAX_PUSH_BYTES = 2 * 1024 * 1024
        private const val MAX_PUSH_ROUNDS = 200
    }
}

/** Retry policy for network failures: exponential backoff with jitter, capped. */
object Backoff {
    fun delayMillis(attempt: Int, baseMs: Long = 2_000, maxMs: Long = 15 * 60_000): Long {
        val exp = baseMs * (1L shl attempt.coerceIn(0, 20))
        val capped = exp.coerceAtMost(maxMs)
        return capped / 2 + (Math.random() * capped / 2).toLong()
    }

    fun isRetryable(e: Throwable): Boolean = when (e) {
        is app.anots.core.api.NetworkException -> true
        is ApiException -> e.status >= 500 || e.status == 429
        else -> false
    }
}
