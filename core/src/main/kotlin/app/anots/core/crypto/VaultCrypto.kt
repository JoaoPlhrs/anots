package app.anots.core.crypto

import kotlinx.serialization.Serializable

/**
 * Server-stored vault envelope. Contains only ciphertext and public KDF parameters.
 * The Vault Master Key (VMK) is wrapped twice: by a key derived from the vault password (Argon2id)
 * and by a key derived from the recovery key (HKDF).
 */
@Serializable
data class VaultEnvelope(
    val v: Int = 1,
    val passwordSalt: String,
    val passwordParams: Argon2Params,
    val vmkByPassword: String,
    val recoverySalt: String,
    val vmkByRecovery: String,
)

class WrongSecretException : Exception("wrong password or recovery key")

/** Result of creating a vault. [recoveryKey] must be shown to the user once and then wiped. */
class NewVault(val envelope: VaultEnvelope, val vmk: ByteArray, val recoveryKey: ByteArray)

object VaultCrypto {
    private const val AAD_PW = "anots/v1/vmk/password"
    private const val AAD_RK = "anots/v1/vmk/recovery"

    fun create(password: CharArray, params: Argon2Params = Argon2Params.VAULT): NewVault {
        val vmk = Bytes.random(Aead.KEY_SIZE)
        val recovery = RecoveryKey.generate()
        val envelope = wrap(vmk, password, params, recovery)
        return NewVault(envelope, vmk, recovery)
    }

    fun unlockWithPassword(envelope: VaultEnvelope, password: CharArray): ByteArray {
        val kek = Kdf.argon2id(password, Bytes.unb64(envelope.passwordSalt), envelope.passwordParams)
        try {
            return Aead.decrypt(kek, Bytes.unb64(envelope.vmkByPassword), AAD_PW)
        } catch (e: CryptoException) {
            throw WrongSecretException()
        } finally {
            Bytes.wipe(kek)
        }
    }

    fun unlockWithRecovery(envelope: VaultEnvelope, recoveryKey: ByteArray): ByteArray {
        val kek = recoveryKek(recoveryKey, Bytes.unb64(envelope.recoverySalt))
        try {
            return Aead.decrypt(kek, Bytes.unb64(envelope.vmkByRecovery), AAD_RK)
        } catch (e: CryptoException) {
            throw WrongSecretException()
        } finally {
            Bytes.wipe(kek)
        }
    }

    /** Re-wraps the VMK under a new password. Notes are not re-encrypted. */
    fun changePassword(envelope: VaultEnvelope, vmk: ByteArray, newPassword: CharArray, params: Argon2Params = Argon2Params.VAULT): VaultEnvelope {
        val salt = Bytes.random(Kdf.SALT_SIZE)
        val kek = Kdf.argon2id(newPassword, salt, params)
        try {
            return envelope.copy(
                passwordSalt = Bytes.b64(salt),
                passwordParams = params,
                vmkByPassword = Bytes.b64(Aead.encrypt(kek, vmk, AAD_PW)),
            )
        } finally {
            Bytes.wipe(kek)
        }
    }

    /** Replaces the recovery key. The old one stops working once the new envelope is uploaded. */
    fun regenerateRecovery(envelope: VaultEnvelope, vmk: ByteArray): Pair<VaultEnvelope, ByteArray> {
        val recovery = RecoveryKey.generate()
        val salt = Bytes.random(Kdf.SALT_SIZE)
        val kek = recoveryKek(recovery, salt)
        try {
            return envelope.copy(recoverySalt = Bytes.b64(salt), vmkByRecovery = Bytes.b64(Aead.encrypt(kek, vmk, AAD_RK))) to recovery
        } finally {
            Bytes.wipe(kek)
        }
    }

    private fun wrap(vmk: ByteArray, password: CharArray, params: Argon2Params, recovery: ByteArray): VaultEnvelope {
        val pwSalt = Bytes.random(Kdf.SALT_SIZE)
        val rkSalt = Bytes.random(Kdf.SALT_SIZE)
        val pwKek = Kdf.argon2id(password, pwSalt, params)
        val rkKek = recoveryKek(recovery, rkSalt)
        try {
            return VaultEnvelope(
                passwordSalt = Bytes.b64(pwSalt),
                passwordParams = params,
                vmkByPassword = Bytes.b64(Aead.encrypt(pwKek, vmk, AAD_PW)),
                recoverySalt = Bytes.b64(rkSalt),
                vmkByRecovery = Bytes.b64(Aead.encrypt(rkKek, vmk, AAD_RK)),
            )
        } finally {
            Bytes.wipe(pwKek, rkKek)
        }
    }

    private fun recoveryKek(recovery: ByteArray, salt: ByteArray) = Kdf.hkdf(recovery, salt, "anots/v1/recovery-kek")
}

/**
 * Keys derived from an unlocked VMK. The VMK itself never encrypts records directly: each purpose
 * gets an HKDF subkey so a flaw in one usage does not expose the others.
 */
class VaultKeys(vmk: ByteArray) : AutoCloseable {
    private val vmk: ByteArray = vmk.copyOf()

    /** Encrypts space metadata (name, icon, colour, key wraps). */
    val spaceMetaKey: ByteArray = Kdf.hkdf(this.vmk, null, "anots/v1/space-meta")

    /** Wraps per-space content keys of non-protected spaces. */
    private val spaceWrapKey: ByteArray = Kdf.hkdf(this.vmk, null, "anots/v1/space-key-wrap")

    /** Input to protected-space key derivation, combined with the space password. */
    private val protectedSpaceBase: ByteArray = Kdf.hkdf(this.vmk, null, "anots/v1/protected-space")

    /** Encrypts account-wide encrypted settings (e.g. tags catalogue). */
    val settingsKey: ByteArray = Kdf.hkdf(this.vmk, null, "anots/v1/settings")

    fun vmkCopy(): ByteArray = vmk.copyOf()

    fun wrapSpaceKey(spaceId: String, spaceKey: ByteArray): String =
        Bytes.b64(Aead.encrypt(spaceWrapKey, spaceKey, "anots/v1/space-key/$spaceId"))

    fun unwrapSpaceKey(spaceId: String, wrapped: String): ByteArray =
        Aead.decrypt(spaceWrapKey, Bytes.unb64(wrapped), "anots/v1/space-key/$spaceId")

    /**
     * Key for a protected space: needs BOTH the VMK and the space password, so neither a stolen
     * vault password alone nor an offline guess of the space password alone opens the space.
     */
    fun protectedSpaceKek(spaceId: String, password: CharArray, salt: ByteArray, params: Argon2Params): ByteArray {
        val pwKey = Kdf.argon2id(password, salt, params)
        try {
            return Kdf.hkdf(protectedSpaceBase + pwKey, salt, "anots/v1/protected-space-kek/$spaceId")
        } finally {
            Bytes.wipe(pwKey)
        }
    }

    fun wrapProtectedSpaceKey(spaceId: String, kek: ByteArray, spaceKey: ByteArray): String =
        Bytes.b64(Aead.encrypt(kek, spaceKey, "anots/v1/protected-space-key/$spaceId"))

    fun unwrapProtectedSpaceKey(spaceId: String, kek: ByteArray, wrapped: String): ByteArray =
        try {
            Aead.decrypt(kek, Bytes.unb64(wrapped), "anots/v1/protected-space-key/$spaceId")
        } catch (e: CryptoException) {
            throw WrongSecretException()
        }

    override fun close() {
        Bytes.wipe(vmk, spaceMetaKey, spaceWrapKey, protectedSpaceBase, settingsKey)
    }
}
