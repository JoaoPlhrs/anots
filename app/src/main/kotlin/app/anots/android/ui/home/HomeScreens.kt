package app.anots.android.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.anots.android.sync.SyncPhase
import app.anots.android.ui.main.LibrarySnapshot
import app.anots.android.ui.main.LocalMain
import app.anots.android.ui.main.Routes
import app.anots.android.ui.notes.BatchHost
import app.anots.android.ui.notes.LockedNotesRow
import app.anots.android.ui.notes.NoteList
import app.anots.android.ui.notes.rememberSelection
import app.anots.android.ui.notes.sortNotes
import app.anots.android.ui.spaces.SpaceIcon
import app.anots.android.ui.theme.EmptyState
import app.anots.android.ui.theme.GlassCard
import app.anots.android.ui.theme.LocalGlass
import app.anots.android.ui.theme.SectionTitle
import app.anots.android.ui.theme.parseColor
import app.anots.core.model.SortOrder
import app.anots.core.model.plainText
import app.anots.core.vault.Note

@Composable
fun SyncPill() {
    val m = LocalMain.current
    val st by m.c.sync.status.collectAsState()
    val pending by m.c.db.records().observeDirtyCount().collectAsState(initial = 0)
    val (icon, text) = when {
        st.phase == SyncPhase.SYNCING -> Icons.Outlined.CloudSync to "Sincronizando…"
        st.phase == SyncPhase.OFFLINE -> Icons.Outlined.CloudOff to "Offline · $pending pendente(s)"
        st.phase == SyncPhase.ERROR || st.phase == SyncPhase.QUOTA || st.phase == SyncPhase.SIGNED_OUT -> Icons.Outlined.ErrorOutline to (st.message ?: "Erro de sincronização")
        pending > 0 -> Icons.Outlined.CloudSync to "Aguardando sincronização ($pending)"
        else -> Icons.Outlined.CloudDone to "Sincronizado"
    }
    GlassCard(Modifier.clickable { m.nav.navigate(Routes.SYNC) }, shape = RoundedCornerShape(50), padding = 8.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(6.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun ScreenHeader(title: String, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
        trailing()
    }
}

@Composable
fun HomeScreen(snap: LibrarySnapshot) {
    val m = LocalMain.current
    val sel = rememberSelection()
    val recent = remember(snap) { sortNotes(snap.active, SortOrder.MODIFIED).take(50) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Início") {
            SyncPill()
            IconButton(onClick = { m.c.session.lockNow() }) { Icon(Icons.Outlined.Lock, contentDescription = "Bloquear cofre") }
        }
        NoteList(
            notes = recent,
            spaceOf = snap::space,
            selection = sel.current,
            onOpen = { m.nav.navigate(Routes.note(it.id)) },
            onToggle = { sel.toggle(it.id) },
            modifier = Modifier.weight(1f),
            header = {
                Column {
                    SectionTitle("Espaços")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(snap.visibleSpaces, key = { it.id }) { s ->
                            val locked = s.isProtected && s.id !in snap.unlockedSpaces
                            GlassCard(Modifier.width(132.dp).clickable { m.nav.navigate(Routes.space(s.id)) }, padding = 12.dp) {
                                SpaceIcon(s.meta.icon, parseColor(s.meta.color), 36, locked)
                                Spacer(Modifier.height(8.dp))
                                Text(s.meta.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val count = if (locked) snap.lockedCount(s.id) else snap.active.count { it.spaceId == s.id }
                                Text("$count nota(s)", style = MaterialTheme.typography.labelSmall, color = LocalGlass.current.muted)
                            }
                        }
                    }
                    SectionTitle("Recentes")
                    if (recent.isEmpty()) EmptyState(Icons.AutoMirrored.Outlined.NoteAdd, "Nenhuma nota ainda", "Toque em “Nova nota” para começar.")
                }
            },
        )
        BatchHost(m.c, m.lib, snap, sel)
    }
}

@Composable
fun FavoritesScreen(snap: LibrarySnapshot) {
    val m = LocalMain.current
    val sel = rememberSelection()
    val favSpaces = snap.visibleSpaces.filter { it.meta.favorite }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Favoritos")
        NoteList(
            notes = sortNotes(snap.favorites, SortOrder.MODIFIED),
            spaceOf = snap::space,
            selection = sel.current,
            onOpen = { m.nav.navigate(Routes.note(it.id)) },
            onToggle = { sel.toggle(it.id) },
            modifier = Modifier.weight(1f),
            header = {
                Column {
                    if (favSpaces.isNotEmpty()) {
                        SectionTitle("Espaços favoritos")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(favSpaces, key = { it.id }) { s ->
                                GlassCard(Modifier.clickable { m.nav.navigate(Routes.space(s.id)) }, padding = 12.dp) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        SpaceIcon(s.meta.icon, parseColor(s.meta.color), 28, s.isProtected && s.id !in snap.unlockedSpaces)
                                        Spacer(Modifier.width(8.dp))
                                        Text(s.meta.name, style = MaterialTheme.typography.titleSmall)
                                    }
                                }
                            }
                        }
                    }
                    SectionTitle("Notas favoritas")
                    if (snap.favorites.isEmpty()) EmptyState(Icons.Outlined.StarOutline, "Sem favoritos", "Marque notas com a estrela para encontrá-las aqui.")
                }
            },
        )
        BatchHost(m.c, m.lib, snap, sel)
    }
}

