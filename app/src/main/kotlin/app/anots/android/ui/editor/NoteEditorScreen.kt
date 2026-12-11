package app.anots.android.ui.editor

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatIndentDecrease
import androidx.compose.material.icons.automirrored.outlined.FormatIndentIncrease
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.FormatAlignCenter
import androidx.compose.material.icons.automirrored.outlined.FormatAlignLeft
import androidx.compose.material.icons.automirrored.outlined.FormatAlignRight
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatColorText
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.FormatStrikethrough
import androidx.compose.material.icons.outlined.FormatUnderlined
import androidx.compose.material.icons.outlined.HorizontalRule
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.anots.android.data.AttachmentTooLargeException
import app.anots.android.sync.SyncPhase
import app.anots.android.ui.main.LibrarySnapshot
import app.anots.android.ui.main.LocalMain
import app.anots.android.ui.main.Routes
import app.anots.android.ui.notes.NoteTypeSheet
import app.anots.android.ui.notes.SpacePickerDialog
import app.anots.android.ui.notes.formatDate
import app.anots.android.ui.notes.label
import app.anots.android.ui.spaces.SpaceUnlockDialog
import app.anots.android.ui.theme.AppBackground
import app.anots.android.ui.theme.AppTextField
import app.anots.android.ui.theme.Centered
import app.anots.android.ui.theme.ConfirmDialog
import app.anots.android.ui.theme.EmptyState
import app.anots.android.ui.theme.LocalGlass
import app.anots.android.ui.theme.PrimaryButton
import app.anots.android.ui.theme.parseColor
import app.anots.core.model.Align
import app.anots.core.model.Block
import app.anots.core.model.MarkStyle
import app.anots.core.model.NoteType
import app.anots.core.vault.Note
import app.anots.core.vault.SpaceLockedException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private sealed interface Loaded {
    data object Loading : Loaded
    data object Missing : Loaded
    data class Locked(val spaceId: String) : Loaded
    data class Ready(val note: Note) : Loaded
}

