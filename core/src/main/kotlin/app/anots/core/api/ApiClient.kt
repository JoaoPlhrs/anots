package app.anots.core.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InputStream

/** Error returned by the backend (HTTP status + stable error code). */
class ApiException(val status: Int, val code: String, message: String?, val retryAfterSeconds: Long? = null) :
    Exception(message ?: code) {
    val isAuth get() = status == 401
    val isConflict get() = status == 409
    val isQuota get() = code == "quota_exceeded" || code == "service_quota"
    val isRateLimited get() = status == 429
    val needsReauth get() = code == "reauth_required"
}

/** Network failure (no connection, timeout). The caller should keep data locally and retry later. */
class NetworkException(cause: Throwable) : Exception("network unavailable", cause)

interface SessionTokenProvider {
    fun token(): String?
    /** Called when the server says the session is no longer valid (revoked/expired). */
    fun onSessionInvalid()
}

/**
 * HTTP client for the backend. Only ciphertext and opaque identifiers are ever sent:
 * callers pass already-encrypted payloads. Nothing here logs bodies.
 */
class ApiClient(
    baseUrl: String,
    private val tokens: SessionTokenProvider,
    private val http: OkHttpClient = OkHttpClient(),
) {
    private val base: HttpUrl = baseUrl.trimEnd('/').toHttpUrl()
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
    private val jsonType = "application/json".toMediaType()

    // --- auth ---
    suspend fun prelogin(username: String): PreloginResponse = post("v1/auth/prelogin", PreloginRequest(username), auth = false)
    suspend fun signup(req: SignupRequest): SessionResponse = post("v1/auth/signup", req, auth = false)
    suspend fun login(req: LoginRequest): SessionResponse = post("v1/auth/login", req, auth = false)
    suspend fun googleNonce(): NonceResponse = post("v1/auth/google/nonce", Unit, auth = false)
    suspend fun googleLogin(req: GoogleLoginRequest): SessionResponse = post("v1/auth/google", req, auth = false)
    suspend fun googleSignup(req: GoogleSignupRequest): SessionResponse = post("v1/auth/google/signup", req, auth = false)
    suspend fun logout() { post<Unit, Map<String, Boolean>>("v1/auth/logout", Unit) }

    // --- account ---
    suspend fun account(): AccountResponse = get("v1/account")
    suspend fun reauth(req: ReauthRequest): AccountResponse = post("v1/account/reauth", req)
    suspend fun setUsername(req: SetUsernameRequest): AccountResponse = post("v1/account/username", req)
    suspend fun removeUsername(): AccountResponse = delete("v1/account/username")
    suspend fun changePassword(req: ChangePasswordRequest): AccountResponse = post("v1/account/password", req)
    suspend fun linkGoogle(req: LinkGoogleRequest): AccountResponse = post("v1/account/google", req)
    suspend fun unlinkGoogle(): AccountResponse = delete("v1/account/google")
    suspend fun deleteAccount() { delete<Map<String, Boolean>>("v1/account") }

    // --- devices ---
    suspend fun devices(): DevicesResponse = get("v1/devices")
    suspend fun renameDevice(id: String, name: String): DeviceDto = patch("v1/devices/$id", RenameDeviceRequest(name))
    suspend fun revokeDevice(id: String): DeviceDto = post("v1/devices/$id/revoke", Unit)

    // --- vault ---
    /** Returns null when the account has no vault yet. */
    suspend fun vault(): VaultResponse? = try {
        get("v1/vault")
    } catch (e: ApiException) {
        if (e.status == 404) null else throw e
    }

    suspend fun putVault(req: PutVaultRequest): PutVaultResponse = put("v1/vault", req)

    // --- sync ---
    suspend fun changes(since: Long, limit: Int = 500): ChangesResponse =
        get("v1/sync/changes", mapOf("since" to since.toString(), "limit" to limit.toString()))

    suspend fun push(req: PushRequest): PushResponse = post("v1/sync/push", req)

    // --- attachments ---
    suspend fun usage(): UsageResponse = get("v1/usage")

    suspend fun uploadAttachment(id: String, encrypted: ByteArray) {
        val body = encrypted.toRequestBody("application/octet-stream".toMediaType())
        execute<Map<String, Boolean>>(request("v1/attachments/$id").put(body), true)
    }

    /** Returns the encrypted bytes, or null if the server no longer has the attachment. */
    suspend fun downloadAttachment(id: String): ByteArray? = withContext(Dispatchers.IO) {
        val resp = call(request("v1/attachments/$id").get(), true)
        resp.use {
            if (it.code == 404) return@withContext null
            if (!it.isSuccessful) throw toApiException(it)
            it.body.bytes()
        }
    }

    suspend fun deleteAttachment(id: String) { delete<Map<String, Boolean>>("v1/attachments/$id") }

    // --- plumbing ---
    private fun request(path: String, query: Map<String, String> = emptyMap()): Request.Builder {
        val url = base.newBuilder().addPathSegments(path).apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        return Request.Builder().url(url)
    }

    private suspend inline fun <reified T> get(path: String, query: Map<String, String> = emptyMap()): T =
        execute(request(path, query).get(), true)

    private suspend inline fun <reified B, reified T> post(path: String, body: B, auth: Boolean = true): T =
        execute(request(path).post(encode(body)), auth)

    private suspend inline fun <reified B, reified T> put(path: String, body: B): T = execute(request(path).put(encode(body)), true)

    private suspend inline fun <reified B, reified T> patch(path: String, body: B): T = execute(request(path).patch(encode(body)), true)

    private suspend inline fun <reified T> delete(path: String): T = execute(request(path).delete(), true)

    private inline fun <reified B> encode(body: B): RequestBody =
        (if (body is Unit) "{}" else json.encodeToString(body)).toRequestBody(jsonType)

    private suspend inline fun <reified T> execute(builder: Request.Builder, auth: Boolean): T = withContext(Dispatchers.IO) {
        call(builder, auth).use { resp ->
            if (!resp.isSuccessful) throw toApiException(resp)
            json.decodeFromString<T>(resp.body.string())
        }
    }

    private fun call(builder: Request.Builder, auth: Boolean): Response {
        if (auth) {
            val t = tokens.token() ?: throw ApiException(401, "no_session", "not signed in")
            builder.header("Authorization", "Bearer $t")
        }
        val resp = try {
            http.newCall(builder.build()).execute()
        } catch (e: IOException) {
            throw NetworkException(e)
        }
        if (resp.code == 401 && auth) tokens.onSessionInvalid()
        return resp
    }

    private fun toApiException(resp: Response): ApiException {
        val text = runCatching { resp.body.string() }.getOrDefault("")
        val err = runCatching { json.decodeFromString<ErrorResponse>(text) }.getOrNull()
        val retry = err?.retryAfter ?: resp.header("Retry-After")?.toLongOrNull()
        return ApiException(resp.code, err?.error ?: "http_${resp.code}", err?.message, retry)
    }
}

fun InputStream.readAllBytesCompat(): ByteArray = readBytes()
