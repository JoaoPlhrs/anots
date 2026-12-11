package app.anots.core.auth

import app.anots.core.api.ApiClient
import app.anots.core.api.ApiException
import app.anots.core.api.ChangePasswordRequest
import app.anots.core.api.DeviceInfo
import app.anots.core.api.LoginRequest
import app.anots.core.api.ReauthRequest
import app.anots.core.api.SessionResponse
import app.anots.core.api.SetUsernameRequest
import app.anots.core.api.SignupRequest
import app.anots.core.crypto.Argon2Params
import app.anots.core.crypto.Bytes
import app.anots.core.crypto.Kdf

class InvalidInputException(val reason: String) : Exception(reason)

/** Account flows shared by Android and the future desktop app. Passwords never leave the device. */
class AccountService(private val api: ApiClient, private val loginParams: Argon2Params = Argon2Params.LOGIN) {

    private fun checkNew(username: String, password: CharArray): String {
        val u = Username.validate(username) ?: throw InvalidInputException("invalid_username")
        PasswordPolicy.check(password)?.let { throw InvalidInputException(it.name.lowercase()) }
        return u
    }

    suspend fun signup(username: String, password: CharArray, device: DeviceInfo): SessionResponse {
        val u = checkNew(username, password)
        val salt = Bytes.random(Kdf.SALT_SIZE)
        val authKey = LoginKey.derive(password, salt, loginParams)
        try {
            return api.signup(SignupRequest(u, Bytes.b64(salt), loginParams, Bytes.b64(authKey), device))
        } finally {
            Bytes.wipe(authKey)
        }
    }

    suspend fun login(username: String, password: CharArray, device: DeviceInfo): SessionResponse {
        val u = Username.normalize(username)
        val authKey = authKeyFor(u, password)
        try {
            return api.login(LoginRequest(u, Bytes.b64(authKey), device))
        } finally {
            Bytes.wipe(authKey)
        }
    }

    private suspend fun authKeyFor(normalizedUsername: String, password: CharArray): ByteArray {
        val pre = api.prelogin(normalizedUsername)
        return LoginKey.derive(password, Bytes.unb64(pre.salt), pre.params)
    }

    /** Confirms the password again before sensitive operations (server requires it every 15 min). */
    suspend fun reauthWithPassword(username: String, password: CharArray) {
        val authKey = authKeyFor(Username.normalize(username), password)
        try {
            api.reauth(ReauthRequest(authKey = Bytes.b64(authKey)))
        } finally {
            Bytes.wipe(authKey)
        }
    }

    suspend fun reauthWithGoogle(idToken: String, nonce: String) {
        api.reauth(ReauthRequest(idToken = idToken, nonce = nonce))
    }

    /** Adds username + password to the signed-in account (e.g. one created with Google). */
    suspend fun setUsername(username: String, password: CharArray) {
        val u = checkNew(username, password)
        val salt = Bytes.random(Kdf.SALT_SIZE)
        val authKey = LoginKey.derive(password, salt, loginParams)
        try {
            api.setUsername(SetUsernameRequest(u, Bytes.b64(salt), loginParams, Bytes.b64(authKey)))
        } finally {
            Bytes.wipe(authKey)
        }
    }

    suspend fun changeLoginPassword(newPassword: CharArray) {
        PasswordPolicy.check(newPassword)?.let { throw InvalidInputException(it.name.lowercase()) }
        val salt = Bytes.random(Kdf.SALT_SIZE)
        val authKey = LoginKey.derive(newPassword, salt, loginParams)
        try {
            api.changePassword(ChangePasswordRequest(Bytes.b64(salt), loginParams, Bytes.b64(authKey)))
        } finally {
            Bytes.wipe(authKey)
        }
    }

    companion object {
        /** Maps backend error codes to Portuguese messages suitable for the UI. */
        fun message(e: Throwable): String = when (e) {
            is InvalidInputException -> when (e.reason) {
                "invalid_username" -> "Nome de usuário inválido. ${Username.RULES}"
                "too_short" -> "A senha precisa ter pelo menos ${PasswordPolicy.MIN_LENGTH} caracteres."
                "too_simple" -> "A senha é simples demais. Use uma frase com caracteres variados."
                "too_long" -> "A senha é longa demais."
                else -> "Dados inválidos."
            }
            is ApiException -> when (e.code) {
                "invalid_credentials" -> "Usuário ou senha incorretos."
                "too_many_attempts" -> "Muitas tentativas. Tente novamente em ${((e.retryAfterSeconds ?: 900) + 59) / 60} min."
                "username_taken" -> "Este nome de usuário já está em uso."
                "invalid_username" -> "Nome de usuário inválido. ${Username.RULES}"
                "google_already_linked" -> "Esta Conta Google já está vinculada a outra conta."
                "last_login_method" -> "Mantenha pelo menos uma forma de login."
                "reauth_required" -> "Confirme sua identidade para continuar."
                "device_revoked" -> "Este dispositivo foi desconectado da conta."
                "quota_exceeded" -> "Cota de armazenamento atingida. Seus dados continuam neste aparelho."
                "service_quota" -> "O limite gratuito do serviço foi atingido. Tente novamente mais tarde; nada foi perdido."
                "google_not_configured" -> "Login com Google ainda não foi configurado no servidor."
                else -> e.message ?: "Erro do servidor (${e.status})."
            }
            is app.anots.core.api.NetworkException -> "Sem conexão. Suas alterações ficam salvas neste aparelho."
            else -> "Erro inesperado."
        }
    }
}
