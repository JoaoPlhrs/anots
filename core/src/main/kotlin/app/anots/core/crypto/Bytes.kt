package app.anots.core.crypto

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Small helpers around byte arrays. Never log the output of these helpers for key material. */
object Bytes {
    private val random: SecureRandom by lazy { SecureRandom() }

    fun random(size: Int): ByteArray = ByteArray(size).also { random.nextBytes(it) }

    fun b64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun unb64(text: String): ByteArray = Base64.getUrlDecoder().decode(text)

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    /** Best-effort wipe. The JVM may have copied the array elsewhere; this only reduces exposure. */
    fun wipe(vararg arrays: ByteArray?) {
        for (a in arrays) a?.fill(0)
    }

    fun wipe(chars: CharArray?) {
        chars?.fill('\u0000')
    }
}
