package app.anots.core.crypto

import kotlinx.serialization.Serializable
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.bouncycastle.crypto.params.HKDFParameters
import java.nio.CharBuffer

/**
 * Argon2id parameters. They are stored next to every derived secret so they can be raised later
 * without breaking old envelopes.
 */
@Serializable
data class Argon2Params(
    val memoryKiB: Int,
    val iterations: Int,
    val parallelism: Int,
) {
    init {
        require(memoryKiB in MIN_MEMORY_KIB..MAX_MEMORY_KIB) { "argon2 memory out of range" }
        require(iterations in 1..10) { "argon2 iterations out of range" }
        require(parallelism in 1..4) { "argon2 parallelism out of range" }
    }

    companion object {
        const val MIN_MEMORY_KIB = 19 * 1024
        const val MAX_MEMORY_KIB = 256 * 1024

        /**
         * Default for the vault password and protected-space passwords: 64 MiB, t=3, p=1
         * (RFC 9106 "second recommended option" memory with OWASP-compliant cost).
         */
        val VAULT = Argon2Params(memoryKiB = 64 * 1024, iterations = 3, parallelism = 1)

        /** Default for the account login password (client-side hash; see docs/SECURITY.md). */
        val LOGIN = Argon2Params(memoryKiB = 46 * 1024, iterations = 2, parallelism = 1)

        /** Only for unit tests, never used by the app. Below the production minimum on purpose. */
        internal val TEST_ONLY = Argon2Params(memoryKiB = MIN_MEMORY_KIB, iterations = 1, parallelism = 1)
    }
}

object Kdf {
    const val SALT_SIZE = 16

    /** Argon2id(password, salt) -> 32 bytes. The password is encoded as UTF-8 without creating a String. */
    fun argon2id(password: CharArray, salt: ByteArray, params: Argon2Params, outLen: Int = 32): ByteArray {
        require(salt.size >= SALT_SIZE) { "salt too short" }
        val pwBytes = utf8(password)
        try {
            val gen = Argon2BytesGenerator()
            gen.init(
                Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                    .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                    .withSalt(salt)
                    .withMemoryAsKB(params.memoryKiB)
                    .withIterations(params.iterations)
                    .withParallelism(params.parallelism)
                    .build(),
            )
            val out = ByteArray(outLen)
            gen.generateBytes(pwBytes, out)
            return out
        } finally {
            Bytes.wipe(pwBytes)
        }
    }

    /** HKDF-SHA256. */
    fun hkdf(ikm: ByteArray, salt: ByteArray?, info: String, outLen: Int = 32): ByteArray {
        val gen = HKDFBytesGenerator(SHA256Digest())
        gen.init(HKDFParameters(ikm, salt, info.toByteArray(Charsets.UTF_8)))
        val out = ByteArray(outLen)
        gen.generateBytes(out, 0, outLen)
        return out
    }

    private fun utf8(chars: CharArray): ByteArray {
        val bb = Charsets.UTF_8.newEncoder().encode(CharBuffer.wrap(chars))
        val out = ByteArray(bb.remaining())
        bb.get(out)
        if (bb.hasArray()) bb.array().fill(0)
        return out
    }
}
