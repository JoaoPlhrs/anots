package app.anots.android.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.anots.android.AppContainer
import app.anots.android.session.GoogleResult
import app.anots.android.session.LocalDataOfOtherAccountException
import app.anots.android.ui.theme.AppBackground
import app.anots.android.ui.theme.AppTextField
import app.anots.android.ui.theme.ConfirmDialog
import app.anots.android.ui.theme.ErrorText
import app.anots.android.ui.theme.GlassCard
import app.anots.android.ui.theme.PasswordField
import app.anots.android.ui.theme.PrimaryButton
import app.anots.android.ui.theme.SecondaryButton
import app.anots.core.auth.AccountService
import app.anots.core.auth.Username
import kotlinx.coroutines.launch

private enum class AuthPage { WELCOME, LOGIN, SIGNUP }

fun errorMessage(e: Throwable): String = when (e) {
    is NoGoogleAccountException -> "Nenhuma Conta Google disponível neste aparelho. Adicione uma nas configurações do Android."
    is LocalDataOfOtherAccountException -> "Este aparelho guarda dados de outra conta. Apague os dados locais em Ajustes antes de entrar com outra conta."
    else -> AccountService.message(e)
}

@Composable
fun AuthFlow(c: AppContainer) {
    var page by remember { mutableStateOf(AuthPage.WELCOME) }
    var googleTicket by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val activity = androidx.activity.compose.LocalActivity.current as android.app.Activity

    fun google() {
        scope.launch {
            busy = true
            error = null
            try {
                val t = GoogleSignIn.getToken(activity, c.api)
                if (t != null) {
                    when (val r = c.session.googleLogin(t.idToken, t.nonce)) {
                        is GoogleResult.NeedsSignup -> googleTicket = r.ticket
                        GoogleResult.SignedIn -> {}
                    }
                }
            } catch (e: Exception) {
                error = if (e is androidx.credentials.exceptions.GetCredentialException) "Não foi possível entrar com Google neste aparelho." else errorMessage(e)
            } finally {
                busy = false
            }
        }
    }

    googleTicket?.let { ticket ->
        ConfirmDialog(
            title = "Criar conta com Google?",
            text = "Esta Conta Google ainda não está ligada a nenhuma conta do Anots. Se você já tem uma conta com nome de usuário, " +
                "cancele, entre com usuário e senha e vincule o Google em Ajustes › Conta, para não criar uma conta duplicada.",
            confirm = "Criar conta",
            onConfirm = {
                googleTicket = null
                scope.launch {
                    busy = true
                    runCatching { c.session.googleSignup(ticket) }.onFailure { error = errorMessage(it) }
                    busy = false
                }
            },
            onDismiss = { googleTicket = null },
        )
    }

    AppBackground {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(48.dp))
            Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                GlassCard(shape = RoundedCornerShape(22.dp), strong = true, padding = 18.dp) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                }
            }
            Spacer(Modifier.height(20.dp))
            Text("Anots", style = MaterialTheme.typography.displaySmall)
            Text(
                "Suas anotações, criptografadas no seu aparelho e sincronizadas entre seus dispositivos.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp, bottom = 28.dp),
            )
            GlassCard(Modifier.widthIn(max = 480.dp).fillMaxWidth(), strong = true, padding = 20.dp) {
                when (page) {
                    AuthPage.WELCOME -> Welcome(
                        busy = busy,
                        onGoogle = ::google,
                        onLogin = { error = null; page = AuthPage.LOGIN },
                        onSignup = { error = null; page = AuthPage.SIGNUP },
                    )
                    AuthPage.LOGIN -> LoginForm(c, onBack = { error = null; page = AuthPage.WELCOME }, onError = { error = it })
                    AuthPage.SIGNUP -> SignupForm(c, onBack = { error = null; page = AuthPage.WELCOME }, onError = { error = it })
                }
                ErrorText(error)
            }
            Spacer(Modifier.height(24.dp))
            Text(
                "Entrar identifica sua conta. Suas notas só são abertas com a senha do cofre, que nunca sai deste aparelho.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Welcome(busy: Boolean, onGoogle: () -> Unit, onLogin: () -> Unit, onSignup: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (GoogleSignIn.configured) {
            OutlinedButton(onClick = onGoogle, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)) {
                Text("Continuar com Google")
            }
        }
        PrimaryButton("Entrar com nome de usuário", onLogin, enabled = !busy)
        SecondaryButton("Criar conta com nome de usuário", onSignup, enabled = !busy)
    }
}

@Composable
private fun LoginForm(c: AppContainer, onBack: () -> Unit, onError: (String?) -> Unit) {
    var user by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Entrar", style = MaterialTheme.typography.titleLarge)
        AppTextField(user, { user = it }, "Nome de usuário")
        PasswordField(pw, { pw = it }, "Senha da conta")
        PrimaryButton("Entrar", loading = busy, enabled = user.isNotBlank() && pw.isNotEmpty(), onClick = {
            scope.launch {
                busy = true
                onError(null)
                val chars = pw.toCharArray()
                try {
                    c.session.login(user, chars)
                } catch (e: Exception) {
                    onError(errorMessage(e))
                } finally {
                    chars.fill('\u0000')
                    pw = ""
                    busy = false
                }
            }
        })
        SecondaryButton("Voltar", onBack)
    }
}

@Composable
private fun SignupForm(c: AppContainer, onBack: () -> Unit, onError: (String?) -> Unit) {
    var user by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val normalized = Username.validate(user)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Criar conta", style = MaterialTheme.typography.titleLarge)
        Text("Não pedimos e-mail. Guarde bem seu nome de usuário e sua senha.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AppTextField(
            user, { user = it }, "Nome de usuário",
            supporting = if (user.isNotBlank() && normalized == null) Username.RULES else normalized?.let { "Será salvo como: $it" },
            isError = user.isNotBlank() && normalized == null,
        )
        PasswordField(pw, { pw = it }, "Senha da conta (mín. 10 caracteres)", imeAction = ImeAction.Next)
        PasswordField(pw2, { pw2 = it }, "Repita a senha", isError = pw2.isNotEmpty() && pw != pw2)
        PrimaryButton("Criar conta", loading = busy, enabled = normalized != null && pw.length >= 10 && pw == pw2, onClick = {
            scope.launch {
                busy = true
                onError(null)
                val chars = pw.toCharArray()
                try {
                    c.session.signup(user, chars)
                } catch (e: Exception) {
                    onError(errorMessage(e))
                } finally {
                    chars.fill('\u0000')
                    pw = ""; pw2 = ""
                    busy = false
                }
            }
        })
        SecondaryButton("Voltar", onBack)
    }
}
