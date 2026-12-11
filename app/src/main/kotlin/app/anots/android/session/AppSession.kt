package app.anots.android.session

import androidx.fragment.app.FragmentActivity
import app.anots.android.AppContainer
import app.anots.android.data.MetaEntity
import app.anots.android.security.Biometrics
import app.anots.android.security.KeystoreBox
import app.anots.core.api.ApiException
import app.anots.core.api.GoogleLoginRequest
import app.anots.core.api.GoogleSignupRequest
import app.anots.core.api.SessionResponse
import app.anots.core.crypto.Bytes
import app.anots.core.crypto.NewVault
import app.anots.core.crypto.RecoveryKey
import app.anots.core.crypto.VaultCrypto
import app.anots.core.crypto.VaultEnvelope
import app.anots.core.crypto.VaultKeys
import app.anots.core.crypto.WrongSecretException
import app.anots.core.vault.ConflictResolver
import app.anots.core.vault.Library
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface AppState {
    data object Loading : AppState
    data object SignedOut : AppState
    /** Signed in, but this account has no vault yet. */
    data object NeedsVault : AppState
    data object Locked : AppState
    data class Unlocked(val library: Library) : AppState
}

/** Result of a Google sign-in attempt. */
sealed interface GoogleResult {
    data object SignedIn : GoogleResult
    data class NeedsSignup(val ticket: String) : GoogleResult
}

class LocalDataOfOtherAccountException : Exception("local data belongs to another account")

/**
 * Owns the session token, the vault lock state and the in-memory keys.
 * Signing in identifies the account and allows syncing ciphertext; it never unlocks the vault.
 */
class AppSession(private val c: AppContainer) {
    private val _state = MutableStateFlow<AppState>(AppState.Loading)
    val state: StateFlow<AppState> = _state.asStateFlow()

    /** True when the server rejected our session (revoked device / expired). Local data is kept. */
    private val _sessionInvalid = MutableStateFlow(false)
    val sessionInvalid: StateFlow<Boolean> = _sessionInvalid.asStateFlow()

    /** Bumped when protected spaces are locked/unlocked so decrypted views refresh. */
    private val _keysVersion = MutableStateFlow(0L)
    val keysVersion: StateFlow<Long> = _keysVersion.asStateFlow()

    /** Recovery key text waiting to be shown once (after vault creation or regeneration). */
    val pendingRecovery = MutableStateFlow<String?>(null)

    @Volatile private var lastInteraction = System.currentTimeMillis()
    @Volatile private var backgroundSince: Long? = null
    private var ticker: Job? = null

    val library: Library? get() = (state.value as? AppState.Unlocked)?.library

    /** Completes once the stored session has been loaded (used by background workers). */
    val ready = kotlinx.coroutines.CompletableDeferred<Unit>()

    fun start() {
        c.scope.launch {
            val p = c.prefs.snapshot()
            val sealed = p[Prefs.K.token]
            c.token = sealed?.let { runCatching { String(KeystoreBox.open(it)) }.getOrNull() }
            _sessionInvalid.value = p[Prefs.K.sessionInvalid] == true
            _state.value = when {
                c.token == null && p[Prefs.K.envelope] == null -> AppState.SignedOut
                p[Prefs.K.envelope] == null -> runCatching { refreshVaultState() }.getOrElse { AppState.SignedOut }
                else -> AppState.Locked
            }
            ready.complete(Unit)
            if (c.token != null) c.sync.schedulePeriodic()
        }
    }

    // ---------------- authentication ----------------

    private suspend fun adoptSession(s: SessionResponse, username: String?) {
        val token = s.token ?: error("missing token")
        val accountId = s.accountId ?: error("missing account")
        val localAccount = c.db.records().meta(META_ACCOUNT)
        if (localAccount != null && localAccount != accountId) {
            // Never mix two accounts' ciphertext in one local database.
            runCatching { c.token = token; c.api.logout() }
            c.token = null
            throw LocalDataOfOtherAccountException()
        }
        c.db.records().setMeta(MetaEntity(META_ACCOUNT, accountId))
        c.token = token
        c.prefs.set(Prefs.K.token, KeystoreBox.seal(token.toByteArray()))
        c.prefs.set(Prefs.K.accountId, accountId)
        c.prefs.set(Prefs.K.deviceId, s.deviceId)
        if (username != null) c.prefs.set(Prefs.K.username, username)
        c.prefs.set(Prefs.K.sessionInvalid, null)
        _sessionInvalid.value = false
        _state.value = refreshVaultState()
        c.sync.schedulePeriodic()
    }

