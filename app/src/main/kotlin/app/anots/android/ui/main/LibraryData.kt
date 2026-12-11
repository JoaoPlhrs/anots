package app.anots.android.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import app.anots.android.AppContainer
import app.anots.core.vault.Library
import app.anots.core.vault.LockedNote
import app.anots.core.vault.Note
import app.anots.core.vault.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest

/** Decrypted, in-memory view of the library. Never persisted. */
data class LibrarySnapshot(
    val spaces: List<Space>,
    val notes: List<Note>,
    val locked: List<LockedNote>,
    val unlockedSpaces: Set<String>,
) {
    private val spaceById = spaces.associateBy { it.id }
    fun space(id: String) = spaceById[id]

    /** Notes visible in normal lists: not trashed/archived, in a space that is not trashed/archived. */
    val active: List<Note> by lazy {
        notes.filter { n ->
            n.content.trashedAt == null && !n.content.archived &&
                spaceById[n.spaceId]?.let { it.meta.trashedAt == null && !it.meta.archived } == true
        }
    }
    val trashed by lazy { notes.filter { it.content.trashedAt != null } }
    val archived by lazy { notes.filter { it.content.archived && it.content.trashedAt == null } }
    val favorites by lazy { active.filter { it.content.favorite } }
    val visibleSpaces by lazy { spaces.filter { it.meta.trashedAt == null && !it.meta.archived } }
    val tags by lazy { active.flatMap { it.content.tags }.distinct().sorted() }

    fun lockedCount(spaceId: String) = locked.count { it.spaceId == spaceId }
}

@OptIn(ExperimentalCoroutinesApi::class)
fun libraryFlow(c: AppContainer, lib: Library): Flow<LibrarySnapshot> =
    combine(c.db.records().observeVersion(), c.session.keysVersion) { v, k -> v to k }
        .mapLatest {
            val spaces = lib.spaces(includeTrashed = true)
            val (notes, locked) = lib.notes()
            val unlocked = spaces.filter { lib.isSpaceUnlocked(it.id) }.map { it.id }.toSet()
            LibrarySnapshot(spaces, notes, locked, unlocked)
        }
        .flowOn(Dispatchers.Default)

@Composable
fun rememberLibrary(c: AppContainer, lib: Library): State<LibrarySnapshot?> {
    val flow = remember(lib) { libraryFlow(c, lib) }
    return flow.collectAsState(initial = null)
}
