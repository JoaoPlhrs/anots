package app.anots.core.vault

import app.anots.core.api.ApiClient
import app.anots.core.api.PutVaultRequest
import app.anots.core.crypto.Argon2Params
import app.anots.core.crypto.NewVault
import app.anots.core.crypto.RecoveryKey
import app.anots.core.crypto.VaultCrypto
import app.anots.core.crypto.VaultEnvelope
import app.anots.core.crypto.WrongSecretException
import kotlinx.serialization.json.Json

/** Vault set-up and unlock against the server-stored envelope. */
class VaultService(private val api: ApiClient, private val params: Argon2Params = Argon2Params.VAULT) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun hasVault(): Boolean = api.vault() != null

    suspend fun fetchEnvelope(): Pair<Long, VaultEnvelope>? =
        api.vault()?.let { it.version to json.decodeFromString(VaultEnvelope.serializer(), it.envelope) }

    /** Creates the vault. The caller must show [NewVault.recoveryKey] once and then wipe it. */
    suspend fun create(password: CharArray): NewVault {
        val nv = VaultCrypto.create(password, params)
        api.putVault(PutVaultRequest(0, json.encodeToString(VaultEnvelope.serializer(), nv.envelope)))
        return nv
    }

    /** Returns the VMK; throws [WrongSecretException]. */
    suspend fun unlock(password: CharArray, cached: VaultEnvelope? = null): ByteArray {
        val env = cached ?: fetchEnvelope()?.second ?: error("no vault")
        return VaultCrypto.unlockWithPassword(env, password)
    }

    suspend fun unlockWithRecovery(recoveryText: String, cached: VaultEnvelope? = null): ByteArray {
        val raw = RecoveryKey.parse(recoveryText) ?: throw WrongSecretException()
        val env = cached ?: fetchEnvelope()?.second ?: error("no vault")
        return VaultCrypto.unlockWithRecovery(env, raw)
    }

    /** Re-wraps the VMK with a new password; no note is re-encrypted. */
    suspend fun changePassword(vmk: ByteArray, newPassword: CharArray): VaultEnvelope {
        val (version, env) = fetchEnvelope() ?: error("no vault")
        val updated = VaultCrypto.changePassword(env, vmk, newPassword, params)
        api.putVault(PutVaultRequest(version, json.encodeToString(VaultEnvelope.serializer(), updated)))
        return updated
    }

    /** Replaces the recovery key; returns the new raw key to show once. */
    suspend fun regenerateRecovery(vmk: ByteArray): ByteArray {
        val (version, env) = fetchEnvelope() ?: error("no vault")
        val (updated, rk) = VaultCrypto.regenerateRecovery(env, vmk)
        api.putVault(PutVaultRequest(version, json.encodeToString(VaultEnvelope.serializer(), updated)))
        return rk
    }

    fun encode(env: VaultEnvelope) = json.encodeToString(VaultEnvelope.serializer(), env)
    fun decode(text: String) = json.decodeFromString(VaultEnvelope.serializer(), text)
}
