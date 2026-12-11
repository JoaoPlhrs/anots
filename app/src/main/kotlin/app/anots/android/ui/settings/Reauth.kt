package app.anots.android.ui.settings

import androidx.activity.compose.LocalActivity
import android.app.Activity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.anots.android.session.Prefs
import app.anots.android.ui.auth.GoogleSignIn
import app.anots.android.ui.auth.errorMessage
import app.anots.android.ui.main.LocalMain
import app.anots.android.ui.theme.ErrorText
import app.anots.android.ui.theme.PasswordField
import app.anots.core.api.ApiException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Runs account operations that the server only accepts shortly after the user proved their identity
 * again. On `reauth_required`, asks for the login password (or Google) and retries once.
 */
class Reauth(private val scope: CoroutineScope, private val onError: suspend (String) -> Unit) {
    var pending by mutableStateOf<(suspend () -> Unit)?>(null)
    var busy by mutableStateOf(false)

    fun run(action: suspend () -> Unit) {
        scope.launch {
            busy = true
            try {
                action()
            } catch (e: ApiException) {
                if (e.needsReauth) pending = action else onError(errorMessage(e))
            } catch (e: Exception) {
                onError(errorMessage(e))
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun rememberReauth(): Reauth {
    val m = LocalMain.current
    val scope = rememberCoroutineScope()
    return remember { Reauth(scope) { m.snackbar.showSnackbar(it) } }
}

@Composable
fun ReauthHost(r: Reauth, googleLinked: Boolean) {
    val action = r.pending ?: return
    val m = LocalMain.current
    val activity = LocalActivity.current as Activity
    val scope = rememberCoroutineScope()
    val username by remember { m.c.prefs.data.map { it[Prefs.K.username] } }.collectAsState(initial = null)
    var pw by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun after(block: suspend () -> Unit) {
        scope.launch {
            busy = true
            error = null
            try {
                block()
                r.pending = null
                r.run(action)
            } catch (e: Exception) {
                error = errorMessage(e)
            } finally {
                busy = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) r.pending = null },
        title = { Text("Confirme que é você") },
        text = {
            Column {
                Text("Para alterar dados da conta, confirme sua identidade novamente.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                if (username != null) {
                    PasswordField(pw, { pw = it }, "Senha de login de @$username")
                }
                ErrorText(error)
            }
        },
        confirmButton = {
            if (username != null) {
                TextButton(enabled = pw.isNotEmpty() && !busy, onClick = {
                    val chars = pw.toCharArray()
                    pw = ""
                    after { try { m.c.accounts.reauthWithPassword(username!!, chars) } finally { chars.fill('\u0000') } }
                }) { Text("Confirmar") }
            }
        },
        dismissButton = {
            Column {
                if (googleLinked && GoogleSignIn.configured) {
                    TextButton(enabled = !busy, onClick = {
                        after {
                            val t = GoogleSignIn.getToken(activity, m.c.api) ?: error("cancelado")
                            m.c.accounts.reauthWithGoogle(t.idToken, t.nonce)
                        }
                    }) { Text("Confirmar com Google") }
                }
                TextButton(enabled = !busy, onClick = { r.pending = null }) { Text("Cancelar") }
            }
        },
    )
}
