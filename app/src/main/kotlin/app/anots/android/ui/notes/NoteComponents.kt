@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.anots.android.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.anots.android.ui.spaces.SpaceIcon
import app.anots.android.ui.theme.Dot
import app.anots.android.ui.theme.GlassCard
import app.anots.android.ui.theme.LocalGlass
import app.anots.android.ui.theme.parseColor
import app.anots.core.model.NoteType
import app.anots.core.model.SortOrder
import app.anots.core.model.preview
import app.anots.core.vault.Note
import app.anots.core.vault.Space
import java.text.DateFormat
import java.util.Date

val NoteType.label: String
    get() = when (this) {
        NoteType.FREE -> "Nota livre"
        NoteType.CHECKLIST -> "Checklist"
        NoteType.JOURNAL -> "Diário"
        NoteType.LIST -> "Lista"
        NoteType.TABLE -> "Tabela"
        NoteType.VISUAL -> "Nota visual"
        NoteType.CODE -> "Nota de código"
    }

val NoteType.icon: ImageVector
    get() = when (this) {
        NoteType.FREE -> Icons.AutoMirrored.Outlined.Notes
        NoteType.CHECKLIST -> Icons.Outlined.CheckBox
        NoteType.JOURNAL -> Icons.Outlined.Today
        NoteType.LIST -> Icons.AutoMirrored.Outlined.List
        NoteType.TABLE -> Icons.Outlined.TableChart
        NoteType.VISUAL -> Icons.Outlined.Image
        NoteType.CODE -> Icons.Outlined.Code
    }

val NoteType.description: String
    get() = when (this) {
        NoteType.FREE -> "Texto com formatação"
        NoteType.CHECKLIST -> "Itens marcáveis"
        NoteType.JOURNAL -> "Registro com data e hora"
        NoteType.LIST -> "Marcadores ou numeração"
        NoteType.TABLE -> "Linhas e colunas"
        NoteType.VISUAL -> "Texto com imagens e anexos"
        NoteType.CODE -> "Blocos de código"
    }

fun sortNotes(notes: List<Note>, order: SortOrder): List<Note> {
    val base = when (order) {
        SortOrder.MODIFIED -> notes.sortedByDescending { it.content.updatedAt }
        SortOrder.CREATED -> notes.sortedByDescending { it.content.createdAt }
        SortOrder.TITLE -> notes.sortedBy { it.content.title.lowercase() }
        SortOrder.MANUAL -> notes.sortedWith(compareBy<Note> { it.content.manualOrder }.thenByDescending { it.content.updatedAt })
    }
    return base.sortedByDescending { it.content.pinned }
}

val SortOrder.label: String
    get() = when (this) {
        SortOrder.MODIFIED -> "Modificação"
        SortOrder.CREATED -> "Criação"
        SortOrder.TITLE -> "Nome"
        SortOrder.MANUAL -> "Ordem manual"
    }

fun formatDate(ms: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

@Composable
fun NoteRow(note: Note, space: Space?, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, showSpace: Boolean = true) {
    val c = note.content
    val g = LocalGlass.current
    GlassCard(
        Modifier
            .fillMaxWidth()
            .let { if (selected) it.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(22.dp)) else it }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        padding = 14.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(c.type.icon, contentDescription = c.type.label, tint = g.muted, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(c.title.ifBlank { "Sem título" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (c.pinned) Icon(Icons.Outlined.PushPin, contentDescription = "Fixada", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            if (c.favorite) Icon(Icons.Outlined.Star, contentDescription = "Favorita", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            if (note.dirty) Dot(MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), 6)
        }
        val preview = c.preview()
        if (preview.isNotBlank()) {
            Text(preview, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (showSpace && space != null) {
                Dot(parseColor(space.meta.color), 8)
                Text(space.meta.name, style = MaterialTheme.typography.labelSmall, color = g.muted, maxLines = 1)
            }
            Text(formatDate(c.updatedAt), style = MaterialTheme.typography.labelSmall, color = g.muted)
            c.tags.take(3).forEach { Text("#$it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
            if (c.conflictOf != null) Text("conflito", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

/** Placeholder for notes of a locked protected space: no title, no preview. */
@Composable
fun LockedNotesRow(count: Int, space: Space?, onClick: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth().clickable(onClick = onClick), padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Text("$count nota(s) protegida(s)" + (space?.let { " em ${it.meta.name}" } ?: ""), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun BatchBar(count: Int, onClear: () -> Unit, onFavorite: () -> Unit, onMove: () -> Unit, onCopy: () -> Unit, onArchive: () -> Unit, onTrash: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), strong = true, padding = 6.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClear) { Icon(Icons.Outlined.Close, contentDescription = "Cancelar seleção") }
            Text("$count selecionada(s)", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            IconButton(onClick = onFavorite) { Icon(Icons.Outlined.StarOutline, contentDescription = "Favoritar") }
            IconButton(onClick = onMove) { Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = "Mover") }
            IconButton(onClick = onCopy) { Icon(Icons.Outlined.ContentCopy, contentDescription = "Copiar para espaço") }
            IconButton(onClick = onArchive) { Icon(Icons.Outlined.Archive, contentDescription = "Arquivar") }
            IconButton(onClick = onTrash) { Icon(Icons.Outlined.DeleteOutline, contentDescription = "Mover para a lixeira") }
        }
    }
}

@Composable
fun SpacePickerDialog(title: String, spaces: List<Space>, unlocked: Set<String>, onPick: (Space) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.height(360.dp)) {
                items(spaces, key = { it.id }) { s ->
                    val locked = s.isProtected && s.id !in unlocked
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !locked) { onPick(s) }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SpaceIcon(s.meta.icon, parseColor(s.meta.color), 32, locked)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(s.meta.name, style = MaterialTheme.typography.bodyLarge)
                            if (locked) Text("Desbloqueie o espaço para usá-lo", style = MaterialTheme.typography.bodySmall, color = LocalGlass.current.muted)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
fun NoteTypeSheet(onPick: (NoteType) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Text("Nova anotação", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 12.dp))
            NoteType.entries.forEach { t ->
                Row(
                    Modifier.fillMaxWidth().clickable { onPick(t) }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(t.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), RoundedCornerShape(10.dp)).padding(7.dp))
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(t.label + if (t == NoteType.FREE) " (padrão)" else "", style = MaterialTheme.typography.bodyLarge)
                        Text(t.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
fun NoteList(
    notes: List<Note>,
    spaceOf: (String) -> Space?,
    selection: Set<String>,
    onOpen: (Note) -> Unit,
    onToggle: (Note) -> Unit,
    modifier: Modifier = Modifier,
    showSpace: Boolean = true,
    grid: Boolean = false,
    header: (@Composable () -> Unit)? = null,
) {
    if (grid) {
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(160.dp),
            modifier = modifier,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (header != null) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { header() }
            items(notes.size, key = { notes[it].id }) { i ->
                val n = notes[i]
                NoteRow(
                    n, spaceOf(n.spaceId), n.id in selection,
                    onClick = { if (selection.isNotEmpty()) onToggle(n) else onOpen(n) },
                    onLongClick = { onToggle(n) },
                    showSpace = showSpace,
                )
            }
        }
        return
    }
    LazyColumn(modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (header != null) item { header() }
        items(notes, key = { it.id }) { n ->
            NoteRow(
                n, spaceOf(n.spaceId), n.id in selection,
                onClick = { if (selection.isNotEmpty()) onToggle(n) else onOpen(n) },
                onLongClick = { onToggle(n) },
                showSpace = showSpace,
            )
        }
    }
}