    /** Fetches the vault envelope (if any) and caches it locally for offline unlock. */
    private suspend fun refreshVaultState(): AppState {
        val v = c.vaultService.fetchEnvelope()
        return if (v == null) {
            AppState.NeedsVault
        } else {
            c.prefs.set(Prefs.K.envelope, c.vaultService.encode(v.second))
            if (state.value is AppState.Unlocked) state.value else AppState.Locked
        }
    }

    suspend fun signup(username: String, password: CharArray) {
        val s = c.accounts.signup(username, password, c.deviceInfo())
        adoptSession(s, app.anots.core.auth.Username.normalize(username))
    }

    suspend fun login(username: String, password: CharArray) {
        val s = c.accounts.login(username, password, c.deviceInfo())
        adoptSession(s, app.anots.core.auth.Username.normalize(username))
    }

    suspend fun googleLogin(idToken: String, nonce: String): GoogleResult {
        val s = c.api.googleLogin(GoogleLoginRequest(idToken, nonce, c.deviceInfo()))
        if (s.status == "signup_required") return GoogleResult.NeedsSignup(s.ticket ?: error("missing ticket"))
        adoptSession(s, null)
        return GoogleResult.SignedIn
    }

    suspend fun googleSignup(ticket: String) {
        adoptSession(c.api.googleSignup(GoogleSignupRequest(ticket, c.deviceInfo())), null)
    }

    fun onSessionInvalid() {
        _sessionInvalid.value = true
        c.scope.launch { c.prefs.set(Prefs.K.sessionInvalid, true) }
    }

    /**
     * Ends the session. With [wipeLocal] the encrypted local copy, attachments and Keystore keys are
     * deleted too; otherwise they stay (still encrypted) for a later sign-in to the same account.
     */
    suspend fun logout(wipeLocal: Boolean) {
        runCatching { if (c.token != null && !_sessionInvalid.value) c.api.logout() }
        lockNow()
        c.token = null
        c.sync.cancelAll()
        c.prefs.clearSession()
        KeystoreBox.deleteBiometricKey()
        if (wipeLocal) wipeLocalData()
        _sessionInvalid.value = false
        _state.value = AppState.SignedOut
    }

    suspend fun wipeLocalData() = withContext(Dispatchers.IO) {
        c.db.clearAllTables()
        c.files.wipeAll()
        KeystoreBox.deleteAll()
    }

    // ---------------- vault ----------------

    private fun cachedEnvelope(raw: String?): VaultEnvelope? = raw?.let { runCatching { c.vaultService.decode(it) }.getOrNull() }

    /** Creates the vault. Returns the recovery key text to show once. */
    suspend fun createVault(password: CharArray): String {
        val nv: NewVault = withContext(Dispatchers.Default) { c.vaultService.create(password) }
        c.prefs.set(Prefs.K.envelope, c.vaultService.encode(nv.envelope))
        val text = RecoveryKey.format(nv.recoveryKey)
        Bytes.wipe(nv.recoveryKey)
        pendingRecovery.value = text
        openLibrary(nv.vmk)
        // A first space so the user has somewhere to write right away.
        library?.createSpace { now, p ->
            app.anots.core.model.SpaceMeta(name = "Pessoal", icon = "person", createdAt = now, updatedAt = now, protection = p)
        }
        c.sync.requestSync()
        return text
    }

    /** Unlocks with the vault password; works offline using the cached envelope. */
    suspend fun unlock(password: CharArray) {
        val cached = cachedEnvelope(c.prefs.snapshot()[Prefs.K.envelope])
        val vmk = withContext(Dispatchers.Default) {
            try {
                VaultCrypto.unlockWithPassword(cached ?: error("no envelope"), password)
            } catch (e: WrongSecretException) {
                // The password may have been changed on another device: retry with the server copy.
                val fresh = runCatching { c.vaultService.fetchEnvelope()?.second }.getOrNull() ?: throw e
                if (fresh == cached) throw e
                VaultCrypto.unlockWithPassword(fresh, password).also { c.prefs.set(Prefs.K.envelope, c.vaultService.encode(fresh)) }
            }
        }
        openLibrary(vmk)
    }

