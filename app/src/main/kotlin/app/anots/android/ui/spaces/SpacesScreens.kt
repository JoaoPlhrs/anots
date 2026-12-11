@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.anots.android.ui.spaces

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.SpaceDashboard
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import app.anots.android.security.Biometrics
import app.anots.android.ui.home.ScreenHeader
import app.anots.android.ui.main.LibrarySnapshot
import app.anots.android.ui.main.LocalMain
import app.anots.android.ui.main.Routes
import app.anots.android.ui.notes.BatchHost
import app.anots.android.ui.notes.NoteList
import app.anots.android.ui.notes.label
import app.anots.android.ui.notes.rememberSelection
import app.anots.android.ui.notes.sortNotes
import app.anots.android.ui.theme.AppTextField
import app.anots.android.ui.theme.ConfirmDialog
import app.anots.android.ui.theme.EmptyState
import app.anots.android.ui.theme.ErrorText
import app.anots.android.ui.theme.GlassCard
import app.anots.android.ui.theme.LocalGlass
import app.anots.android.ui.theme.PasswordField
import app.anots.android.ui.theme.PrimaryButton
import app.anots.android.ui.theme.SectionTitle
import app.anots.android.ui.theme.SpaceColors
import app.anots.android.ui.theme.TopBar
import app.anots.android.ui.theme.parseColor
import app.anots.core.auth.PasswordPolicy
import app.anots.core.crypto.WrongSecretException
import app.anots.core.model.SortOrder
import app.anots.core.model.SpaceLayout
import app.anots.core.model.SpaceMeta
import app.anots.core.model.SpaceProtection
import app.anots.core.vault.Space
import kotlinx.coroutines.launch

private enum class SpaceFilter(val label: String) { ALL("Todos"), FAVORITES("Favoritos"), ARCHIVED("Arquivados") }

