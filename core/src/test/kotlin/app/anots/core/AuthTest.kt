package app.anots.core

import app.anots.core.auth.LoginKey
import app.anots.core.auth.PasswordPolicy
import app.anots.core.auth.PasswordProblem
import app.anots.core.auth.Username
import app.anots.core.crypto.Argon2Params
import app.anots.core.crypto.Kdf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class AuthTest {
    @Test
    fun usernameNormalisation() {
        assertEquals("joao.silva", Username.validate("  João.Silva ".replace("ã", "a")))
        assertEquals("maria_01", Username.validate("MARIA_01"))
        assertEquals("abc", Username.validate("ＡＢＣ")) // full-width -> NFKC
        assertNull(Username.validate("ab"))
        assertNull(Username.validate("a".repeat(33)))
        assertNull(Username.validate(".abc"))
        assertNull(Username.validate("abc."))
        assertNull(Username.validate("a..b"))
        assertNull(Username.validate("joão"))
        assertNull(Username.validate("a b c"))
        assertNull(Username.validate("admin@x"))
    }

    @Test
    fun passwordPolicy() {
        assertEquals(PasswordProblem.TOO_SHORT, PasswordPolicy.check("short".toCharArray()))
        assertEquals(PasswordProblem.TOO_SIMPLE, PasswordPolicy.check("aaaaaaaaaaaa".toCharArray()))
        assertNull(PasswordPolicy.check("uma frase longa".toCharArray()))
    }

    @Test
    fun loginKeyIsDomainSeparatedFromVaultKey() {
        val salt = ByteArray(16) { 7 }
        val p = Argon2Params.TEST_ONLY
        val login = LoginKey.derive("same password".toCharArray(), salt, p)
        val vault = Kdf.argon2id("same password".toCharArray(), salt, p)
        assertFalse(login.contentEquals(vault))
    }
}