/**
 * Local search over decrypted notes only. Notes of locked protected spaces are never searched,
 * and nothing is indexed on the server.
 */
@Composable
fun SearchScreen(snap: LibrarySnapshot) {
    val m = LocalMain.current
    var query by rememberSaveable { mutableStateOf("") }
    var spaceFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var includeArchived by rememberSaveable { mutableStateOf(false) }
    val sel = rememberSelection()
    val pool = remember(snap, includeArchived) { if (includeArchived) snap.active + snap.archived else snap.active }
    val results: List<Note> = remember(query, spaceFilter, tag, pool) {
        val q = query.trim().lowercase()
        pool.filter { n ->
            (spaceFilter == null || n.spaceId == spaceFilter) &&
                (tag == null || tag in n.content.tags) &&
                (q.isEmpty() || n.content.title.lowercase().contains(q) || n.content.plainText().lowercase().contains(q) ||
                    n.content.tags.any { it.lowercase().contains(q) })
        }.let { sortNotes(it, SortOrder.MODIFIED) }
    }
    val lockedSpaces = snap.visibleSpaces.count { it.isProtected && it.id !in snap.unlockedSpaces }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Pesquisa")
        OutlinedTextField(
            query, { query = it },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            placeholder = { Text("Título, conteúdo ou etiqueta") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        LazyRow(Modifier.padding(vertical = 8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { FilterChip(spaceFilter == null, { spaceFilter = null }, label = { Text("Todos os espaços") }) }
            items(snap.visibleSpaces.filter { !it.isProtected || it.id in snap.unlockedSpaces }, key = { it.id }) { s ->
                FilterChip(spaceFilter == s.id, { spaceFilter = if (spaceFilter == s.id) null else s.id }, label = { Text(s.meta.name) })
            }
            item { FilterChip(includeArchived, { includeArchived = !includeArchived }, label = { Text("Incluir arquivadas") }) }
        }
        if (snap.tags.isNotEmpty()) {
            LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(snap.tags) { t -> FilterChip(tag == t, { tag = if (tag == t) null else t }, label = { Text("#$t") }) }
            }
        }
        if (lockedSpaces > 0) {
            Text("$lockedSpaces espaço(s) protegido(s) bloqueado(s) não entram na pesquisa.", style = MaterialTheme.typography.bodySmall,
                color = LocalGlass.current.muted, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }
        Box(Modifier.weight(1f)) {
            NoteList(results, snap::space, sel.current, { m.nav.navigate(Routes.note(it.id)) }, { sel.toggle(it.id) },
                header = { if (results.isEmpty() && query.isNotBlank()) EmptyState(Icons.Outlined.Search, "Nada encontrado", "Tente outras palavras.") })
        }
        BatchHost(m.c, m.lib, snap, sel)
    }
}

@Composable
fun LockedHint(count: Int, onClick: () -> Unit) = LockedNotesRow(count, null, onClick)
