package app.anots.android.ui.settings

import androidx.activity.compose.LocalActivity
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockClock
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import app.anots.android.data.exportZip
import app.anots.android.data.fileSizeLabel
import app.anots.android.security.Biometrics
import app.anots.android.session.Prefs
import app.anots.android.session.ThemeMode
import app.anots.android.session.UiPrefs
import app.anots.android.sync.SyncPhase
import app.anots.android.ui.auth.GoogleSignIn
import app.anots.android.ui.auth.errorMessage
import app.anots.android.ui.home.ScreenHeader
import app.anots.android.ui.main.LibrarySnapshot
import app.anots.android.ui.main.LocalMain
import app.anots.android.ui.main.Routes
import app.anots.android.ui.notes.NoteList
import app.anots.android.ui.notes.formatDate
import app.anots.android.ui.theme.AccentChoices
import app.anots.android.ui.theme.AppTextField
import app.anots.android.ui.theme.Centered
import app.anots.android.ui.theme.ConfirmDialog
import app.anots.android.ui.theme.EmptyState
import app.anots.android.ui.theme.ErrorText
import app.anots.android.ui.theme.GlassCard
import app.anots.android.ui.theme.LocalGlass
import app.anots.android.ui.theme.PasswordField
import app.anots.android.ui.theme.PrimaryButton
import app.anots.android.ui.theme.SectionTitle
import app.anots.android.ui.theme.SettingsRow
import app.anots.android.ui.theme.TopBar
import app.anots.core.api.AccountResponse
import app.anots.core.api.DeviceDto
import app.anots.core.api.UsageResponse
import app.anots.core.auth.PasswordPolicy
import app.anots.core.auth.Username
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Composable
private fun SettingsPage(title: String, back: Boolean = true, content: @Composable () -> Unit) {
    val m = LocalMain.current
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        if (back) TopBar(title, onBack = { m.nav.popBackStack() }) else ScreenHeader(title)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp)) {
            content()
        }
    }
}

@Composable
private fun Group(content: @Composable () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), padding = 8.dp) { Column { content() } }
}

// ======================= Settings home =======================