    suspend fun unlockWithRecovery(text: String) {
        val cached = cachedEnvelope(c.prefs.snapshot()[Prefs.K.envelope])
        val vmk = withContext(Dispatchers.Default) {
            val fresh = runCatching { c.vaultService.fetchEnvelope()?.second }.getOrNull()
            val env = fresh ?: cached ?: error("no envelope")
            c.vaultService.unlockWithRecovery(text, env)
        }
        openLibrary(vmk)
    }

    suspend fun biometricEnabled(): Boolean = c.prefs.snapshot()[Prefs.K.bioVmk] != null

    /** Wraps the VMK with the biometric Keystore key (requires the vault to be unlocked). */
    suspend fun enableBiometric(activity: FragmentActivity): Boolean {
        val lib = library ?: return false
        val cipher = Biometrics.authenticate(activity, "Ativar biometria", "Confirme para desbloquear o cofre com biometria", KeystoreBox.biometricEncryptCipher()) ?: return false
        val vmk = lib.keys.vmkCopy()
        try {
            val ct = cipher.doFinal(vmk)
            c.prefs.set(Prefs.K.bioVmk, Bytes.b64(ct))
            c.prefs.set(Prefs.K.bioIv, Bytes.b64(cipher.iv))
        } finally {
            Bytes.wipe(vmk)
        }
        return true
    }

    suspend fun disableBiometric() {
        c.prefs.set(Prefs.K.bioVmk, null)
        c.prefs.set(Prefs.K.bioIv, null)
        KeystoreBox.deleteBiometricKey()
    }

    /** Returns false when biometrics were cancelled or the key was invalidated (then password is needed). */
    suspend fun unlockWithBiometric(activity: FragmentActivity): Boolean {
        val p = c.prefs.snapshot()
        val ct = p[Prefs.K.bioVmk] ?: return false
        val iv = p[Prefs.K.bioIv] ?: return false
        val cipher = try {
            KeystoreBox.biometricDecryptCipher(Bytes.unb64(iv))
        } catch (e: Exception) {
            disableBiometric() // key invalidated (new biometric enrolled): fall back to the password
            return false
        }
        val ok = Biometrics.authenticate(activity, "Desbloquear cofre", "Use sua biometria", cipher) ?: return false
        val vmk = runCatching { ok.doFinal(Bytes.unb64(ct)) }.getOrNull() ?: return false
        openLibrary(vmk)
        return true
    }

    // ---------------- protected spaces: biometric convenience ----------------

    private fun spaceBioKey(id: String) = androidx.datastore.preferences.core.stringPreferencesKey("bio_space_$id")

    suspend fun spaceBiometricEnabled(spaceId: String) = c.prefs.snapshot()[spaceBioKey(spaceId)] != null

    /** Stores the (already unlocked) space key wrapped by the biometric Keystore key. */
    suspend fun enableSpaceBiometric(activity: FragmentActivity, spaceId: String): Boolean {
        val lib = library ?: return false
        val key = lib.exportSpaceKey(spaceId) ?: return false
        try {
            val cipher = Biometrics.authenticate(activity, "Biometria para este espaço", "Confirme para usar biometria neste espaço", KeystoreBox.biometricEncryptCipher()) ?: return false
            val ct = cipher.doFinal(key)
            c.prefs.set(spaceBioKey(spaceId), Bytes.b64(cipher.iv) + "." + Bytes.b64(ct))
            return true
        } finally {
            Bytes.wipe(key)
        }
    }

    suspend fun disableSpaceBiometric(spaceId: String) = c.prefs.set(spaceBioKey(spaceId), null)

    suspend fun unlockSpaceWithBiometric(activity: FragmentActivity, spaceId: String): Boolean {
        val lib = library ?: return false
        val stored = c.prefs.snapshot()[spaceBioKey(spaceId)] ?: return false
        val (iv, ct) = stored.split(".").let { it[0] to it[1] }
        val cipher = try {
            KeystoreBox.biometricDecryptCipher(Bytes.unb64(iv))
        } catch (e: Exception) {
            disableSpaceBiometric(spaceId)
            return false
        }
        val ok = Biometrics.authenticate(activity, "Desbloquear espaço", "Use sua biometria", cipher) ?: return false
        val key = runCatching { ok.doFinal(Bytes.unb64(ct)) }.getOrNull() ?: return false
        lib.unlockSpaceWithKey(spaceId, key)
        Bytes.wipe(key)
        bumpKeys()
        return true
    }

