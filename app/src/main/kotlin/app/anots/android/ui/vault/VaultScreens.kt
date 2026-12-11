package app.anots.android.ui.vault

import androidx.activity.compose.LocalActivity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import app.anots.android.AppContainer
import app.anots.android.ui.auth.errorMessage
import app.anots.android.ui.theme.AppBackground
import app.anots.android.ui.theme.AppTextField
import app.anots.android.ui.theme.ConfirmDialog
import app.anots.android.ui.theme.ErrorText
import app.anots.android.ui.theme.GlassCard
import app.anots.android.ui.theme.Mono
import app.anots.android.ui.theme.PasswordField
import app.anots.android.ui.theme.PrimaryButton
import app.anots.android.ui.theme.SecondaryButton
import app.anots.core.auth.PasswordPolicy
import app.anots.core.crypto.WrongSecretException
import kotlinx.coroutines.launch

@Composable
private fun VaultFrame(title: String, subtitle: String, content: @Composable () -> Unit) {
    AppBackground {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(40.dp))
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
            Spacer(Modifier.height(12.dp))
            Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))
            GlassCard(Modifier.widthIn(max = 520.dp).fillMaxWidth(), strong = true, padding = 20.dp) { content() }
        }
    }
}

@Composable
fun VaultSetupScreen(c: AppContainer) {
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var understood by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val problem = if (pw.isEmpty()) null else PasswordPolicy.check(pw.toCharArray())

    VaultFrame("Crie a senha do cofre", "Ela protege o conteúdo das suas notas e é diferente da senha de login. Nunca é enviada ao servidor.") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PasswordField(pw, { pw = it }, "Senha do cofre", imeAction = ImeAction.Next,
                supporting = when (problem) {
                    null -> "Use uma frase longa que você não usa em outro lugar."
                    else -> "Mínimo de ${PasswordPolicy.MIN_LENGTH} caracteres variados."
                },
                isError = problem != null)
            PasswordField(pw2, { pw2 = it }, "Confirme a senha do cofre", isError = pw2.isNotEmpty() && pw2 != pw)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(understood, { understood = it })
                Text(
                    "Entendo que, se eu perder a senha do cofre e a chave de recuperação, minhas notas não poderão ser recuperadas por ninguém.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            PrimaryButton("Criar cofre", loading = busy, enabled = problem == null && pw.isNotEmpty() && pw == pw2 && understood, onClick = {
                scope.launch {
                    busy = true
                    error = null
                    val chars = pw.toCharArray()
                    try {
                        c.session.createVault(chars)
                    } catch (e: Exception) {
                        error = errorMessage(e)
                    } finally {
                        chars.fill('\u0000')
                        pw = ""; pw2 = ""
                        busy = false
                    }
                }
            })
            SecondaryButton("Sair da conta", { confirmLogout = true })
            ErrorText(error)
        }
    }
    if (confirmLogout) {
        ConfirmDialog("Sair da conta?", "Você poderá entrar novamente depois.", "Sair", onConfirm = {
            confirmLogout = false
            scope.launch { c.session.logout(wipeLocal = false) }
        }, onDismiss = { confirmLogout = false })
    }
}

fun copySensitive(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText(label, text)
    // Keeps the value out of clipboard previews / suggestions on Android 13+.
    clip.description.extras = PersistableBundle().apply {
        if (Build.VERSION.SDK_INT >= 33) putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        else putBoolean("android.content.extra.IS_SENSITIVE", true)
    }
    cm.setPrimaryClip(clip)
}

/** Shown exactly once after the vault is created or the recovery key is replaced. */
@Composable
fun RecoveryKeyScreen(text: String, onDone: () -> Unit) {
    var saved by remember { mutableStateOf(false) }
    val context = LocalContext.current
    VaultFrame("Sua chave de recuperação", "Ela abre o cofre se você esquecer a senha. Será mostrada só agora.") {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassCard(Modifier.fillMaxWidth(), padding = 14.dp) {
                SelectionContainer {
                    Text(text, fontFamily = Mono, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.sp)
                }
            }
            Text(
                "• Anote em papel ou guarde em um gerenciador de senhas offline.\n" +
                    "• Não envie por mensagem nem salve em fotos na nuvem.\n" +
                    "• Quem tiver esta chave e acesso à sua conta pode ler suas notas.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = { copySensitive(context, "Chave de recuperação", text) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Key, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Copiar (limpe a área de transferência depois)")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(saved, { saved = it })
                Text("Guardei a chave de recuperação em um lugar seguro.", style = MaterialTheme.typography.bodySmall)
            }
            PrimaryButton("Continuar", onDone, enabled = saved)
        }
    }
}

@Composable
fun UnlockScreen(c: AppContainer) {
    var pw by remember { mutableStateOf("") }
    var recovery by remember { mutableStateOf("") }
    var useRecovery by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var bio by remember { mutableStateOf(false) }
    var logout by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current as FragmentActivity

    fun tryBiometric() {
        scope.launch {
            if (!c.session.unlockWithBiometric(activity)) error = if (c.session.biometricEnabled()) null else "Use a senha do cofre."
        }
    }

    LaunchedEffect(Unit) {
        bio = c.session.biometricEnabled() && app.anots.android.security.Biometrics.available(activity)
        if (bio) tryBiometric()
    }

    VaultFrame("Cofre bloqueado", "Desbloqueie para ver suas notas. A sincronização continua funcionando com o cofre bloqueado.") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!useRecovery) {
                PasswordField(pw, { pw = it }, "Senha do cofre")
            } else {
                AppTextField(recovery, { recovery = it }, "Chave de recuperação", singleLine = false, supporting = "Formato XXXX-XXXX-…")
            }
            PrimaryButton("Desbloquear", loading = busy, enabled = if (useRecovery) recovery.isNotBlank() else pw.isNotEmpty(), onClick = {
                scope.launch {
                    busy = true
                    error = null
                    try {
                        if (useRecovery) {
                            c.session.unlockWithRecovery(recovery)
                            recovery = ""
                        } else {
                            val chars = pw.toCharArray()
                            try { c.session.unlock(chars) } finally { chars.fill('\u0000') }
                            pw = ""
                        }
                    } catch (e: WrongSecretException) {
                        error = if (useRecovery) "Chave de recuperação inválida." else "Senha do cofre incorreta."
                    } catch (e: Exception) {
                        error = errorMessage(e)
                    } finally {
                        busy = false
                    }
                }
            })
            if (bio && !useRecovery) {
                OutlinedButton(onClick = ::tryBiometric, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Fingerprint, contentDescription = null)
                    Spacer(Modifier.size(8.dp))
                    Text("Usar biometria")
                }
            }
            SecondaryButton(if (useRecovery) "Usar senha do cofre" else "Esqueci a senha: usar chave de recuperação", { useRecovery = !useRecovery; error = null })
            SecondaryButton("Sair da conta", { logout = true })
            ErrorText(error)
        }
    }
    if (logout) {
        ConfirmDialog(
            "Sair da conta?",
            "Os dados criptografados deste aparelho ficam guardados para quando você entrar novamente. Para apagá-los, use Ajustes › Conta depois de desbloquear.",
            "Sair",
            onConfirm = { logout = false; scope.launch { c.session.logout(wipeLocal = false) } },
            onDismiss = { logout = false },
        )
    }
}
