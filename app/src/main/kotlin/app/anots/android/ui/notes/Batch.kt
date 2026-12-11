package app.anots.android.ui.notes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import app.anots.android.AppContainer
import app.anots.android.ui.main.LibrarySnapshot
import app.anots.core.vault.Library
import kotlinx.coroutines.launch

/** Multi-selection with batch actions (favorite, move, copy, archive, trash). */
class Selection(val ids: MutableState<Set<String>>) {
    val current get() = ids.value
    fun toggle(id: String) { ids.value = if (id in ids.value) ids.value - id else ids.value + id }
    fun clear() { ids.value = emptySet() }
}

@Composable
fun rememberSelection() = remember { Selection(mutableStateOf(emptySet())) }

@Composable
fun BatchHost(c: AppContainer, lib: Library, snap: LibrarySnapshot, sel: Selection) {
    if (sel.current.isEmpty()) return
    val scope = rememberCoroutineScope()
    var picker by remember { mutableStateOf<String?>(null) } // "move" | "copy"

    fun each(block: suspend (String) -> Unit) {
        val ids = sel.current
        sel.clear()
        scope.launch {
            ids.forEach { runCatching { block(it) } }
            c.sync.requestSync()
        }
    }

    BatchBar(
        count = sel.current.size,
        onClear = sel::clear,
        onFavorite = {
            val all = sel.current.all { id -> snap.notes.find { it.id == id }?.content?.favorite == true }
            each { id -> lib.note(id)?.let { n -> lib.saveNote(id, n.spaceId, n.content.copy(favorite = !all, updatedAt = System.currentTimeMillis())) } }
        },
        onMove = { picker = "move" },
        onCopy = { picker = "copy" },
        onArchive = { each { id -> lib.note(id)?.let { n -> lib.saveNote(id, n.spaceId, n.content.copy(archived = true, updatedAt = System.currentTimeMillis())) } } },
        onTrash = { each { lib.trashNote(it) } },
    )
    picker?.let { mode ->
        SpacePickerDialog(
            title = if (mode == "move") "Mover para…" else "Copiar para…",
            spaces = snap.visibleSpaces,
            unlocked = snap.unlockedSpaces + snap.visibleSpaces.filter { !it.isProtected }.map { it.id },
            onPick = { target ->
                picker = null
                each { id -> if (mode == "move") lib.moveNote(id, target.id) else lib.copyNote(id, target.id) }
            },
            onDismiss = { picker = null },
        )
    }
}
