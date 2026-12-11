package app.anots.android.data

import android.content.Context
import java.io.File

/**
 * Encrypted attachment blobs on internal storage. Only ciphertext is written here.
 * Decrypted temporary files (for "open with…") live in cache/open and are wiped on lock.
 */
class AttachmentFiles(context: Context) {
    private val dir = File(context.filesDir, "att").apply { mkdirs() }
    val openDir = File(context.cacheDir, "open")

    fun file(id: String): File {
        require(Regex("^[0-9a-f-]{36}$").matches(id)) { "bad attachment id" }
        return File(dir, "$id.bin")
    }

    fun writeEncrypted(id: String, bytes: ByteArray) {
        val tmp = File(dir, "$id.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(file(id))) {
            tmp.delete()
            error("could not store attachment")
        }
    }

    fun readEncrypted(id: String): ByteArray? = file(id).takeIf { it.exists() }?.readBytes()

    fun delete(id: String) {
        file(id).delete()
    }

    fun wipeOpened() {
        openDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    fun wipeAll() {
        dir.listFiles()?.forEach { it.delete() }
        wipeOpened()
    }
}