@Composable
fun SpacesScreen(snap: LibrarySnapshot) {
    val m = LocalMain.current
    var filter by rememberSaveable { mutableStateOf(SpaceFilter.ALL) }
    var arrange by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val list = when (filter) {
        SpaceFilter.ALL -> snap.visibleSpaces
        SpaceFilter.FAVORITES -> snap.visibleSpaces.filter { it.meta.favorite }
        SpaceFilter.ARCHIVED -> snap.spaces.filter { it.meta.archived && it.meta.trashedAt == null }
    }

    fun swap(i: Int, j: Int) {
        if (j !in list.indices) return
        scope.launch {
            // Normalise orders then swap the two neighbours.
            list.forEachIndexed { idx, s ->
                val target = when (idx) { i -> j; j -> i; else -> idx }.toDouble()
                if (s.meta.order != target) m.lib.updateSpace(s.id) { it.copy(order = target) }
            }
            m.c.sync.requestSync()
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Espaços") {
            TextButton(onClick = { arrange = !arrange }) { Text(if (arrange) "Concluir" else "Organizar") }
            IconButton(onClick = { m.nav.navigate(Routes.spaceEdit("new")) }) { Icon(Icons.Outlined.Add, contentDescription = "Novo espaço") }
        }
        LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(SpaceFilter.entries) { f -> FilterChip(filter == f, { filter = f }, label = { Text(f.label) }) }
        }
        LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 12.dp, 16.dp, 120.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (list.isEmpty()) item { EmptyState(Icons.Outlined.SpaceDashboard, "Nenhum espaço aqui", "Crie espaços para organizar suas anotações.") }
            items(list.size, key = { list[it].id }) { i ->
                val s = list[i]
                val locked = s.isProtected && s.id !in snap.unlockedSpaces
                GlassCard(Modifier.fillMaxWidth().clickable { m.nav.navigate(Routes.space(s.id)) }, padding = 14.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SpaceIcon(s.meta.icon, parseColor(s.meta.color), 44, locked)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(s.meta.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (s.isProtected) Icon(Icons.Outlined.Lock, contentDescription = "Protegido", modifier = Modifier.padding(start = 6.dp).size(14.dp), tint = LocalGlass.current.muted)
                            }
                            val count = if (locked) snap.lockedCount(s.id) else snap.active.count { it.spaceId == s.id }
                            Text(
                                (if (s.meta.description.isNotBlank() && !locked) s.meta.description + " · " else "") + "$count nota(s)",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (arrange) {
                            IconButton(onClick = { swap(i, i - 1) }, enabled = i > 0) { Icon(Icons.Outlined.ArrowUpward, contentDescription = "Subir") }
                            IconButton(onClick = { swap(i, i + 1) }, enabled = i < list.lastIndex) { Icon(Icons.Outlined.ArrowDownward, contentDescription = "Descer") }
                        } else {
                            IconButton(onClick = { scope.launch { m.lib.updateSpace(s.id) { it.copy(favorite = !it.favorite) }; m.c.sync.requestSync() } }) {
                                Icon(if (s.meta.favorite) Icons.Outlined.Star else Icons.Outlined.StarOutline, contentDescription = "Favoritar espaço")
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Unlock prompt for a protected space: password (crypto) or biometric (local convenience). */
@Composable
fun SpaceUnlockDialog(space: Space, onDone: () -> Unit) {
    val m = LocalMain.current
    val activity = LocalActivity.current as FragmentActivity
    var pw by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var enableBio by remember { mutableStateOf(false) }
    var bioAvailable by remember { mutableStateOf(false) }
    var bioEnabled by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(space.id) {
        bioAvailable = Biometrics.available(activity)
        bioEnabled = m.c.session.spaceBiometricEnabled(space.id)
    }
    AlertDialog(
        onDismissRequest = onDone,
        icon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
        title = { Text("Desbloquear “${space.meta.name}”") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PasswordField(pw, { pw = it }, "Senha do espaço")
                if (bioAvailable && !bioEnabled) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(enableBio, { enableBio = it })
                        Spacer(Modifier.width(8.dp))
                        Text("Usar biometria nas próximas vezes", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (bioEnabled) {
                    TextButton(onClick = {
                        scope.launch { if (m.c.session.unlockSpaceWithBiometric(activity, space.id)) onDone() else error = "Use a senha do espaço." }
                    }) {
                        Icon(Icons.Outlined.Fingerprint, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Usar biometria")
                    }
                }
                ErrorText(error)
            }
        },
        confirmButton = {
            TextButton(enabled = pw.isNotEmpty() && !busy, onClick = {
                scope.launch {
                    busy = true
                    val chars = pw.toCharArray()
                    try {
                        m.lib.unlockSpace(space.id, chars)
                        m.c.session.bumpKeys()
                        if (enableBio) m.c.session.enableSpaceBiometric(activity, space.id)
                        onDone()
                    } catch (e: WrongSecretException) {
                        error = "Senha incorreta."
                    } finally {
                        chars.fill('\u0000')
                        busy = false
                    }
                }
            }) { Text("Desbloquear") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancelar") } },
    )
}

@Composable
fun SpaceScreen(snap: LibrarySnapshot, id: String) {
    val m = LocalMain.current
    val space = snap.space(id)
    val sel = rememberSelection()
    val scope = rememberCoroutineScope()
    var sortMenu by remember { mutableStateOf(false) }
    var unlock by remember { mutableStateOf(false) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    if (space == null) {
        Column { TopBar("Espaço", onBack = { m.nav.popBackStack() }); EmptyState(Icons.Outlined.SpaceDashboard, "Espaço não encontrado", "Ele pode ter sido excluído em outro dispositivo.") }
        return
    }
    val locked = space.isProtected && id !in snap.unlockedSpaces
    LaunchedEffect(locked) { if (locked) unlock = true }
    if (unlock && locked) SpaceUnlockDialog(space) { unlock = false }
    val color = parseColor(space.meta.color)
    val notes = remember(snap, id, tag) {
        sortNotes(snap.active.filter { it.spaceId == id && (tag == null || tag in it.content.tags) }, space.meta.sort)
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(space.meta.name, onBack = { m.nav.popBackStack() }) {
            if (space.isProtected && !locked) {
                IconButton(onClick = { m.lib.lockSpace(id); m.c.session.bumpKeys() }) { Icon(Icons.Outlined.LockOpen, contentDescription = "Bloquear espaço agora") }
            }
            if (!locked) {
                Box {
                    IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = "Ordenar") }
                    DropdownMenu(sortMenu, { sortMenu = false }) {
                        SortOrder.entries.forEach { o ->
                            DropdownMenuItem(text = { Text((if (space.meta.sort == o) "✓ " else "") + o.label) }, onClick = {
                                sortMenu = false
                                scope.launch { m.lib.updateSpace(id) { it.copy(sort = o) }; m.c.sync.requestSync() }
                            })
                        }
                    }
                }
                IconButton(onClick = { m.nav.navigate(Routes.spaceEdit(id)) }) { Icon(Icons.Outlined.Edit, contentDescription = "Editar espaço") }
            }
        }
        if (locked) {
            Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                SpaceIcon(space.meta.icon, color, 72, locked = true)
                Text("Espaço protegido", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp))
                Text("Títulos e conteúdos ficam ocultos até você desbloquear.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.size(16.dp))
                PrimaryButton("Desbloquear", { unlock = true })
            }
            return
        }
        val spaceTags = snap.active.filter { it.spaceId == id }.flatMap { it.content.tags }.distinct().sorted()
        NoteList(
            notes, snap::space, sel.current, { m.nav.navigate(Routes.note(it.id)) }, { sel.toggle(it.id) },
            modifier = Modifier.weight(1f), showSpace = false, grid = space.meta.layout == SpaceLayout.GRID,
            header = {
                Column {
                    GlassCard(Modifier.fillMaxWidth(), padding = 16.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SpaceIcon(space.meta.icon, color, 52)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(space.meta.name, style = MaterialTheme.typography.headlineSmall)
                                if (space.meta.description.isNotBlank()) Text(space.meta.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("Ordenado por ${space.meta.sort.label.lowercase()}", style = MaterialTheme.typography.labelSmall, color = LocalGlass.current.muted)
                            }
                        }
                    }
                    if (spaceTags.isNotEmpty()) {
                        LazyRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(spaceTags) { t -> FilterChip(tag == t, { tag = if (tag == t) null else t }, label = { Text("#$t") }) }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { m.newNote(id) }) {
                            Icon(Icons.AutoMirrored.Outlined.NoteAdd, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Nova nota neste espaço")
                        }
                    }
                    if (notes.isEmpty()) EmptyState(Icons.AutoMirrored.Outlined.NoteAdd, "Espaço vazio", "Crie a primeira nota deste espaço.")
                }
            },
        )
        BatchHost(m.c, m.lib, snap, sel)
    }
}

private val emojiChoices = listOf("🦸", "📚", "💡", "🔐", "✈️", "🎵", "🍳", "🌱", "🎮", "🧠", "📝", "⭐")

@Composable
fun SpaceEditScreen(snap: LibrarySnapshot, id: String) {
    val m = LocalMain.current
    val existing = if (id == "new") null else snap.space(id)
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(existing?.meta?.name ?: "") }
    var desc by rememberSaveable { mutableStateOf(existing?.meta?.description ?: "") }
    var icon by rememberSaveable { mutableStateOf(existing?.meta?.icon ?: "notes") }
    var color by rememberSaveable { mutableStateOf(existing?.meta?.color ?: SpaceColors.first()) }
    var layout by rememberSaveable { mutableStateOf(existing?.meta?.layout ?: SpaceLayout.LIST) }
    var tags by rememberSaveable { mutableStateOf(existing?.meta?.tags?.joinToString(", ") ?: "") }
    var protectDialog by remember { mutableStateOf(false) }
    var confirmUnprotect by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val protected = existing?.isProtected == true
    val autoLock = (existing?.meta?.protection as? SpaceProtection.Password)?.autoLockSeconds

    fun save() {
        scope.launch {
            val tagList = tags.split(",").map { it.trim().removePrefix("#") }.filter { it.isNotBlank() }.distinct()
            if (existing == null) {
                val s = m.lib.createSpace { now, p ->
                    SpaceMeta(name = name.trim(), description = desc.trim(), icon = icon, color = color, layout = layout, tags = tagList,
                        order = (snap.spaces.maxOfOrNull { it.meta.order } ?: 0.0) + 1, createdAt = now, updatedAt = now, protection = p)
                }
                m.c.sync.requestSync()
                m.nav.popBackStack()
                m.nav.navigate(Routes.space(s.id))
            } else {
                m.lib.updateSpace(id) { it.copy(name = name.trim(), description = desc.trim(), icon = icon, color = color, layout = layout, tags = tagList) }
                m.c.sync.requestSync()
                m.nav.popBackStack()
            }
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(if (existing == null) "Novo espaço" else "Editar espaço", onBack = { m.nav.popBackStack() }) {
            TextButton(onClick = ::save, enabled = name.isNotBlank()) { Text("Salvar") }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SpaceIcon(icon, parseColor(color), 56)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        AppTextField(name, { name = it.take(60) }, "Nome")
                    }
                }
                AppTextField(desc, { desc = it.take(200) }, "Descrição (opcional)", singleLine = false, modifier = Modifier.padding(top = 8.dp))
                AppTextField(tags, { tags = it }, "Etiquetas do espaço (separadas por vírgula)", modifier = Modifier.padding(top = 8.dp))
            }
            SectionTitle("Cor de destaque")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SpaceColors.forEach { hex ->
                    Box(
                        Modifier.size(36.dp).background(parseColor(hex), CircleShape)
                            .let { if (hex == color) it.border(3.dp, MaterialTheme.colorScheme.onBackground, CircleShape) else it }
                            .clickable { color = hex },
                    )
                }
            }
            SectionTitle("Ícone")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SpaceIconSet.forEach { (key, _) ->
                    Box(Modifier.let { if (key == icon) it.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)) else it }.clickable { icon = key }.padding(3.dp)) {
                        SpaceIcon(key, parseColor(color), 40)
                    }
                }
                emojiChoices.forEach { e ->
                    val key = "emoji:$e"
                    Box(Modifier.let { if (key == icon) it.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)) else it }.clickable { icon = key }.padding(3.dp)) {
                        SpaceIcon(key, parseColor(color), 40)
                    }
                }
            }
            SectionTitle("Layout")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(layout == SpaceLayout.LIST, { layout = SpaceLayout.LIST }, label = { Text("Lista") })
                FilterChip(layout == SpaceLayout.GRID, { layout = SpaceLayout.GRID }, label = { Text("Cartões") })
            }
            if (existing != null) {
                SectionTitle("Proteção")
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Espaço protegido", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                if (protected) "Exige a senha do espaço. Bloqueio automático após ${(autoLock ?: 300) / 60} min." else "Peça uma senha extra para abrir este espaço.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(protected, { on -> if (on) protectDialog = true else confirmUnprotect = true }, enabled = existing.id in snap.unlockedSpaces || !protected)
                    }
                }
                SectionTitle("Organização")
                GlassCard(Modifier.fillMaxWidth()) {
                    TextButton(onClick = {
                        scope.launch { m.lib.updateSpace(id) { it.copy(archived = !it.archived) }; m.c.sync.requestSync(); m.nav.popBackStack() }
                    }) {
                        Icon(Icons.Outlined.Archive, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (existing.meta.archived) "Desarquivar espaço" else "Arquivar espaço")
                    }
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("Excluir espaço e todas as suas notas", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            ErrorText(error)
        }
    }

    if (protectDialog && existing != null) {
        ProtectDialog(onDismiss = { protectDialog = false }) { pw, minutes ->
            scope.launch {
                try {
                    m.lib.protectSpace(id, pw, minutes * 60)
                    m.c.session.bumpKeys()
                    m.c.sync.requestSync()
                } catch (e: Exception) {
                    error = "Desbloqueie o espaço antes de alterar a proteção."
                } finally {
                    pw.fill('\u0000')
                    protectDialog = false
                }
            }
        }
    }
    if (confirmUnprotect) {
        ConfirmDialog("Remover proteção?", "O espaço passará a abrir apenas com o desbloqueio do cofre.", "Remover", onConfirm = {
            confirmUnprotect = false
            scope.launch {
                runCatching { m.lib.unprotectSpace(id); m.c.session.disableSpaceBiometric(id) }.onFailure { error = "Desbloqueie o espaço primeiro." }
                m.c.session.bumpKeys()
                m.c.sync.requestSync()
            }
        }, onDismiss = { confirmUnprotect = false })
    }
    if (confirmDelete) {
        ConfirmDialog(
            "Excluir espaço?",
            "O espaço e todas as notas dele serão excluídos em todos os dispositivos. Esta ação não pode ser desfeita.",
            "Excluir", destructive = true,
            onConfirm = {
                confirmDelete = false
                scope.launch {
                    m.lib.deleteSpacePermanently(id)
                    m.c.sync.requestSync()
                    m.nav.popBackStack(Routes.SPACES, inclusive = false)
                }
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun ProtectDialog(onDismiss: () -> Unit, onConfirm: (CharArray, Int) -> Unit) {
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var minutes by remember { mutableStateOf(5) }
    val problem = if (pw.isEmpty()) null else PasswordPolicy.check(pw.toCharArray())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Proteger espaço") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Use uma senha forte ou frase secreta (não um PIN curto): ela também protege a criptografia do espaço.", style = MaterialTheme.typography.bodySmall)
                PasswordField(pw, { pw = it }, "Senha do espaço", isError = problem != null, supporting = problem?.let { "Mínimo de ${PasswordPolicy.MIN_LENGTH} caracteres variados." })
                PasswordField(pw2, { pw2 = it }, "Confirme", isError = pw2.isNotEmpty() && pw2 != pw)
                Text("Bloquear automaticamente após", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 5, 15, 60).forEach { v -> FilterChip(minutes == v, { minutes = v }, label = { Text("$v min") }) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = pw.isNotEmpty() && problem == null && pw == pw2, onClick = { onConfirm(pw.toCharArray(), minutes); pw = ""; pw2 = "" }) { Text("Proteger") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