@Composable
fun SettingsScreen() {
    val m = LocalMain.current
    val username by remember { m.c.prefs.data.map { it[Prefs.K.username] } }.collectAsState(initial = null)
    SettingsPage("Ajustes", back = false) {
        Group {
            SettingsRow(Icons.Outlined.AccountCircle, "Conta", username?.let { "@$it" } ?: "Login, Google, exclusão da conta") { m.nav.navigate(Routes.ACCOUNT) }
            SettingsRow(Icons.Outlined.Security, "Segurança", "Bloqueio automático, biometria, senha do cofre") { m.nav.navigate(Routes.SECURITY) }
            SettingsRow(Icons.Outlined.Palette, "Aparência", "Tema e cor de destaque") { m.nav.navigate(Routes.APPEARANCE) }
        }
        SectionTitle("Sincronização")
        Group {
            SettingsRow(Icons.Outlined.Devices, "Dispositivos conectados", "Ver, renomear e desconectar aparelhos") { m.nav.navigate(Routes.DEVICES) }
            SettingsRow(Icons.Outlined.CloudSync, "Sincronização", "Estado, pendências e conflitos") { m.nav.navigate(Routes.SYNC) }
            SettingsRow(Icons.Outlined.Storage, "Armazenamento", "Uso da cota gratuita") { m.nav.navigate(Routes.STORAGE) }
        }
        SectionTitle("Notas")
        Group {
            SettingsRow(Icons.Outlined.Archive, "Arquivadas") { m.nav.navigate(Routes.ARCHIVE) }
            SettingsRow(Icons.Outlined.Delete, "Lixeira") { m.nav.navigate(Routes.TRASH) }
            ExportRow()
        }
        SectionTitle("Sobre")
        Text(
            "Anots criptografa títulos, conteúdo, espaços, etiquetas e anexos neste aparelho antes de enviar. " +
                "O servidor guarda apenas dados cifrados e não consegue recuperar o cofre se você perder a senha e a chave de recuperação.",
            style = MaterialTheme.typography.bodySmall,
            color = LocalGlass.current.muted,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
}

@Composable
private fun ExportRow() {
    val m = LocalMain.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var withAttachments by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            try {
                val r = ctx.contentResolver.openOutputStream(uri)?.use { exportZip(m.lib, m.c.attachments, it, withAttachments) } ?: error("no stream")
                val extra = buildList {
                    if (r.skippedLockedSpaces > 0) add("${r.skippedLockedSpaces} espaço(s) bloqueado(s) não incluído(s)")
                    if (r.missingAttachments > 0) add("${r.missingAttachments} anexo(s) indisponível(is)")
                }.joinToString("; ")
                m.snackbar.showSnackbar("Exportadas ${r.notes} notas e ${r.attachments} anexos." + if (extra.isNotEmpty()) " $extra." else "")
            } catch (e: Exception) {
                m.snackbar.showSnackbar("Falha na exportação.")
            } finally {
                busy = false
            }
        }
    }
    SettingsRow(Icons.Outlined.Download, "Exportar notas", if (busy) "Exportando…" else "Arquivo ZIP com Markdown, sem criptografia") { if (!busy) confirm = true }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            icon = { Icon(Icons.Outlined.Warning, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Exportar sem criptografia?") },
            text = {
                Column {
                    Text("O arquivo exportado NÃO é criptografado: qualquer pessoa ou app com acesso a ele poderá ler suas notas. Guarde-o em local seguro. Espaços protegidos bloqueados não são incluídos.")
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { withAttachments = !withAttachments }) {
                        Checkbox(withAttachments, { withAttachments = it })
                        Text("Incluir imagens e anexos")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { confirm = false; launcher.launch("anots-export.zip") }) { Text("Exportar", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } },
        )
    }
}

// ======================= Account =======================

@Composable
fun AccountScreen() {
    val m = LocalMain.current
    val activity = LocalActivity.current as Activity
    val scope = rememberCoroutineScope()
    val reauth = rememberReauth()
    var account by remember { mutableStateOf<AccountResponse?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh) {
        runCatching { m.c.api.account() }
            .onSuccess { a -> account = a; loadError = null; m.c.prefs.set(Prefs.K.username, a.username) }
            .onFailure { loadError = errorMessage(it) }
    }
    var setUser by remember { mutableStateOf(false) }
    var changePw by remember { mutableStateOf(false) }
    var logoutDialog by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }
    var confirmUnlink by remember { mutableStateOf(false) }
    var confirmRemoveUser by remember { mutableStateOf(false) }

    SettingsPage("Conta") {
        val a = account
        if (a == null) {
            if (loadError != null) {
                ErrorText(loadError)
                TextButton(onClick = { refresh++ }) { Text("Tentar de novo") }
            } else Centered { CircularProgressIndicator() }
        } else {
            SectionTitle("Formas de login")
            Group {
                SettingsRow(Icons.Outlined.Badge, if (a.username != null) "@${a.username}" else "Usuário e senha", if (a.username != null) "Usuário e senha ativos" else "Não configurado")
                if (a.username == null) {
                    SettingsRow(Icons.Outlined.Password, "Criar usuário e senha", "Para entrar também sem Google") { setUser = true }
                } else {
                    SettingsRow(Icons.Outlined.Password, "Alterar senha de login", "Não altera a senha do cofre") { changePw = true }
                    if (a.googleLinked) SettingsRow(Icons.Outlined.LinkOff, "Remover usuário e senha", "Continuar só com Google") { confirmRemoveUser = true }
                }
                if (a.googleLinked) {
                    SettingsRow(Icons.Outlined.Link, "Google vinculado", "Você pode entrar com sua Conta Google")
                    if (a.username != null) SettingsRow(Icons.Outlined.LinkOff, "Desvincular Google") { confirmUnlink = true }
                } else {
                    SettingsRow(
                        Icons.Outlined.Link, "Vincular Conta Google",
                        if (GoogleSignIn.configured) "Entrar com Google nesta mesma conta" else "Login com Google não configurado neste build",
                        onClick = if (GoogleSignIn.configured) ({
                            reauth.run {
                                val t = GoogleSignIn.getToken(activity, m.c.api) ?: return@run
                                account = m.c.api.linkGoogle(app.anots.core.api.LinkGoogleRequest(t.idToken, t.nonce))
                                m.snackbar.showSnackbar("Conta Google vinculada.")
                            }
                        }) else null,
                    )
                }
            }
            Text(
                "A senha de login só serve para entrar na conta. A senha do cofre (em Segurança) é outra e protege a criptografia das notas.",
                style = MaterialTheme.typography.bodySmall, color = LocalGlass.current.muted, modifier = Modifier.padding(8.dp),
            )
            SectionTitle("Sessão")
            Group {
                SettingsRow(Icons.AutoMirrored.Outlined.Logout, "Sair desta conta") { logoutDialog = true }
            }
            SectionTitle("Zona de perigo")
            Group {
                SettingsRow(Icons.Outlined.DeleteForever, "Excluir conta", "Apaga a conta e todos os dados do servidor", tint = MaterialTheme.colorScheme.error) { deleteDialog = true }
            }
            Text("Conta criada em ${formatDate(a.createdAt)}", style = MaterialTheme.typography.bodySmall, color = LocalGlass.current.muted, modifier = Modifier.padding(8.dp))
        }
    }

    ReauthHost(reauth, account?.googleLinked == true)

    if (setUser) CredentialDialog(withUsername = true, onDismiss = { setUser = false }) { u, pw ->
        setUser = false
        reauth.run {
            try { m.c.accounts.setUsername(u, pw) } finally { pw.fill('\u0000') }
            m.c.prefs.set(Prefs.K.username, Username.normalize(u))
            refresh++
            m.snackbar.showSnackbar("Usuário criado.")
        }
    }
    if (changePw) CredentialDialog(withUsername = false, onDismiss = { changePw = false }) { _, pw ->
        changePw = false
        reauth.run {
            try { m.c.accounts.changeLoginPassword(pw) } finally { pw.fill('\u0000') }
            m.snackbar.showSnackbar("Senha de login alterada.")
        }
    }
    if (confirmUnlink) ConfirmDialog("Desvincular Google?", "Você continuará entrando com usuário e senha.", "Desvincular", destructive = true, onDismiss = { confirmUnlink = false }, onConfirm = {
        confirmUnlink = false
        reauth.run { account = m.c.api.unlinkGoogle() }
    })
    if (confirmRemoveUser) ConfirmDialog("Remover usuário e senha?", "Você passará a entrar apenas com Google.", "Remover", destructive = true, onDismiss = { confirmRemoveUser = false }, onConfirm = {
        confirmRemoveUser = false
        reauth.run { account = m.c.api.removeUsername(); m.c.prefs.set(Prefs.K.username, null) }
    })
    if (logoutDialog) {
        var wipe by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { logoutDialog = false },
            title = { Text("Sair da conta?") },
            text = {
                Column {
                    Text("Este aparelho deixa de sincronizar. Alterações ainda não sincronizadas ficam apenas aqui.")
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { wipe = !wipe }) {
                        Checkbox(wipe, { wipe = it })
                        Text("Apagar também a cópia local (criptografada) deste aparelho")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { logoutDialog = false; scope.launch { m.c.session.logout(wipe) } }) { Text("Sair", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { logoutDialog = false }) { Text("Cancelar") } },
        )
    }
    if (deleteDialog) {
        var typed by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { deleteDialog = false },
            icon = { Icon(Icons.Outlined.Warning, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Excluir conta definitivamente?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Todas as notas, espaços, anexos e dispositivos serão apagados do servidor, e a cópia local deste aparelho também. Isso não pode ser desfeito. Exporte antes se quiser guardar uma cópia.")
                    AppTextField(typed, { typed = it }, "Digite EXCLUIR para confirmar")
                }
            },
            confirmButton = {
                TextButton(enabled = typed.trim() == "EXCLUIR", onClick = {
                    deleteDialog = false
                    reauth.run { m.c.session.deleteAccount() }
                }) { Text("Excluir conta", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteDialog = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun CredentialDialog(withUsername: Boolean, onDismiss: () -> Unit, onConfirm: (String, CharArray) -> Unit) {
    var u by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    val userOk = !withUsername || Username.validate(u) != null
    val pwIssue = PasswordPolicy.check(pw.toCharArray())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (withUsername) "Criar usuário e senha" else "Nova senha de login") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (withUsername) AppTextField(u, { u = it }, "Nome de usuário", supporting = Username.RULES, isError = u.isNotEmpty() && !userOk)
                PasswordField(pw, { pw = it }, "Senha", supporting = "Mínimo de ${PasswordPolicy.MIN_LENGTH} caracteres", imeAction = androidx.compose.ui.text.input.ImeAction.Next)
                PasswordField(pw2, { pw2 = it }, "Repita a senha", isError = pw2.isNotEmpty() && pw2 != pw)
            }
        },
        confirmButton = {
            TextButton(enabled = userOk && pwIssue == null && pw == pw2, onClick = {
                val chars = pw.toCharArray()
                pw = ""; pw2 = ""
                onConfirm(u, chars)
            }) { Text("Salvar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

// ======================= Security =======================

@Composable
fun SecurityScreen() {
    val m = LocalMain.current
    val activity = LocalActivity.current as FragmentActivity
    val scope = rememberCoroutineScope()
    val ui by m.c.prefs.ui.collectAsState(initial = UiPrefs())
    var bio by remember { mutableStateOf(false) }
    var bioRefresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(bioRefresh) { bio = m.c.session.biometricEnabled() }
    var changeVault by remember { mutableStateOf(false) }
    var regen by remember { mutableStateOf(false) }

    SettingsPage("Segurança") {
        SectionTitle("Bloqueio automático do cofre")
        Group {
            val options = listOf(0 to "Ao sair do app", 60 to "Após 1 minuto", 300 to "Após 5 minutos", 900 to "Após 15 minutos", 3600 to "Após 1 hora", -1 to "Nunca (não recomendado)")
            options.forEach { (s, label) ->
                Row(Modifier.fillMaxWidth().clickable { scope.launch { m.c.prefs.set(Prefs.K.autoLock, s) } }.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(ui.autoLockSeconds == s, { scope.launch { m.c.prefs.set(Prefs.K.autoLock, s) } })
                    Text(label)
                }
            }
        }
        SectionTitle("Desbloqueio")
        Group {
            val available = Biometrics.available(activity)
            SettingsRow(
                Icons.Outlined.Fingerprint, "Desbloquear com biometria",
                if (available) "Conveniência local: a senha do cofre continua necessária em outros aparelhos" else "Biometria forte não disponível neste aparelho",
                trailing = {
                    Switch(checked = bio, enabled = available, onCheckedChange = { on ->
                        scope.launch {
                            if (on) { if (!m.c.session.enableBiometric(activity)) m.snackbar.showSnackbar("Biometria não ativada.") } else m.c.session.disableBiometric()
                            bioRefresh++
                        }
                    })
                },
            )
            SettingsRow(Icons.Outlined.Lock, "Bloquear agora", "Apaga as chaves da memória") { m.c.session.lockNow() }
        }
        SectionTitle("Privacidade da tela")
        Group {
            SettingsRow(Icons.Outlined.VisibilityOff, "Ocultar conteúdo", "Bloqueia capturas de tela e oculta a prévia nos apps recentes",
                trailing = { Switch(ui.secureScreen, { v -> scope.launch { m.c.prefs.set(Prefs.K.secureScreen, v) } }) })
        }
        SectionTitle("Cofre")
        Group {
            SettingsRow(Icons.Outlined.Key, "Alterar senha do cofre", "As notas não são recriptografadas: só a chave mestra é protegida de novo") { changeVault = true }
            SettingsRow(Icons.Outlined.Restore, "Gerar nova chave de recuperação", "A chave antiga deixa de funcionar") { regen = true }
        }
        SectionTitle("Lixeira")
        Group {
            Text("Notas na lixeira são excluídas definitivamente após:", modifier = Modifier.padding(8.dp))
            Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(7, 30, 90).forEach { d -> FilterChip(ui.trashRetentionDays == d, { scope.launch { m.c.prefs.set(Prefs.K.retention, d) } }, label = { Text("$d dias") }) }
            }
        }
    }

    if (changeVault) VaultPasswordDialog(onDismiss = { changeVault = false }) { current, new ->
        changeVault = false
        scope.launch {
            try {
                if (!m.c.session.verifyVaultPassword(current)) { m.snackbar.showSnackbar("Senha atual do cofre incorreta."); return@launch }
                m.c.session.changeVaultPassword(new)
                m.snackbar.showSnackbar("Senha do cofre alterada. Use a nova senha em todos os aparelhos.")
            } catch (e: Exception) {
                m.snackbar.showSnackbar(if (e is app.anots.core.api.ApiException && e.status == 409) "O cofre foi alterado em outro aparelho. Tente de novo." else errorMessage(e))
            } finally {
                current.fill('\u0000'); new.fill('\u0000')
            }
        }
    }
    if (regen) {
        var pw by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { regen = false },
            title = { Text("Nova chave de recuperação") },
            text = {
                Column {
                    Text("A chave atual deixará de funcionar. A nova será mostrada uma única vez. Confirme a senha do cofre.")
                    Spacer(Modifier.height(8.dp))
                    PasswordField(pw, { pw = it }, "Senha do cofre")
                }
            },
            confirmButton = {
                TextButton(enabled = pw.isNotEmpty(), onClick = {
                    val chars = pw.toCharArray()
                    pw = ""
                    regen = false
                    scope.launch {
                        try {
                            if (!m.c.session.verifyVaultPassword(chars)) { m.snackbar.showSnackbar("Senha do cofre incorreta."); return@launch }
                            m.c.session.regenerateRecoveryKey()
                        } catch (e: Exception) {
                            m.snackbar.showSnackbar(errorMessage(e))
                        } finally {
                            chars.fill('\u0000')
                        }
                    }
                }) { Text("Gerar") }
            },
            dismissButton = { TextButton(onClick = { regen = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun VaultPasswordDialog(onDismiss: () -> Unit, onConfirm: (CharArray, CharArray) -> Unit) {
    var cur by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    val issue = PasswordPolicy.check(pw.toCharArray())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Alterar senha do cofre") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PasswordField(cur, { cur = it }, "Senha atual do cofre", imeAction = androidx.compose.ui.text.input.ImeAction.Next)
                PasswordField(pw, { pw = it }, "Nova senha do cofre", supporting = "Mínimo de ${PasswordPolicy.MIN_LENGTH} caracteres. Se esquecer, só a chave de recuperação salva o cofre.", imeAction = androidx.compose.ui.text.input.ImeAction.Next)
                PasswordField(pw2, { pw2 = it }, "Repita a nova senha", isError = pw2.isNotEmpty() && pw != pw2)
            }
        },
        confirmButton = {
            TextButton(enabled = cur.isNotEmpty() && issue == null && pw == pw2, onClick = {
                val a = cur.toCharArray()
                val b = pw.toCharArray()
                cur = ""; pw = ""; pw2 = ""
                onConfirm(a, b)
            }) { Text("Alterar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

// ======================= Appearance =======================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppearanceScreen() {
    val m = LocalMain.current
    val scope = rememberCoroutineScope()
    val ui by m.c.prefs.ui.collectAsState(initial = UiPrefs())
    SettingsPage("Aparência") {
        SectionTitle("Tema")
        Group {
            listOf(ThemeMode.SYSTEM to "Seguir o sistema", ThemeMode.LIGHT to "Claro", ThemeMode.DARK to "Escuro").forEach { (mode, label) ->
                Row(Modifier.fillMaxWidth().clickable { scope.launch { m.c.prefs.set(Prefs.K.theme, mode.name) } }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(ui.theme == mode, { scope.launch { m.c.prefs.set(Prefs.K.theme, mode.name) } })
                    Text(label)
                }
            }
        }
        SectionTitle("Cor de destaque")
        Group {
            FlowRow(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AccentChoices.forEach { a ->
                    Box(
                        Modifier.size(40.dp).background(Color(a), CircleShape)
                            .then(if (ui.accent == a) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                            .clickable { scope.launch { m.c.prefs.set(Prefs.K.accent, a) } },
                        contentAlignment = Alignment.Center,
                    ) { if (ui.accent == a) Icon(Icons.Outlined.Check, contentDescription = "Selecionada", tint = Color.White) }
                }
            }
        }
    }
}

// ======================= Devices =======================

@Composable
fun DevicesScreen() {
    val m = LocalMain.current
    val reauth = rememberReauth()
    var devices by remember { mutableStateOf<List<DeviceDto>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var googleLinked by remember { mutableStateOf(false) }
    LaunchedEffect(refresh) {
        runCatching { m.c.api.devices().devices }.onSuccess { devices = it; error = null }.onFailure { error = errorMessage(it) }
        runCatching { googleLinked = m.c.api.account().googleLinked }
    }
    var rename by remember { mutableStateOf<DeviceDto?>(null) }
    var revoke by remember { mutableStateOf<DeviceDto?>(null) }
    var revokeOthers by remember { mutableStateOf(false) }

    SettingsPage("Dispositivos conectados") {
        val list = devices
        when {
            list == null && error != null -> { ErrorText(error); TextButton(onClick = { refresh++ }) { Text("Tentar de novo") } }
            list == null -> Centered { CircularProgressIndicator() }
            else -> {
                val active = list.filter { it.revokedAt == null }.sortedByDescending { it.current }
                val revoked = list.filter { it.revokedAt != null }
                Group {
                    active.forEach { d ->
                        SettingsRow(
                            Icons.Outlined.Smartphone,
                            d.name + if (d.current) " (este aparelho)" else "",
                            buildString {
                                append("Adicionado em ${formatDate(d.createdAt)}")
                                d.lastSyncAt?.let { append("\nÚltima sincronização: ${formatDate(it)}") } ?: d.lastSeenAt?.let { append("\nVisto em ${formatDate(it)}") }
                            },
                            trailing = {
                                Row {
                                    TextButton(onClick = { rename = d }) { Icon(Icons.Outlined.Edit, contentDescription = "Renomear") }
                                    if (!d.current) TextButton(onClick = { revoke = d }) { Text("Desconectar", color = MaterialTheme.colorScheme.error) }
                                }
                            },
                        )
                    }
                }
                if (active.size > 1) {
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton("Encerrar todas as outras sessões", onClick = { revokeOthers = true })
                }
                Text(
                    "Desconectar um aparelho encerra a sessão dele imediatamente. As notas que já estão nele continuam cifradas e protegidas pela senha do cofre; ele não recebe mais atualizações.",
                    style = MaterialTheme.typography.bodySmall, color = LocalGlass.current.muted, modifier = Modifier.padding(8.dp),
                )
                if (revoked.isNotEmpty()) {
                    SectionTitle("Desconectados")
                    Group { revoked.forEach { d -> SettingsRow(Icons.Outlined.Smartphone, d.name, "Desconectado em ${formatDate(d.revokedAt!!)}", tint = LocalGlass.current.muted) } }
                }
            }
        }
    }
    ReauthHost(reauth, googleLinked)

    rename?.let { d ->
        var name by remember(d.id) { mutableStateOf(d.name) }
        AlertDialog(
            onDismissRequest = { rename = null },
            title = { Text("Renomear aparelho") },
            text = { AppTextField(name, { name = it.take(64) }, "Nome") },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    rename = null
                    reauth.run {
                        m.c.api.renameDevice(d.id, name.trim())
                        if (d.current) m.c.prefs.set(Prefs.K.deviceName, name.trim())
                        refresh++
                    }
                }) { Text("Salvar") }
            },
            dismissButton = { TextButton(onClick = { rename = null }) { Text("Cancelar") } },
        )
    }
    revoke?.let { d ->
        ConfirmDialog("Desconectar ${d.name}?", "A sessão desse aparelho será encerrada agora.", "Desconectar", destructive = true, onDismiss = { revoke = null }, onConfirm = {
            revoke = null
            reauth.run { m.c.api.revokeDevice(d.id); refresh++ }
        })
    }
    if (revokeOthers) ConfirmDialog("Encerrar outras sessões?", "Todos os outros aparelhos serão desconectados.", "Encerrar", destructive = true, onDismiss = { revokeOthers = false }, onConfirm = {
        revokeOthers = false
        reauth.run {
            devices.orEmpty().filter { !it.current && it.revokedAt == null }.forEach { m.c.api.revokeDevice(it.id) }
            refresh++
        }
    })
}

// ======================= Sync =======================

@Composable
fun SyncScreen() {
    val m = LocalMain.current
    val scope = rememberCoroutineScope()
    val st by m.c.sync.status.collectAsState()
    val pending by m.c.db.records().observeDirtyCount().collectAsState(initial = 0)
    val uploads by m.c.db.records().observePendingUploads().collectAsState(initial = 0)
    val conflicts by m.c.db.records().observeConflictCount().collectAsState(initial = 0)
    SettingsPage("Sincronização") {
        Group {
            val (label, color) = when (st.phase) {
                SyncPhase.IDLE -> (if (pending == 0) "Tudo sincronizado" else "Aguardando sincronização") to (if (pending == 0) Color(0xFF2EAD6B) else LocalGlass.current.muted)
                SyncPhase.SYNCING -> "Sincronizando…" to MaterialTheme.colorScheme.primary
                SyncPhase.OFFLINE -> "Sem conexão — salvando localmente" to LocalGlass.current.muted
                SyncPhase.ERROR -> "Erro de sincronização" to MaterialTheme.colorScheme.error
                SyncPhase.QUOTA -> "Limite de cota atingido" to MaterialTheme.colorScheme.error
                SyncPhase.SIGNED_OUT -> "Sessão encerrada" to MaterialTheme.colorScheme.error
            }
            SettingsRow(Icons.Outlined.Sync, label, st.message, tint = color)
            SettingsRow(Icons.Outlined.CloudSync, "Última sincronização", st.lastSuccessAt?.let { formatDate(it) } ?: "Ainda não sincronizado")
            SettingsRow(Icons.Outlined.Edit, "Alterações pendentes", "$pending registro(s) e $uploads anexo(s) aguardando envio")
            st.lastReport?.blockedUploads?.takeIf { it > 0 }?.let {
                SettingsRow(Icons.Outlined.Warning, "$it anexo(s) não enviados", st.lastReport?.blockedReason ?: "Limite de tamanho ou cota", tint = MaterialTheme.colorScheme.error)
            }
            if (conflicts > 0) SettingsRow(Icons.Outlined.Warning, "$conflicts conflito(s) aguardando", "Serão transformados em cópias quando o cofre estiver desbloqueado")
        }
        Spacer(Modifier.height(12.dp))
        PrimaryButton("Sincronizar agora", loading = st.phase == SyncPhase.SYNCING, onClick = { scope.launch { m.c.sync.syncNow() } })
        Text(
            "Quando a mesma nota é editada em dois aparelhos ao mesmo tempo, nenhuma versão é descartada: a outra versão vira uma nota “(conflito – aparelho, data)” no mesmo espaço para você comparar.",
            style = MaterialTheme.typography.bodySmall, color = LocalGlass.current.muted, modifier = Modifier.padding(8.dp),
        )
    }
}

// ======================= Storage =======================

@Composable
fun StorageScreen() {
    val m = LocalMain.current
    val ctx = LocalContext.current
    var usage by remember { mutableStateOf<UsageResponse?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var local by remember { mutableStateOf(0L to 0L) }
    LaunchedEffect(Unit) {
        runCatching { m.c.api.usage() }.onSuccess { usage = it }.onFailure { error = errorMessage(it) }
        local = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val db = ctx.getDatabasePath("anots.db").length()
            val att = java.io.File(ctx.filesDir, "att").listFiles()?.sumOf { it.length() } ?: 0L
            db to att
        }
    }
    SettingsPage("Armazenamento") {
        SectionTitle("Na nuvem (sua conta)")
        Group {
            val u = usage
            when {
                u != null -> Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val frac = if (u.quotaBytes > 0) (u.attachmentBytes.toFloat() / u.quotaBytes).coerceIn(0f, 1f) else 0f
                    Text("Anexos: ${ctx.fileSizeLabel(u.attachmentBytes)} de ${ctx.fileSizeLabel(u.quotaBytes)}")
                    LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth(), color = if (frac > 0.9f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    Text("${u.attachmentCount} de ${u.maxAttachments} arquivos · máx. ${ctx.fileSizeLabel(u.maxFileBytes)} por arquivo", style = MaterialTheme.typography.bodySmall)
                    Text("${u.recordCount} notas e espaços sincronizados (máx. ${ctx.fileSizeLabel(u.maxRecordBytes)} por nota)", style = MaterialTheme.typography.bodySmall)
                }
                error != null -> ErrorText(error)
                else -> Centered { CircularProgressIndicator() }
            }
        }
        SectionTitle("Neste aparelho")
        Group {
            SettingsRow(Icons.Outlined.Storage, "Banco local cifrado", ctx.fileSizeLabel(local.first))
            SettingsRow(Icons.Outlined.Storage, "Anexos cifrados", ctx.fileSizeLabel(local.second))
        }
        Text(
            "O serviço roda no plano gratuito da Cloudflare. Se o limite diário gratuito for atingido, a sincronização pausa até o dia seguinte (00:00 UTC) — nada é cobrado e nada é perdido: tudo continua salvo neste aparelho.",
            style = MaterialTheme.typography.bodySmall, color = LocalGlass.current.muted, modifier = Modifier.padding(8.dp),
        )
    }
}

// ======================= Trash / Archive =======================

@Composable
fun TrashScreen(snap: LibrarySnapshot) {
    val m = LocalMain.current
    val scope = rememberCoroutineScope()
    val ui by m.c.prefs.ui.collectAsState(initial = UiPrefs())
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirmEmpty by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val notes = snap.trashed.sortedByDescending { it.content.trashedAt }

    suspend fun deleteForever(ids: Collection<String>) {
        val att = snap.notes.filter { it.id in ids }.flatMap { n -> n.content.attachments.map { it.id } }
        ids.forEach { m.lib.deleteNotePermanently(it) }
        m.c.attachments.deleteIfOrphaned(m.lib, att)
        m.c.sync.requestSync()
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("Lixeira", onBack = { m.nav.popBackStack() }) {
            if (notes.isNotEmpty() && selected.isEmpty()) TextButton(onClick = { confirmEmpty = true }) { Text("Esvaziar", color = MaterialTheme.colorScheme.error) }
        }
        if (selected.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${selected.size} selecionada(s)", modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    val ids = selected; selected = emptySet()
                    scope.launch { ids.forEach { m.lib.restoreNote(it) }; m.c.sync.requestSync() }
                }) { Text("Restaurar") }
                TextButton(onClick = { confirmDelete = true }) { Text("Excluir", color = MaterialTheme.colorScheme.error) }
            }
        }
        Text("Notas na lixeira são excluídas definitivamente após ${ui.trashRetentionDays} dias.", style = MaterialTheme.typography.bodySmall, color = LocalGlass.current.muted, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        if (notes.isEmpty()) EmptyState(Icons.Outlined.Delete, "Lixeira vazia", "Notas excluídas aparecem aqui.")
        else NoteList(
            notes = notes, spaceOf = { snap.space(it) }, selection = selected,
            onOpen = { n -> selected = setOf(n.id) },
            onToggle = { n -> selected = if (n.id in selected) selected - n.id else selected + n.id },
        )
    }
    if (confirmEmpty) ConfirmDialog("Esvaziar a lixeira?", "${notes.size} nota(s) serão excluídas definitivamente em todos os aparelhos.", "Esvaziar", destructive = true, onDismiss = { confirmEmpty = false }, onConfirm = {
        confirmEmpty = false
        scope.launch { deleteForever(notes.map { it.id }) }
    })
    if (confirmDelete) ConfirmDialog("Excluir definitivamente?", "${selected.size} nota(s) serão excluídas em todos os aparelhos. Isso não pode ser desfeito.", "Excluir", destructive = true, onDismiss = { confirmDelete = false }, onConfirm = {
        confirmDelete = false
        val ids = selected; selected = emptySet()
        scope.launch { deleteForever(ids) }
    })
}

@Composable
fun ArchiveScreen(snap: LibrarySnapshot) {
    val m = LocalMain.current
    val scope = rememberCoroutineScope()
    val archivedSpaces = snap.spaces.filter { it.meta.archived && it.meta.trashedAt == null }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("Arquivadas", onBack = { m.nav.popBackStack() })
        if (archivedSpaces.isNotEmpty()) {
            SectionTitle("Espaços arquivados", Modifier.padding(horizontal = 16.dp))
            Column(Modifier.padding(horizontal = 16.dp)) {
                Group {
                    archivedSpaces.forEach { s ->
                        SettingsRow(Icons.Outlined.Archive, s.meta.name, trailing = {
                            TextButton(onClick = { scope.launch { m.lib.updateSpace(s.id) { it.copy(archived = false) }; m.c.sync.requestSync() } }) {
                                Icon(Icons.Outlined.Unarchive, null); Spacer(Modifier.width(4.dp)); Text("Desarquivar")
                            }
                        }, onClick = { m.nav.navigate(Routes.space(s.id)) })
                    }
                }
            }
        }
        val notes = snap.archived.sortedByDescending { it.content.updatedAt }
        if (notes.isEmpty() && archivedSpaces.isEmpty()) EmptyState(Icons.Outlined.Archive, "Nada arquivado", "Notas e espaços arquivados saem das listas, mas continuam na pesquisa com o filtro “Arquivadas”.")
        else NoteList(notes = notes, spaceOf = { snap.space(it) }, selection = emptySet(), onOpen = { m.nav.navigate(Routes.note(it.id)) }, onToggle = { m.nav.navigate(Routes.note(it.id)) })
    }
}

