package app.anots.core.vault

import app.anots.core.crypto.Argon2Params
import app.anots.core.crypto.Bytes
import app.anots.core.crypto.Kdf
import app.anots.core.crypto.VaultKeys
import app.anots.core.crypto.WrongSecretException
import app.anots.core.model.NoteContent
import app.anots.core.model.SpaceMeta
import app.anots.core.model.SpaceProtection
import app.anots.core.sync.LocalStore
import app.anots.core.sync.RecordKind
import app.anots.core.sync.writeLocal
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class Space(val id: String, val meta: SpaceMeta, val serverRev: Long, val dirty: Boolean) {
    val isProtected get() = meta.protection is SpaceProtection.Password
}

data class Note(val id: String, val spaceId: String, val content: NoteContent, val serverRev: Long, val dirty: Boolean)

/** A note whose space is protected and currently locked: only the id and space are known. */
data class LockedNote(val id: String, val spaceId: String)

class SpaceLockedException(val spaceId: String) : Exception("space is locked")

/**
 * Platform-independent operations on the unlocked vault: create/edit/delete spaces and notes,
 * all encrypted before they reach [LocalStore]. Holds keys in memory only while the vault is
 * unlocked; call [close] to wipe them.
 */
class Library(
    private val store: LocalStore,
    val keys: VaultKeys,
    private val clock: () -> Long = System::currentTimeMillis,
) : AutoCloseable {
    /** Unwrapped space content keys, by space id. Protected spaces appear only after [unlockSpace]. */
    private val spaceKeys = ConcurrentHashMap<String, ByteArray>()
    private val unlockedAt = ConcurrentHashMap<String, Long>()

    // ---------- spaces ----------

    suspend fun spaces(includeTrashed: Boolean = false): List<Space> = store.allByKind(RecordKind.SPACE)
        .filter { !it.deleted && it.payload != null }
        .mapNotNull { r ->
            runCatching { Space(r.id, RecordCodec.decodeSpace(keys, r.id, r.payload!!), r.serverRev, r.dirty) }.getOrNull()
        }
        .filter { includeTrashed || it.meta.trashedAt == null }
        .sortedWith(compareByDescending<Space> { it.meta.favorite }.thenBy { it.meta.order }.thenBy { it.meta.name.lowercase() })

    suspend fun space(id: String): Space? {
        val r = store.get(id) ?: return null
        if (r.deleted || r.payload == null || r.kind != RecordKind.SPACE) return null
        return Space(r.id, RecordCodec.decodeSpace(keys, r.id, r.payload), r.serverRev, r.dirty)
    }

    suspend fun createSpace(meta: (now: Long, protection: SpaceProtection) -> SpaceMeta): Space {
        val id = UUID.randomUUID().toString()
        val spaceKey = Bytes.random(32)
        val now = clock()
        val m = meta(now, SpaceProtection.Vault(keys.wrapSpaceKey(id, spaceKey)))
        store.writeLocal(id, RecordKind.SPACE, null, RecordCodec.encodeSpace(keys, id, m), false, now)
        spaceKeys[id] = spaceKey
        return Space(id, m, 0, true)
    }

    suspend fun updateSpace(id: String, change: (SpaceMeta) -> SpaceMeta): Space {
        val current = space(id) ?: error("space not found")
        val updated = change(current.meta).copy(updatedAt = clock(), protection = current.meta.protection)
        store.writeLocal(id, RecordKind.SPACE, null, RecordCodec.encodeSpace(keys, id, updated), false)
        return current.copy(meta = updated, dirty = true)
    }

    /** Protects a space with an additional password. The content key stays the same, so notes are not re-encrypted. */
    suspend fun protectSpace(id: String, password: CharArray, autoLockSeconds: Int = 300, params: Argon2Params = Argon2Params.VAULT) {
        val current = space(id) ?: error("space not found")
        val sk = spaceKey(id) ?: throw SpaceLockedException(id)
        val salt = Bytes.random(Kdf.SALT_SIZE)
        val kek = keys.protectedSpaceKek(id, password, salt, params)
        val protection = try {
            SpaceProtection.Password(keys.wrapProtectedSpaceKey(id, kek, sk), Bytes.b64(salt), params, autoLockSeconds)
        } finally {
            Bytes.wipe(kek)
        }
        val updated = current.meta.copy(protection = protection, updatedAt = clock())
        store.writeLocal(id, RecordKind.SPACE, null, RecordCodec.encodeSpace(keys, id, updated), false)
        unlockedAt[id] = clock()
    }

    /** Removes the extra password (requires the space to be unlocked). */
    suspend fun unprotectSpace(id: String) {
        val current = space(id) ?: error("space not found")
        val sk = spaceKey(id) ?: throw SpaceLockedException(id)
        val updated = current.meta.copy(protection = SpaceProtection.Vault(keys.wrapSpaceKey(id, sk)), updatedAt = clock())
        store.writeLocal(id, RecordKind.SPACE, null, RecordCodec.encodeSpace(keys, id, updated), false)
    }

    /** Throws [WrongSecretException] on a wrong password. */
    suspend fun unlockSpace(id: String, password: CharArray) {
        val s = space(id) ?: error("space not found")
        val p = s.meta.protection as? SpaceProtection.Password ?: return
        val kek = keys.protectedSpaceKek(id, password, Bytes.unb64(p.salt), p.params)
        try {
            spaceKeys[id] = keys.unwrapProtectedSpaceKey(id, kek, p.wrappedKey)
            unlockedAt[id] = clock()
        } finally {
            Bytes.wipe(kek)
        }
    }

    /** Unlock with a space key previously released by a local biometric-protected store. */
    fun unlockSpaceWithKey(id: String, key: ByteArray) {
        spaceKeys[id] = key.copyOf()
        unlockedAt[id] = clock()
    }

    fun lockSpace(id: String) {
        spaceKeys.remove(id)?.let { Bytes.wipe(it) }
        unlockedAt.remove(id)
    }

    /** Locks protected spaces whose auto-lock timeout elapsed. Returns true if any was locked. */
    suspend fun lockExpiredSpaces(now: Long = clock()): Boolean {
        var any = false
        for ((id, at) in unlockedAt.entries.toList()) {
            val p = space(id)?.meta?.protection as? SpaceProtection.Password ?: continue
            if (now - at > p.autoLockSeconds * 1000L) {
                lockSpace(id)
                any = true
            }
        }
        return any
    }

    fun touchSpace(id: String) { if (unlockedAt.containsKey(id)) unlockedAt[id] = clock() }

    suspend fun isSpaceUnlocked(id: String): Boolean = spaceKey(id) != null

    /** Returns the content key, or null when the space is protected and locked. */
    suspend fun spaceKey(id: String): ByteArray? {
        spaceKeys[id]?.let { return it }
        val s = space(id) ?: return null
        return when (val p = s.meta.protection) {
            is SpaceProtection.Vault -> keys.unwrapSpaceKey(id, p.wrappedKey).also { spaceKeys[id] = it }
            is SpaceProtection.Password -> null
        }
    }

    /** Copy of an unlocked protected space key, for wrapping with a biometric Keystore key. */
    suspend fun exportSpaceKey(id: String): ByteArray? = spaceKey(id)?.copyOf()

    suspend fun deleteSpacePermanently(id: String) {
        for (n in store.allByKind(RecordKind.NOTE).filter { it.keyId == id && !it.deleted }) {
            store.writeLocal(n.id, RecordKind.NOTE, id, null, true)
        }
        store.writeLocal(id, RecordKind.SPACE, null, null, true)
        lockSpace(id)
    }

    // ---------- notes ----------

    /**
     * Decrypts notes of unlocked spaces. Notes of locked protected spaces are returned only as
     * [LockedNote] (no title, no preview).
     */
    suspend fun notes(spaceId: String? = null): Pair<List<Note>, List<LockedNote>> {
        val open = mutableListOf<Note>()
        val locked = mutableListOf<LockedNote>()
        for (r in store.allByKind(RecordKind.NOTE)) {
            if (r.deleted || r.payload == null) continue
            val sid = r.keyId ?: continue
            if (spaceId != null && sid != spaceId) continue
            val key = runCatching { spaceKey(sid) }.getOrNull()
            if (key == null) {
                locked += LockedNote(r.id, sid)
                continue
            }
            val content = runCatching { RecordCodec.decodeNote(key, r.id, r.payload) }.getOrNull() ?: continue
            open += Note(r.id, sid, content, r.serverRev, r.dirty)
        }
        return open to locked
    }

    suspend fun note(id: String): Note? {
        val r = store.get(id) ?: return null
        if (r.deleted || r.payload == null || r.kind != RecordKind.NOTE) return null
        val sid = r.keyId ?: return null
        val key = spaceKey(sid) ?: throw SpaceLockedException(sid)
        return Note(id, sid, RecordCodec.decodeNote(key, id, r.payload), r.serverRev, r.dirty)
    }

    suspend fun saveNote(id: String, spaceId: String, content: NoteContent): Note {
        val key = spaceKey(spaceId) ?: throw SpaceLockedException(spaceId)
        store.writeLocal(id, RecordKind.NOTE, spaceId, RecordCodec.encodeNote(key, id, content), false)
        touchSpace(spaceId)
        return Note(id, spaceId, content, store.get(id)?.serverRev ?: 0, true)
    }

    suspend fun createNote(spaceId: String, content: (now: Long) -> NoteContent): Note =
        saveNote(UUID.randomUUID().toString(), spaceId, content(clock()))

    /** Moves a note to another space: re-encrypts it with the target space key. */
    suspend fun moveNote(id: String, targetSpaceId: String): Note {
        val n = note(id) ?: error("note not found")
        return saveNote(id, targetSpaceId, n.content.copy(updatedAt = clock()))
    }

    suspend fun copyNote(id: String, targetSpaceId: String, titleSuffix: String = ""): Note {
        val n = note(id) ?: error("note not found")
        val now = clock()
        return saveNote(
            UUID.randomUUID().toString(),
            targetSpaceId,
            n.content.copy(title = n.content.title + titleSuffix, createdAt = now, updatedAt = now, pinned = false, conflictOf = null),
        )
    }

    suspend fun trashNote(id: String) {
        val n = note(id) ?: return
        saveNote(id, n.spaceId, n.content.copy(trashedAt = clock(), updatedAt = clock()))
    }

    suspend fun restoreNote(id: String) {
        val n = note(id) ?: return
        saveNote(id, n.spaceId, n.content.copy(trashedAt = null, updatedAt = clock()))
    }

    /** Permanent deletion: replaces the record by a tombstone that syncs to other devices. */
    suspend fun deleteNotePermanently(id: String) {
        val r = store.get(id) ?: return
        store.writeLocal(id, RecordKind.NOTE, r.keyId, null, true)
    }

    /** Permanently deletes notes that have been in the trash longer than [retentionDays]. Returns ids purged. */
    suspend fun purgeTrash(retentionDays: Int = 30): List<String> {
        val limit = clock() - retentionDays * 86_400_000L
        val purged = notes().first.filter { it.content.trashedAt != null && it.content.trashedAt < limit }.map { it.id }
        purged.forEach { deleteNotePermanently(it) }
        return purged
    }

    override fun close() {
        spaceKeys.values.forEach { Bytes.wipe(it) }
        spaceKeys.clear()
        unlockedAt.clear()
        keys.close()
    }
}
