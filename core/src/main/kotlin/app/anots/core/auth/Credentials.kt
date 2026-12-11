package app.anots.core.auth

import app.anots.core.crypto.Argon2Params
import app.anots.core.crypto.Bytes
import app.anots.core.crypto.Kdf
import java.text.Normalizer

/**
 * Username rules (shared with the backend, see backend/src/validation.ts):
 * - NFKC normalisation, then lower case (Locale.ROOT);
 * - 3 to 32 characters from [a-z0-9._-];
 * - must start and end with a letter or digit; no two separators in a row.
 */
object Username {
    private val PATTERN = Regex("^[a-z0-9](?:[a-z0-9]|[._-](?=[a-z0-9])){2,31}$")

    fun normalize(input: String): String = Normalizer.normalize(input.trim(), Normalizer.Form.NFKC).lowercase(java.util.Locale.ROOT)

    /** Returns the normalised username or null when it does not follow the rules. */
    fun validate(input: String): String? = normalize(input).takeIf { PATTERN.matches(it) }

    const val RULES = "3 a 32 caracteres: letras minúsculas, números, ponto, hífen ou sublinhado. Deve começar e terminar com letra ou número."
}

enum class PasswordProblem { TOO_SHORT, TOO_LONG, TOO_SIMPLE }

object PasswordPolicy {
    const val MIN_LENGTH = 10
    const val MAX_LENGTH = 256

    fun check(password: CharArray): PasswordProblem? {
        if (password.size < MIN_LENGTH) return PasswordProblem.TOO_SHORT
        if (password.size > MAX_LENGTH) return PasswordProblem.TOO_LONG
        val distinct = password.toSet().size
        if (distinct < 5) return PasswordProblem.TOO_SIMPLE
        return null
    }
}

/**
 * The login password is stretched on the device with Argon2id; only the resulting 32-byte
 * "auth key" is sent to the server, which stores HMAC-SHA256(pepper, authKey).
 * This keeps the Argon2id cost on the client (Workers Free has a 10 ms CPU limit) while an
 * attacker with a database dump still pays one Argon2id evaluation per guess and also needs the pepper.
 */
object LoginKey {
    fun derive(password: CharArray, salt: ByteArray, params: Argon2Params): ByteArray {
        // Domain separation: the same password typed as vault password yields a different key
        // because the salts differ and the input is prefixed.
        val prefixed = "anots-login:".toCharArray() + password
        try {
            return Kdf.argon2id(prefixed, salt, params)
        } finally {
            Bytes.wipe(prefixed)
        }
    }
}
