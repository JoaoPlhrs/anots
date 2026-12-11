package app.anots.core.api

import app.anots.core.crypto.Argon2Params
import kotlinx.serialization.Serializable

// Contract shared with backend/src. Field names must match exactly.

@Serializable
data class DeviceInfo(val id: String, val name: String, val platform: String)

@Serializable data class PreloginRequest(val username: String)
@Serializable data class PreloginResponse(val salt: String, val params: Argon2Params)

@Serializable
data class SignupRequest(val username: String, val salt: String, val params: Argon2Params, val authKey: String, val device: DeviceInfo)

@Serializable data class LoginRequest(val username: String, val authKey: String, val device: DeviceInfo)

@Serializable data class NonceResponse(val nonce: String)
@Serializable data class GoogleLoginRequest(val idToken: String, val nonce: String, val device: DeviceInfo)
@Serializable data class GoogleSignupRequest(val ticket: String, val device: DeviceInfo)

@Serializable
data class SessionResponse(
    val status: String = "ok",
    val token: String? = null,
    val accountId: String? = null,
    val deviceId: String? = null,
    val expiresAt: Long? = null,
    /** Present when status == "signup_required" (Google identity not yet linked to any account). */
    val ticket: String? = null,
)

@Serializable
data class AccountResponse(
    val accountId: String,
    val username: String? = null,
    val googleLinked: Boolean,
    val createdAt: Long,
    val sessionAuthAt: Long,
)

@Serializable data class SetUsernameRequest(val username: String, val salt: String, val params: Argon2Params, val authKey: String)
@Serializable data class ChangePasswordRequest(val salt: String, val params: Argon2Params, val authKey: String)
@Serializable data class LinkGoogleRequest(val idToken: String, val nonce: String)
@Serializable data class ReauthRequest(val authKey: String? = null, val idToken: String? = null, val nonce: String? = null)

@Serializable
data class DeviceDto(
    val id: String,
    val name: String,
    val platform: String,
    val createdAt: Long,
    val lastSeenAt: Long? = null,
    val lastSyncAt: Long? = null,
    val revokedAt: Long? = null,
    val current: Boolean = false,
)

@Serializable data class DevicesResponse(val devices: List<DeviceDto>)
@Serializable data class RenameDeviceRequest(val name: String)

@Serializable data class VaultResponse(val version: Long, val envelope: String)
@Serializable data class PutVaultRequest(val baseVersion: Long, val envelope: String)
@Serializable data class PutVaultResponse(val version: Long)

@Serializable
data class RecordDto(
    val id: String,
    val kind: String,
    val keyId: String? = null,
    val rev: Long,
    val deleted: Boolean,
    val payload: String? = null,
    val updatedAt: Long,
    val deviceId: String? = null,
)

@Serializable data class ChangesResponse(val changes: List<RecordDto>, val cursor: Long, val hasMore: Boolean)

@Serializable
data class PushChange(
    val id: String,
    val kind: String,
    val keyId: String? = null,
    /** Server revision this edit is based on; 0 for a record the server has never seen. */
    val baseRev: Long,
    val deleted: Boolean,
    val payload: String? = null,
)

@Serializable data class PushRequest(val changes: List<PushChange>)

@Serializable
data class PushResult(val id: String, val status: String, val rev: Long? = null, val current: RecordDto? = null)

@Serializable data class PushResponse(val results: List<PushResult>)

@Serializable
data class UsageResponse(
    val attachmentBytes: Long,
    val attachmentCount: Long,
    val quotaBytes: Long,
    val maxFileBytes: Long,
    val maxAttachments: Long,
    val recordCount: Long,
    val maxRecordBytes: Long,
)

@Serializable data class ErrorResponse(val error: String, val message: String? = null, val retryAfter: Long? = null)
