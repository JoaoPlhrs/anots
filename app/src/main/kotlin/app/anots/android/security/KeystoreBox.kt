package app.anots.android.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import app.anots.core.crypto.Bytes
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM keys that never leave the Android Keystore (hardware-backed when available).
 *
 * - [DEVICE_KEY] protects local secrets that must be readable without user presence (session token).
 * - [BIOMETRIC_KEY] requires a fresh biometric authentication for every use and is invalidated when
 *   a new fingerprint/face is enrolled. It wraps the VMK / protected-space keys for biometric unlock,
 *   which is only a local convenience: the server-side vault still depends on the vault password.
 */
object KeystoreBox {
    private const val PROVIDER = "AndroidKeyStore"
    const val DEVICE_KEY = "anots.device.v1"
    const val BIOMETRIC_KEY = "anots.biometric.v1"

    private fun keyStore() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun key(alias: String, biometric: Boolean): SecretKey {
        (keyStore().getKey(alias, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .apply {
                if (biometric) {
                    setUserAuthenticationRequired(true)
                    if (android.os.Build.VERSION.SDK_INT >= 30) {
                        setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                    } else {
                        @Suppress("DEPRECATION")
                        setUserAuthenticationValidityDurationSeconds(-1)
                    }
                    setInvalidatedByBiometricEnrollment(true)
                }
            }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply { init(spec) }.generateKey()
    }

    /** Encrypts with the device key. Output: iv(12) || ciphertext, base64url. */
    fun seal(plain: ByteArray): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(DEVICE_KEY, false))
        return Bytes.b64(c.iv + c.doFinal(plain))
    }

    fun open(sealed: String): ByteArray {
        val box = Bytes.unb64(sealed)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(DEVICE_KEY, false), GCMParameterSpec(128, box, 0, 12))
        return c.doFinal(box, 12, box.size - 12)
    }

    /** Cipher to be unlocked by BiometricPrompt for encryption. */
    fun biometricEncryptCipher(): Cipher = try {
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(BIOMETRIC_KEY, true)) }
    } catch (e: KeyPermanentlyInvalidatedException) {
        deleteBiometricKey()
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(BIOMETRIC_KEY, true)) }
    }

    /** Cipher for decryption; throws KeyPermanentlyInvalidatedException after new biometric enrollment. */
    fun biometricDecryptCipher(iv: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(BIOMETRIC_KEY, true), GCMParameterSpec(128, iv)) }

    fun deleteBiometricKey() {
        runCatching { keyStore().deleteEntry(BIOMETRIC_KEY) }
    }

    fun deleteAll() {
        runCatching { keyStore().deleteEntry(DEVICE_KEY) }
        deleteBiometricKey()
    }
}
