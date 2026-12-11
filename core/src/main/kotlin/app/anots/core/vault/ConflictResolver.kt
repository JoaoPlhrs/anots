package app.anots.core.vault

import app.anots.core.sync.LocalStore
import app.anots.core.sync.RecordKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Turns conflict entries into visible results once keys are available:
 * - note edited locally vs. any remote change -> a new "conflict copy" note with the local content;
 * - note deleted locally vs. edited remotely -> the remote edit wins (no content is lost);
 * - space metadata -> the local version is re-applied on top of the remote one (metadata only;
 *   the space content key never changes, so notes stay readable either way).
 * Entries whose space is locked are kept for later.
 */
class ConflictResolver(private val store: LocalStore, private val library: Library, private val deviceName: String) {
    suspend fun resolve(): Int {
        var resolved = 0
        for (c in store.conflicts()) {
            val done = when (c.kind) {
                RecordKind.NOTE -> resolveNote(c)
                RecordKind.SPACE -> resolveSpace(c)
                else -> true
            }
            if (done) {
                store.removeConflict(c.id)
                resolved++
            }
        }
        return resolved
    }

    private suspend fun resolveNote(c: app.anots.core.sync.ConflictEntry): Boolean {
        if (c.deleted || c.payload == null) return true
        val spaceId = c.keyId ?: return true
        val key = library.spaceKey(spaceId) ?: return false
        val local = RecordCodec.decodeNote(key, c.recordId, c.payload)
        // If the remote now holds exactly the same content there is nothing to preserve.
        val remote = runCatching { library.note(c.recordId) }.getOrNull()
        if (remote != null && remote.content.copy(updatedAt = 0) == local.copy(updatedAt = 0)) return true
        val stamp = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(c.createdAt))
        val title = (local.title.ifBlank { "Sem título" }) + " (conflito – $deviceName, $stamp)"
        library.saveNote(UUID.randomUUID().toString(), spaceId, local.copy(title = title, conflictOf = c.recordId, pinned = false))
        return true
    }

    private suspend fun resolveSpace(c: app.anots.core.sync.ConflictEntry): Boolean {
        if (c.deleted || c.payload == null) return true
        val local = runCatching { RecordCodec.decodeSpace(library.keys, c.recordId, c.payload) }.getOrNull() ?: return true
        val remote = library.space(c.recordId) ?: return true // deleted remotely: deletion wins for metadata
        library.updateSpace(c.recordId) {
            remote.meta.copy(
                name = local.name, description = local.description, icon = local.icon, color = local.color,
                favorite = local.favorite, archived = local.archived, layout = local.layout, sort = local.sort,
                order = local.order, tags = (remote.meta.tags + local.tags).distinct(),
            )
        }
        return true
    }
}
