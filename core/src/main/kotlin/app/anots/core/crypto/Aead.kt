package app.anots.core.crypto

import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class CryptoException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * AES-256-GCM authenticated encryption.
 *
 * Wire format (version 1): `0x01 || nonce(12) || ciphertext || tag(16)`.
 *
 * Nonces are 96 random bits from SecureRandom. With random nonces the NIST bound is 2^32 messages
 * per key, which is far above what a personal notes vault produces per key (each note save is one
 * message; keys are per space / per attachment). Every call uses a fresh nonce: nonces are never reused.
 *
 * Associated data binds a ciphertext to its context (record kind + id), so a server cannot move a
 * ciphertext from one record to another without the client detecting it.
 */
object Aead {
    const val KEY_SIZE = 32
    private const val VERSION: Byte = 0x01
    private const val NONCE_SIZE = 12
    private const val TAG_BITS = 128
    const val OVERHEAD = 1 + NONCE_SIZE + TAG_BITS / 8

    fun encrypt(key: ByteArray, plaintext: ByteArray, aad: String): ByteArray {
        require(key.size == KEY_SIZE) { "key must be 32 bytes" }
        val nonce = Bytes.random(NONCE_SIZE)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val ct = cipher.doFinal(plaintext)
        val out = ByteArray(1 + NONCE_SIZE + ct.size)
        out[0] = VERSION
        System.arraycopy(nonce, 0, out, 1, NONCE_SIZE)
        System.arraycopy(ct, 0, out, 1 + NONCE_SIZE, ct.size)
        return out
    }

    fun decrypt(key: ByteArray, box: ByteArray, aad: String): ByteArray {
        require(key.size == KEY_SIZE) { "key must be 32 bytes" }
        if (box.size < OVERHEAD || box[0] != VERSION) throw CryptoException("unsupported ciphertext")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, box, 1, NONCE_SIZE))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        return try {
            cipher.doFinal(box, 1 + NONCE_SIZE, box.size - 1 - NONCE_SIZE)
        } catch (e: AEADBadTagException) {
            throw CryptoException("authentication failed", e)
        }
    }

    fun encryptString(key: ByteArray, plaintext: String, aad: String): String =
        Bytes.b64(encrypt(key, plaintext.toByteArray(Charsets.UTF_8), aad))

    fun decryptString(key: ByteArray, box: String, aad: String): String =
        String(decrypt(key, Bytes.unb64(box), aad), Charsets.UTF_8)
}