@Composable
fun NoteEditorScreen(noteId: String, snap: LibrarySnapshot?) {
    val m = LocalMain.current
    val keys by m.c.session.keysVersion.collectAsState()
    var loaded by remember(noteId) { mutableStateOf<Loaded>(Loaded.Loading) }
    LaunchedEffect(noteId, keys) {
        loaded = try {
            m.lib.note(noteId)?.let { Loaded.Ready(it) } ?: Loaded.Missing
        } catch (e: SpaceLockedException) {
            Loaded.Locked(e.spaceId)
        }
    }
    when (val l = loaded) {
        Loaded.Loading -> AppBackground { Centered { androidx.compose.material3.CircularProgressIndicator() } }
        Loaded.Missing -> AppBackground {
            Column(Modifier.statusBarsPadding()) {
                IconButton(onClick = { m.nav.popBackStack() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Voltar") }
                EmptyState(Icons.Outlined.Delete, "Nota não encontrada", "Ela pode ter sido excluída em outro aparelho.")
            }
        }
        is Loaded.Locked -> AppBackground {
            Column(Modifier.statusBarsPadding()) {
                IconButton(onClick = { m.nav.popBackStack() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Voltar") }
                EmptyState(Icons.Outlined.Lock, "Espaço protegido", "Desbloqueie o espaço para ver esta nota.")
                val space = snap?.space(l.spaceId)
                var ask by remember { mutableStateOf(true) }
                if (space != null) {
                    PrimaryButton("Desbloquear", onClick = { ask = true }, modifier = Modifier.padding(24.dp))
                    if (ask) SpaceUnlockDialog(space) { ask = false }
                }
            }
        }
        is Loaded.Ready -> Editor(l.note, snap)
    }
}

private enum class SaveState { IDLE, SAVING, ERROR }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun Editor(initial: Note, snap: LibrarySnapshot?) {
    val m = LocalMain.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember(initial.id) { EditorState(initial.content) }
    var spaceId by remember(initial.id) { mutableStateOf(initial.spaceId) }
    var saveState by remember { mutableStateOf(SaveState.IDLE) }
    var savedVersion by remember { mutableIntStateOf(state.version) }
    var lastPayload by remember { mutableStateOf<String?>(null) }
    var remoteNotice by remember { mutableStateOf<String?>(null) }
    val record by m.c.db.records().observe(initial.id).collectAsState(initial = null)
    val sync by m.c.sync.status.collectAsState()

    val lock = remember { Mutex() }
    LaunchedEffect(Unit) { lastPayload = m.c.store.get(initial.id)?.payload }

    /**
     * Applies a version that arrived from sync while the note is open. Unsaved local edits are
     * never dropped: they are stored as a conflict copy before the remote version is shown.
     */
    suspend fun reconcileLocked() {
        val known = lastPayload ?: return
        val r = m.c.store.get(initial.id) ?: return
        if (r.deleted) {
            remoteNotice = "Esta nota foi excluída em outro aparelho."
            lastPayload = null
            return
        }
        if (r.payload == null || r.payload == known) return
        val remote = runCatching { m.lib.note(initial.id) }.getOrNull() ?: return
        if (state.version != savedVersion) {
            val local = state.toContent(System.currentTimeMillis())
            runCatching {
                m.lib.createNote(remote.spaceId) { now -> local.copy(title = local.title.ifBlank { "Sem título" } + " (conflito – este aparelho)", conflictOf = initial.id, createdAt = now, updatedAt = now, pinned = false) }
            }
            remoteNotice = "A nota foi alterada em outro aparelho. Suas alterações não salvas foram guardadas numa cópia de conflito."
        }
        lastPayload = r.payload
        spaceId = remote.spaceId
        state.load(remote.content)
        savedVersion = state.version
    }

    suspend fun save(): Boolean = lock.withLock {
        if (state.version == savedVersion) return@withLock true
        if (lastPayload == null && remoteNotice != null) return@withLock false // deleted elsewhere
        val current = m.c.store.get(initial.id)
        if (current != null && lastPayload != null && current.payload != lastPayload) {
            reconcileLocked()
            return@withLock false
        }
        val v = state.version
        saveState = SaveState.SAVING
        try {
            m.lib.saveNote(initial.id, spaceId, state.toContent(System.currentTimeMillis()))
            lastPayload = m.c.store.get(initial.id)?.payload
            savedVersion = v
            saveState = SaveState.IDLE
            m.c.sync.requestSync()
            true
        } catch (e: Exception) {
            saveState = SaveState.ERROR
            false
        }
    }

    // Autosave shortly after the user stops typing.
    LaunchedEffect(state.version) {
        if (state.version == savedVersion) return@LaunchedEffect
        delay(700)
        save()
    }

    // Changes that arrive from sync while the note is open.
    LaunchedEffect(record?.payload, record?.deleted) {
        if (record == null) return@LaunchedEffect
        lock.withLock { reconcileLocked() }
    }

    val latestSave by rememberUpdatedState(::save)
    DisposableEffect(initial.id) {
        onDispose {
            m.c.scope.launch {
                withContext(NonCancellable) {
                    latestSave()
                    val rec = m.c.store.get(initial.id)
                    if (state.isEmpty && rec != null && rec.serverRev == 0L && !rec.deleted) {
                        m.lib.deleteNotePermanently(initial.id)
                    }
                }
            }
        }
    }
    BackHandler { m.nav.popBackStack() }

    // ----- attachments -----
    var busy by remember { mutableStateOf(false) }
    fun importing(block: suspend () -> Unit) {
        scope.launch {
            busy = true
            try {
                block()
            } catch (e: AttachmentTooLargeException) {
                m.snackbar.showSnackbar("Arquivo maior que ${e.limit / (1024 * 1024)} MB: não foi anexado.")
            } catch (e: Exception) {
                m.snackbar.showSnackbar("Não foi possível anexar o arquivo.")
            } finally {
                busy = false
            }
        }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) importing { state.addAttachment(m.c.attachments.importImage(uri), image = true) }
    }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = cameraUri
        if (ok && uri != null) importing {
            try { state.addAttachment(m.c.attachments.importImage(uri), image = true) } finally { m.c.attachments.wipeCamera() }
        } else m.c.attachments.wipeCamera()
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) importing { state.addAttachment(m.c.attachments.importFile(uri), image = false) }
    }
    var confirmOpen by remember { mutableStateOf<app.anots.core.model.AttachmentRef?>(null) }
    fun open(ref: app.anots.core.model.AttachmentRef) { confirmOpen = ref }

    // ----- dialogs -----
    var menu by remember { mutableStateOf(false) }
    var tagsDialog by remember { mutableStateOf(false) }
    var typeSheet by remember { mutableStateOf(false) }
    var moveDialog by remember { mutableStateOf(false) }
    var copyDialog by remember { mutableStateOf(false) }
    var infoDialog by remember { mutableStateOf(false) }
    var trashConfirm by remember { mutableStateOf(false) }
    var dateDialog by remember { mutableStateOf(false) }
    var linkDialog by remember { mutableStateOf(false) }
    var colorDialog by remember { mutableStateOf(false) }
    var openLink by remember { mutableStateOf<String?>(null) }

    val g = LocalGlass.current
    val content = state.base
    val spaceName = snap?.space(spaceId)?.meta?.name

    AppBackground {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            // ----- top bar -----
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { m.nav.popBackStack() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Voltar") }
                Column(Modifier.weight(1f)) {
                    Text(spaceName ?: "", style = MaterialTheme.typography.labelMedium, color = g.muted, maxLines = 1)
                    SaveIndicator(saveState, state.version != savedVersion, record?.dirty == true, sync.phase)
                }
                IconButton(onClick = { state.updateMeta { it.copy(pinned = !it.pinned) } }) {
                    Icon(if (content.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, contentDescription = if (content.pinned) "Desafixar" else "Fixar",
                        tint = if (content.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                }
                IconButton(onClick = { state.updateMeta { it.copy(favorite = !it.favorite) } }) {
                    Icon(if (content.favorite) Icons.Outlined.Star else Icons.Outlined.StarBorder, contentDescription = if (content.favorite) "Remover dos favoritos" else "Favoritar",
                        tint = if (content.favorite) Color(0xFFE8A317) else MaterialTheme.colorScheme.onSurface)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "Mais opções") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Etiquetas") }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Label, null) }, onClick = { menu = false; tagsDialog = true })
                        DropdownMenuItem(text = { Text("Tipo: ${content.type.label}") }, leadingIcon = { Icon(Icons.Outlined.Category, null) }, onClick = { menu = false; typeSheet = true })
                        if (content.type == NoteType.JOURNAL) {
                            DropdownMenuItem(text = { Text("Data do diário") }, leadingIcon = { Icon(Icons.Outlined.CalendarMonth, null) }, onClick = { menu = false; dateDialog = true })
                        }
                        DropdownMenuItem(text = { Text("Mover para…") }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.DriveFileMove, null) }, onClick = { menu = false; moveDialog = true })
                        DropdownMenuItem(text = { Text("Duplicar") }, leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) }, onClick = { menu = false; copyDialog = true })
                        DropdownMenuItem(
                            text = { Text(if (content.archived) "Desarquivar" else "Arquivar") },
                            leadingIcon = { Icon(if (content.archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive, null) },
                            onClick = {
                                menu = false
                                val archiving = !content.archived
                                state.updateMeta { it.copy(archived = archiving) }
                                if (archiving) scope.launch { save(); m.nav.popBackStack() }
                            },
                        )
                        DropdownMenuItem(text = { Text("Informações") }, leadingIcon = { Icon(Icons.Outlined.Info, null) }, onClick = { menu = false; infoDialog = true })
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Mover para a lixeira", color = MaterialTheme.colorScheme.error) }, leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) }, onClick = { menu = false; trashConfirm = true })
                    }
                }
            }
            remoteNotice?.let { msg ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), RoundedCornerShape(12.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { if (record?.deleted == true) m.nav.popBackStack() else remoteNotice = null }) { Text("OK") }
                }
            }

            // ----- document -----
            val scroll = rememberScrollState()
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(horizontal = 20.dp).padding(bottom = 120.dp)) {
                val titleFocus = remember { FocusRequester() }
                BasicTextField(
                    value = state.title,
                    onValueChange = { state.onTitleChange(it) },
                    textStyle = MaterialTheme.typography.headlineSmall.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp).focusRequester(titleFocus).onFocusChanged { if (it.isFocused) state.focusedId = null },
                    decorationBox = { inner -> Box { if (state.title.text.isEmpty()) Text("Título", style = MaterialTheme.typography.headlineSmall, color = g.muted.copy(alpha = 0.5f)); inner() } },
                )
                LaunchedEffect(Unit) { if (state.isEmpty && initial.content.title.isEmpty() && initial.content.type != NoteType.JOURNAL) runCatching { titleFocus.requestFocus() } }
                if (content.tags.isNotEmpty() || content.journalDate != null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                        content.journalDate?.let { d ->
                            Text("📅 " + runCatching { java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG).format(LocalDate.parse(d)) }.getOrDefault(d),
                                style = MaterialTheme.typography.labelMedium, color = g.muted, modifier = Modifier.clickable { dateDialog = true }.padding(4.dp))
                        }
                        content.tags.forEach { t ->
                            Text("#$t", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f), RoundedCornerShape(8.dp)).clickable { tagsDialog = true }.padding(horizontal = 8.dp, vertical = 3.dp))
                        }
                    }
                }
                val blocksNow = state.blocks.map { it.block }
                state.blocks.forEachIndexed { i, eb ->
                    androidx.compose.runtime.key(eb.id) {
                        when (val b = eb.block) {
                            is Block.Divider -> DividerView(state, b.id)
                            is Block.Image -> ImageView(state, b, ::open)
                            is Block.File -> FileView(state, b, ::open)
                            is Block.Table -> TableView(state, b)
                            else -> TextBlockView(state, eb, BlockOps.numberFor(blocksNow, i))
                        }
                    }
                }
                // Tapping below the last block focuses it.
                Spacer(Modifier.fillMaxWidth().height(160.dp).clickable(interactionSource = null, indication = null) {
                    state.blocks.lastOrNull { it.block.kind != null }?.let { state.focusRequest = it.id }
                })
            }

            // ----- toolbar -----
            Toolbar(
                state = state,
                busy = busy,
                onLink = {
                    val existing = state.linkAtCursor()
                    if (existing != null && state.focused?.selection?.collapsed == true) openLink = existing.value else linkDialog = true
                },
                onColor = { colorDialog = true },
                onImage = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onCamera = {
                    val (_, uri) = m.c.attachments.cameraFile()
                    cameraUri = uri
                    runCatching { takePicture.launch(uri) }.onFailure { scope.launch { m.snackbar.showSnackbar("Nenhum app de câmera disponível.") } }
                },
                onFile = { pickFile.launch(arrayOf("*/*")) },
            )
        }
    }

    // ----- dialogs -----
    if (tagsDialog) TagsDialog(content.tags, snap?.tags ?: emptyList(), onDismiss = { tagsDialog = false }) { tags -> state.updateMeta { it.copy(tags = tags) } }
    if (typeSheet) NoteTypeSheet(onPick = { t -> typeSheet = false; state.updateMeta { it.copy(type = t, journalDate = if (t == NoteType.JOURNAL) it.journalDate ?: LocalDate.now().toString() else it.journalDate) } }, onDismiss = { typeSheet = false })
    if (moveDialog && snap != null) {
        SpacePickerDialog("Mover para", snap.visibleSpaces.filter { it.id != spaceId }, snap.unlockedSpaces + snap.visibleSpaces.filter { !it.isProtected }.map { it.id }, onPick = { target ->
            moveDialog = false
            scope.launch {
                save()
                runCatching { m.lib.moveNote(initial.id, target.id) }
                    .onSuccess { spaceId = target.id; lastPayload = m.c.store.get(initial.id)?.payload; m.c.sync.requestSync(); m.snackbar.showSnackbar("Movida para ${target.meta.name}") }
                    .onFailure { m.snackbar.showSnackbar("Não foi possível mover a nota.") }
            }
        }, onDismiss = { moveDialog = false })
    }
    if (copyDialog && snap != null) {
        SpacePickerDialog("Duplicar em", snap.visibleSpaces, snap.unlockedSpaces + snap.visibleSpaces.filter { !it.isProtected }.map { it.id }, onPick = { target ->
            copyDialog = false
            scope.launch {
                save()
                runCatching { m.lib.copyNote(initial.id, target.id, " (cópia)") }
                    .onSuccess { m.c.sync.requestSync(); m.nav.navigate(Routes.note(it.id)) { popUpTo(Routes.NOTE) { inclusive = true } } }
                    .onFailure { m.snackbar.showSnackbar("Não foi possível duplicar a nota.") }
            }
        }, onDismiss = { copyDialog = false })
    }
    if (infoDialog) {
        val text = state.plainText()
        AlertDialog(
            onDismissRequest = { infoDialog = false },
            title = { Text("Informações") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Palavras: ${BlockOps.wordCount(text)}")
                    Text("Caracteres: ${text.replace("\n", "").length}")
                    Text("Tipo: ${content.type.label}")
                    Text("Criada: ${formatDate(content.createdAt)}")
                    Text("Modificada: ${formatDate(content.updatedAt)}")
                    Text("Anexos: ${content.attachments.size}")
                    if (content.conflictOf != null) Text("Cópia criada por conflito de sincronização.", color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = { TextButton(onClick = { infoDialog = false }) { Text("Fechar") } },
        )
    }
    if (trashConfirm) {
        ConfirmDialog("Mover para a lixeira?", "A nota fica na lixeira e pode ser restaurada até ser excluída definitivamente.", "Mover", destructive = true, onDismiss = { trashConfirm = false }, onConfirm = {
            trashConfirm = false
            scope.launch {
                save()
                m.lib.trashNote(initial.id)
                lastPayload = m.c.store.get(initial.id)?.payload
                m.c.sync.requestSync()
                m.nav.popBackStack()
            }
        })
    }
    if (dateDialog) {
        val initialMs = content.journalDate?.let { runCatching { LocalDate.parse(it).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull() }
        val dp = rememberDatePickerState(initialSelectedDateMillis = initialMs ?: System.currentTimeMillis())
        DatePickerDialog(
            onDismissRequest = { dateDialog = false },
            confirmButton = {
                TextButton(onClick = {
                    dateDialog = false
                    dp.selectedDateMillis?.let { ms -> state.updateMeta { it.copy(journalDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()) } }
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { dateDialog = false }) { Text("Cancelar") } },
        ) { DatePicker(dp) }
    }
    if (linkDialog) LinkDialog(state.linkAtCursor()?.value, onDismiss = { linkDialog = false }) { url ->
        linkDialog = false
        state.toggleMark(MarkSpec(MarkStyle.LINK, url))
    }
    if (colorDialog) ColorDialog(onDismiss = { colorDialog = false }) { style, value ->
        colorDialog = false
        state.toggleMark(MarkSpec(style, value))
    }
    openLink?.let { url ->
        ConfirmDialog("Abrir link?", url, "Abrir", onDismiss = { openLink = null }, onConfirm = {
            openLink = null
            try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: ActivityNotFoundException) {
                scope.launch { m.snackbar.showSnackbar("Nenhum app pode abrir este link.") }
            }
        }, dismiss = "Cancelar")
    }
    confirmOpen?.let { ref ->
        ConfirmDialog(
            "Abrir em outro app?",
            "\"${ref.name}\" será descriptografado temporariamente para outro aplicativo abrir. A cópia é apagada quando o cofre é bloqueado.",
            "Abrir",
            onDismiss = { confirmOpen = null },
            onConfirm = {
                confirmOpen = null
                scope.launch {
                    val intent = m.c.attachments.openIntent(ref)
                    if (intent == null) m.snackbar.showSnackbar("Anexo ainda não disponível neste aparelho.")
                    else try { ctx.startActivity(Intent.createChooser(intent, ref.name)) } catch (_: ActivityNotFoundException) { m.snackbar.showSnackbar("Nenhum app pode abrir este arquivo.") }
                }
            },
        )
    }
}

@Composable
private fun SaveIndicator(save: SaveState, unsaved: Boolean, dirty: Boolean, phase: SyncPhase) {
    val g = LocalGlass.current
    val (text, color) = when {
        save == SaveState.ERROR -> "Erro ao salvar" to MaterialTheme.colorScheme.error
        save == SaveState.SAVING || unsaved -> "Salvando…" to g.muted
        dirty && (phase == SyncPhase.OFFLINE || phase == SyncPhase.ERROR || phase == SyncPhase.QUOTA || phase == SyncPhase.SIGNED_OUT) -> "Salvo localmente" to g.muted
        dirty -> "Aguardando sincronização" to g.muted
        else -> "Sincronizado" to Color(0xFF2EAD6B)
    }
    Text(text, style = MaterialTheme.typography.labelSmall, color = color)
}

@Composable
private fun Toolbar(
    state: EditorState,
    busy: Boolean,
    onLink: () -> Unit,
    onColor: () -> Unit,
    onImage: () -> Unit,
    onCamera: () -> Unit,
    onFile: () -> Unit,
) {
    val g = LocalGlass.current
    val focused = state.focused
    val kind = focused?.block?.kind
    var styleMenu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(g.glassStrong).navigationBarsPadding().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tool(Icons.AutoMirrored.Outlined.Undo, "Desfazer", enabled = state.canUndo) { state.undo() }
        Tool(Icons.AutoMirrored.Outlined.Redo, "Refazer", enabled = state.canRedo) { state.redo() }
        Sep()
        if (focused != null && kind != null) {
            Box {
                Tool(Icons.Outlined.TextFields, "Estilo do texto") { styleMenu = true }
                DropdownMenu(styleMenu, onDismissRequest = { styleMenu = false }) {
                    listOf(TextKind.TITLE to "Título", TextKind.HEADING to "Cabeçalho", TextKind.SUBHEADING to "Subcabeçalho", TextKind.BODY to "Corpo", TextKind.CODE to "Bloco de código").forEach { (k, l) ->
                        DropdownMenuItem(text = { Text(l, color = if (kind == k) MaterialTheme.colorScheme.primary else Color.Unspecified) }, onClick = { styleMenu = false; state.setKind(k) })
                    }
                }
            }
            if (kind != TextKind.CODE) {
                Mark(Icons.Outlined.FormatBold, "Negrito", state, MarkStyle.BOLD)
                Mark(Icons.Outlined.FormatItalic, "Itálico", state, MarkStyle.ITALIC)
                Mark(Icons.Outlined.FormatUnderlined, "Sublinhado", state, MarkStyle.UNDERLINE)
                Mark(Icons.Outlined.FormatStrikethrough, "Tachado", state, MarkStyle.STRIKE)
                Mark(Icons.Outlined.Code, "Código em linha", state, MarkStyle.CODE)
                Tool(Icons.Outlined.Link, "Link", active = state.linkAtCursor() != null, onClick = onLink)
                Tool(Icons.Outlined.FormatColorText, "Cor e destaque", onClick = onColor)
            }
            Sep()
            Tool(Icons.AutoMirrored.Outlined.FormatListBulleted, "Lista com marcadores", active = kind == TextKind.BULLET) { state.setKind(TextKind.BULLET) }
            Tool(Icons.Outlined.FormatListNumbered, "Lista numerada", active = kind == TextKind.NUMBERED) { state.setKind(TextKind.NUMBERED) }
            Tool(Icons.Outlined.CheckBox, "Checklist", active = kind == TextKind.CHECK) { state.setKind(TextKind.CHECK) }
            Tool(Icons.Outlined.FormatQuote, "Citação", active = kind == TextKind.QUOTE) { state.setKind(TextKind.QUOTE) }
            Tool(Icons.Outlined.DataObject, "Bloco de código", active = kind == TextKind.CODE) { state.setKind(TextKind.CODE) }
            if (focused.block is Block.Paragraph) {
                val align = (focused.block as Block.Paragraph).align
                Tool(when (align) { Align.START -> Icons.AutoMirrored.Outlined.FormatAlignLeft; Align.CENTER -> Icons.Outlined.FormatAlignCenter; Align.END -> Icons.AutoMirrored.Outlined.FormatAlignRight }, "Alinhamento") { state.cycleAlign() }
            }
            if (kind != TextKind.QUOTE && kind != TextKind.CODE) {
                Tool(Icons.AutoMirrored.Outlined.FormatIndentDecrease, "Diminuir recuo", enabled = focused.block.indentLevel > 0) { state.indent(-1) }
                Tool(Icons.AutoMirrored.Outlined.FormatIndentIncrease, "Aumentar recuo", enabled = focused.block.indentLevel < BlockOps.MAX_INDENT) { state.indent(1) }
            }
            Sep()
        }
        Tool(Icons.Outlined.HorizontalRule, "Divisória") { state.insert(Block.Divider(newId())) }
        Tool(Icons.Outlined.TableChart, "Tabela") { state.insert(Block.Table(newId(), listOf(listOf("", "", ""), listOf("", "", ""), listOf("", "", "")))) }
        Tool(Icons.Outlined.Image, "Imagem", enabled = !busy, onClick = onImage)
        Tool(Icons.Outlined.PhotoCamera, "Câmera", enabled = !busy, onClick = onCamera)
        Tool(Icons.Outlined.AttachFile, "Anexo", enabled = !busy, onClick = onFile)
        if (busy) androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp).padding(start = 6.dp), strokeWidth = 2.dp)
    }
}

