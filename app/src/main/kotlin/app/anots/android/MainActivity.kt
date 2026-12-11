package app.anots.android

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import app.anots.android.session.AppState
import app.anots.android.session.UiPrefs
import app.anots.android.ui.auth.AuthFlow
import app.anots.android.ui.main.MainScaffold
import app.anots.android.ui.theme.AnotsTheme
import app.anots.android.ui.theme.AppBackground
import app.anots.android.ui.vault.RecoveryKeyScreen
import app.anots.android.ui.vault.UnlockScreen
import app.anots.android.ui.vault.VaultSetupScreen
import kotlinx.coroutines.launch

/** Single activity. FragmentActivity is required by BiometricPrompt. */
class MainActivity : FragmentActivity() {
    private val c get() = (application as AnotsApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        // Secure by default until preferences are read: no screenshots, no preview in recents.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val ui by c.prefs.ui.collectAsState(initial = UiPrefs())
            LaunchedEffect(ui.secureScreen) { applySecure(ui.secureScreen) }
            AnotsTheme(ui.theme, ui.accent) { Root(c) }
        }
    }

    private fun applySecure(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!on)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        c.session.touch()
    }
}

@Composable
private fun Root(c: AppContainer) {
    val state by c.session.state.collectAsState()
    val recovery by c.session.pendingRecovery.collectAsState()
    val invalid by c.session.sessionInvalid.collectAsState()
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        if (invalid && state !is AppState.SignedOut && state !is AppState.Loading) {
            Box(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp).background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(12.dp)).padding(12.dp)) {
                Column {
                    Text("Este aparelho foi desconectado da conta ou a sessão expirou. Suas notas continuam aqui, cifradas, mas não sincronizam.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                    TextButton(onClick = { scope.launch { c.session.logout(wipeLocal = false) } }) { Text("Entrar novamente") }
                }
            }
        }
        Box(Modifier.weight(1f)) {
            val rk = recovery
            when (val s = state) {
                AppState.Loading -> AppBackground { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                AppState.SignedOut -> AuthFlow(c)
                AppState.NeedsVault -> VaultSetupScreen(c)
                AppState.Locked -> UnlockScreen(c)
                is AppState.Unlocked -> if (rk != null) RecoveryKeyScreen(rk) { c.session.pendingRecovery.value = null } else MainScaffold(c, s.library)
            }
        }
    }
}
