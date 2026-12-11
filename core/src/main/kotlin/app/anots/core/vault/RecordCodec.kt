package app.anots.core.vault

import app.anots.core.crypto.Aead
import app.anots.core.crypto.Bytes
import app.anots.core.crypto.VaultKeys
import app.anots.core.model.NoteContent
import app.anots.core.model.SpaceMeta
import kotlinx.serialization.json.Json

/** Serialises and encrypts records. AAD binds each ciphertext to its kind and id. */
object RecordCodec {
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; classDiscriminator = "t" }

    fun spaceAad(id: String) = "anots/v1/space/$id"
    fun noteAad(id: String) = "anots/v1/note/$id"
    fun attachmentAad(id: String) = "anots/v1/attachment/$id"

    fun encodeSpace(keys: VaultKeys, id: String, meta: SpaceMeta): String =
        Aead.encryptString(keys.spaceMetaKey, json.encodeToString(SpaceMeta.serializer(), meta), spaceAad(id))

    fun decodeSpace(keys: VaultKeys, id: String, payload: String): SpaceMeta =
        json.decodeFromString(SpaceMeta.serializer(), Aead.decryptString(keys.spaceMetaKey, payload, spaceAad(id)))

    fun encodeNote(spaceKey: ByteArray, id: String, content: NoteContent): String =
        Aead.encryptString(spaceKey, json.encodeToString(NoteContent.serializer(), content), noteAad(id))

    fun decodeNote(spaceKey: ByteArray, id: String, payload: String): NoteContent =
        json.decodeFromString(NoteContent.serializer(), Aead.decryptString(spaceKey, payload, noteAad(id)))

    fun encryptAttachment(fileKey: ByteArray, id: String, plain: ByteArray): ByteArray = Aead.encrypt(fileKey, plain, attachmentAad(id))

    fun decryptAttachment(fileKey: ByteArray, id: String, box: ByteArray): ByteArray = Aead.decrypt(fileKey, box, attachmentAad(id))

    fun newFileKey(): ByteArray = Bytes.random(Aead.KEY_SIZE)
}