@Composable
private fun Sep() = VerticalDivider(Modifier.height(24.dp).padding(horizontal = 4.dp), color = LocalGlass.current.stroke)

@Composable
private fun Mark(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, state: EditorState, style: MarkStyle) =
    Tool(icon, label, active = state.isActive(MarkSpec(style))) { state.toggleMark(MarkSpec(style)) }

@Composable
private fun Tool(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(44.dp).then(if (active) Modifier.background(primary.copy(alpha = 0.16f), CircleShape) else Modifier),
    ) {
        Icon(icon, contentDescription = label, tint = if (!enabled) LocalGlass.current.muted.copy(alpha = 0.4f) else if (active) primary else MaterialTheme.colorScheme.onSurface)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagsDialog(current: List<String>, known: List<String>, onDismiss: () -> Unit, onSave: (List<String>) -> Unit) {
    var tags by remember { mutableStateOf(current) }
    var input by remember { mutableStateOf("") }
    fun add() {
        val t = input.trim().removePrefix("#").take(40)
        if (t.isNotEmpty() && t !in tags && tags.size < 30) tags = tags + t
        input = ""
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Etiquetas") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    tags.forEach { t -> InputChip(selected = true, onClick = { tags = tags - t }, label = { Text(t) }, trailingIcon = { Icon(Icons.Outlined.Delete, "Remover", Modifier.size(16.dp)) }) }
                }
                AppTextField(input, { input = it }, "Nova etiqueta", imeAction = androidx.compose.ui.text.input.ImeAction.Done)
                TextButton(onClick = { add() }, enabled = input.isNotBlank()) { Text("Adicionar") }
                val suggestions = known.filter { it !in tags }.take(12)
                if (suggestions.isNotEmpty()) {
                    Text("Usadas recentemente", style = MaterialTheme.typography.labelSmall, color = LocalGlass.current.muted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        suggestions.forEach { s -> InputChip(selected = false, onClick = { tags = tags + s }, label = { Text(s) }) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { if (input.isNotBlank()) add(); onSave(tags); onDismiss() }) { Text("Salvar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun LinkDialog(existing: String?, onDismiss: () -> Unit, onSave: (String?) -> Unit) {
    var url by remember { mutableStateOf(existing ?: "https://") }
    val valid = url.isBlank() || Regex("^(https?://|mailto:|tel:)[^\\s]+$", RegexOption.IGNORE_CASE).matches(url.trim())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Adicionar link" else "Editar link") },
        text = {
            Column {
                Text("Selecione o texto antes para transformá-lo em link. Somente http(s), mailto e tel são aceitos.", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                AppTextField(url, { url = it }, "Endereço", keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri, isError = !valid)
            }
        },
        confirmButton = { TextButton(enabled = valid && url.isNotBlank(), onClick = { onSave(url.trim()) }) { Text("Aplicar") } },
        dismissButton = {
            Row {
                if (existing != null) TextButton(onClick = { onSave(null) }) { Text("Remover link") }
                TextButton(onClick = onDismiss) { Text("Cancelar") }
            }
        },
    )
}

private val TextColors = listOf("#FFE5484D", "#FFF26B3A", "#FFE8A317", "#FF2EAD6B", "#FF1AA6B7", "#FF4F7CFF", "#FF8E6CFF", "#FFE0559B", "#FF6B7280")
private val HighlightColors = listOf("#FFFFE066", "#FFB2F2BB", "#FFA5D8FF", "#FFFFC9C9", "#FFE5DBFF", "#FFFFD8A8")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorDialog(onDismiss: () -> Unit, onPick: (MarkStyle, String?) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cor do texto") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextColors.forEach { c -> Swatch(c) { onPick(MarkStyle.COLOR, c) } }
                }
                TextButton(onClick = { onPick(MarkStyle.COLOR, null) }) { Text("Sem cor") }
                Text("Destaque", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HighlightColors.forEach { c -> Swatch(c) { onPick(MarkStyle.HIGHLIGHT, c) } }
                }
                TextButton(onClick = { onPick(MarkStyle.HIGHLIGHT, null) }) { Text("Sem destaque") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
    )
}

@Composable
private fun Swatch(hex: String, onClick: () -> Unit) {
    Box(Modifier.size(34.dp).background(parseColor(hex), CircleShape).clickable(onClick = onClick))
}