    private suspend fun openLibrary(vmk: ByteArray) {
        val lib = Library(c.store, VaultKeys(vmk))
        Bytes.wipe(vmk)
        _state.value = AppState.Unlocked(lib)
        touch()
        startTicker()
        c.scope.launch {
            runCatching { ConflictResolver(c.store, lib, c.defaultDeviceName()).resolve() }
            runCatching {
                val days = c.prefs.ui.first().trashRetentionDays
                val limit = System.currentTimeMillis() - days * 86_400_000L
                val expiring = lib.notes().first.filter { (it.content.trashedAt ?: Long.MAX_VALUE) < limit }.flatMap { n -> n.content.attachments.map { it.id } }
                lib.purgeTrash(days)
                c.attachments.deleteIfOrphaned(lib, expiring)
            }
            c.sync.requestSync()
        }
    }

    suspend fun changeVaultPassword(newPassword: CharArray) {
        val lib = library ?: error("locked")
        val vmk = lib.keys.vmkCopy()
        try {
            val env = withContext(Dispatchers.Default) { c.vaultService.changePassword(vmk, newPassword) }
            c.prefs.set(Prefs.K.envelope, c.vaultService.encode(env))
        } finally {
            Bytes.wipe(vmk)
        }
    }

    /** Checks the vault password against the cached envelope (used to confirm sensitive changes). */
    suspend fun verifyVaultPassword(password: CharArray): Boolean = withContext(Dispatchers.Default) {
        val env = cachedEnvelope(c.prefs.snapshot()[Prefs.K.envelope]) ?: runCatching { c.vaultService.fetchEnvelope()?.second }.getOrNull() ?: return@withContext false
        try {
            Bytes.wipe(VaultCrypto.unlockWithPassword(env, password))
            true
        } catch (e: WrongSecretException) {
            false
        }
    }

    /** Deletes the account on the server (all devices, records and attachments) and wipes this device. */
    suspend fun deleteAccount() {
        c.api.deleteAccount()
        _sessionInvalid.value = true // the token no longer exists: skip the logout call
        logout(wipeLocal = true)
    }

    suspend fun regenerateRecoveryKey(): String {
        val lib = library ?: error("locked")
        val vmk = lib.keys.vmkCopy()
        try {
            val rk = c.vaultService.regenerateRecovery(vmk)
            c.vaultService.fetchEnvelope()?.let { c.prefs.set(Prefs.K.envelope, c.vaultService.encode(it.second)) }
            return RecoveryKey.format(rk).also { Bytes.wipe(rk); pendingRecovery.value = it }
        } finally {
            Bytes.wipe(vmk)
        }
    }

    /** Locks the vault: wipes keys from memory and removes decrypted temporary files. */
    fun lockNow() {
        val lib = library ?: return
        ticker?.cancel()
        _state.value = AppState.Locked
        lib.close()
        c.files.wipeOpened()
        c.attachments.clearMemory()
        c.attachments.wipeCamera()
        bumpKeys()
    }

    fun bumpKeys() = _keysVersion.update { it + 1 }

    // ---------------- auto-lock ----------------

    fun touch() {
        lastInteraction = System.currentTimeMillis()
    }

    fun onBackground() {
        backgroundSince = System.currentTimeMillis()
        c.scope.launch {
            if (c.prefs.ui.first().autoLockSeconds == 0) lockNow()
        }
    }

    fun onForeground() {
        val since = backgroundSince
        backgroundSince = null
        c.scope.launch {
            val timeout = c.prefs.ui.first().autoLockSeconds
            if (since != null && timeout >= 0 && System.currentTimeMillis() - since > timeout * 1000L) lockNow()
            if (c.token != null) c.sync.requestSync()
        }
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = c.scope.launch {
            while (isActive) {
                delay(15_000)
                val lib = library ?: break
                val timeout = c.prefs.ui.first().autoLockSeconds
                if (timeout > 0 && System.currentTimeMillis() - lastInteraction > timeout * 1000L) {
                    lockNow()
                    break
                }
                if (lib.lockExpiredSpaces()) bumpKeys()
            }
        }
    }

    /** Maps server errors that mean "your session is gone". */
    fun isSessionError(e: Throwable) = e is ApiException && e.status == 401

    companion object {
        const val META_ACCOUNT = "account_id"
    }
}
