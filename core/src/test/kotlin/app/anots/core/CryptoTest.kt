package app.anots.core

import app.anots.core.crypto.Aead
import app.anots.core.crypto.Argon2Params
import app.anots.core.crypto.Bytes
import app.anots.core.crypto.CryptoException
import app.anots.core.crypto.Kdf
import app.anots.core.crypto.RecoveryKey
import app.anots.core.crypto.VaultCrypto
import app.anots.core.crypto.VaultKeys
import app.anots.core.crypto.WrongSecretException
import org.bouncycastle.util.encoders.Hex
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class CryptoTest {
    private val fast = Argon2Params.TEST_ONLY

    @Test
    fun aeadRoundTripAndFreshNonces() {
        val key = Bytes.random(32)
        val a = Aead.encrypt(key, "olá".toByteArray(), "ctx")
        val b = Aead.encrypt(key, "olá".toByteArray(), "ctx")
        assertFalse(a.contentEquals(b), "same plaintext must give different ciphertext (random nonce)")
        assertNotEquals(Bytes.b64(a.copyOfRange(1, 13)), Bytes.b64(b.copyOfRange(1, 13)))
        assertEquals("olá", String(Aead.decrypt(key, a, "ctx")))
    }

    @Test
    fun aeadRejectsWrongAadKeyOrTamper() {
        val key = Bytes.random(32)
        val box = Aead.encrypt(key, "secret".toByteArray(), "anots/v1/note/a")
        assertFailsWith<CryptoException> { Aead.decrypt(key, box, "anots/v1/note/b") }
        assertFailsWith<CryptoException> { Aead.decrypt(Bytes.random(32), box, "anots/v1/note/a") }
        val tampered = box.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        assertFailsWith<CryptoException> { Aead.decrypt(key, tampered, "anots/v1/note/a") }
    }

    @Test
    fun ciphertextDoesNotContainPlaintext() {
        val key = Bytes.random(32)
        val box = Aead.encryptString(key, "Minha senha do banco é 1234", "x")
        assertFalse(String(Bytes.unb64(box), Charsets.ISO_8859_1).contains("senha"))
    }

    @Test
    fun argon2idMatchesRfc9106StyleVector() {
                val out = Kdf.argon2id("password".toCharArray(), "somesalt12345678".toByteArray(), Argon2Params(19456, 2, 1))
        assertEquals(32, out.size)
        // Determinism check (same inputs -> same output), different salt -> different output.
        assertContentEquals(out, Kdf.argon2id("password".toCharArray(), "somesalt12345678".toByteArray(), Argon2Params(19456, 2, 1)))
        assertFalse(out.contentEquals(Kdf.argon2id("password".toCharArray(), "othersalt1234567".toByteArray(), Argon2Params(19456, 2, 1))))
        // Value produced by the reference C implementation (argon2-cffi hash_secret_raw).
        assertEquals("0c4c0b6db219194b6006e078818a24eabea136f7af619a31930310e7f2d749a5", Hex.toHexString(out))
    }

    @Test
    fun recoveryKeyFormatAndParse() {
        val raw = RecoveryKey.generate()
        val text = RecoveryKey.format(raw)
        assertContentEquals(raw, RecoveryKey.parse(text))
        assertContentEquals(raw, RecoveryKey.parse(text.lowercase().replace("-", " ")))
        // A typo is detected by the checksum.
        val typo = text.replaceFirst(text[0], if (text[0] == 'A') 'B' else 'A')
        assertNull(RecoveryKey.parse(typo))
        assertNull(RecoveryKey.parse("abc"))
    }

    @Test
    fun vaultUnlockWithPasswordAndRecovery() {
        val nv = VaultCrypto.create("correct horse battery".toCharArray(), fast)
        assertContentEquals(nv.vmk, VaultCrypto.unlockWithPassword(nv.envelope, "correct horse battery".toCharArray()))
        assertContentEquals(nv.vmk, VaultCrypto.unlockWithRecovery(nv.envelope, nv.recoveryKey))
        assertFailsWith<WrongSecretException> { VaultCrypto.unlockWithPassword(nv.envelope, "wrong password!".toCharArray()) }
        assertFailsWith<WrongSecretException> { VaultCrypto.unlockWithRecovery(nv.envelope, RecoveryKey.generate()) }
    }

    @Test
    fun changePasswordKeepsVmkAndInvalidatesOldPassword() {
        val nv = VaultCrypto.create("first password 1".toCharArray(), fast)
        val env2 = VaultCrypto.changePassword(nv.envelope, nv.vmk, "second password 2".toCharArray(), fast)
        assertContentEquals(nv.vmk, VaultCrypto.unlockWithPassword(env2, "second password 2".toCharArray()))
        assertFailsWith<WrongSecretException> { VaultCrypto.unlockWithPassword(env2, "first password 1".toCharArray()) }
        // Recovery key still works after a password change.
        assertContentEquals(nv.vmk, VaultCrypto.unlockWithRecovery(env2, nv.recoveryKey))
        val (env3, newRk) = VaultCrypto.regenerateRecovery(env2, nv.vmk)
        assertContentEquals(nv.vmk, VaultCrypto.unlockWithRecovery(env3, newRk))
        assertFailsWith<WrongSecretException> { VaultCrypto.unlockWithRecovery(env3, nv.recoveryKey) }
    }

    @Test
    fun protectedSpaceNeedsVmkAndPassword() {
        val vmk1 = Bytes.random(32)
        val vmk2 = Bytes.random(32)
        val salt = Bytes.random(16)
        val sk = Bytes.random(32)
        VaultKeys(vmk1).use { k1 ->
            val kek = k1.protectedSpaceKek("s1", "space pass".toCharArray(), salt, fast)
            val wrapped = k1.wrapProtectedSpaceKey("s1", kek, sk)
            assertContentEquals(sk, k1.unwrapProtectedSpaceKey("s1", kek, wrapped))
            val wrongPw = k1.protectedSpaceKek("s1", "other pass".toCharArray(), salt, fast)
            assertFailsWith<WrongSecretException> { k1.unwrapProtectedSpaceKey("s1", wrongPw, wrapped) }
            VaultKeys(vmk2).use { k2 ->
                val otherVault = k2.protectedSpaceKek("s1", "space pass".toCharArray(), salt, fast)
                assertFailsWith<WrongSecretException> { k2.unwrapProtectedSpaceKey("s1", otherVault, wrapped) }
            }
        }
    }

    @Test
    fun argon2ProductionParamsTiming() {
        val t0 = System.nanoTime()
        Kdf.argon2id("benchmark password".toCharArray(), Bytes.random(16), Argon2Params.VAULT)
        val ms = (System.nanoTime() - t0) / 1_000_000
        println("Argon2id VAULT params (64 MiB, t=3, p=1) on this JVM: $ms ms")
    }
}
