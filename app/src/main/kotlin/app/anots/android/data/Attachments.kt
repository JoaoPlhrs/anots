package app.anots.android.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import app.anots.android.AppContainer
import app.anots.core.crypto.Bytes
import app.anots.core.model.AttachmentRef
import app.anots.core.vault.RecordCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

class AttachmentTooLargeException(val limit: Long) : Exception("attachment too large")

/**
 * Imports, encrypts, fetches and decrypts attachments. Plaintext only exists in memory, or in
 * cache/open while the user explicitly opens a file in another app (wiped when the vault locks).
 */
class Attachments(private val c: AppContainer) {
    private val maxBytes = 20L * 1024 * 1024
    private val cache = object : android.util.LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Re-encodes images (max 2048 px, JPEG): smaller uploads, and strips EXIF metadata such as GPS. */
    suspend fun importImage(uri: Uri): AttachmentRef = withContext(Dispatchers.IO) {
        val cr = c.context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: error("cannot read image")
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 2048) sample *= 2
        val bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: error("cannot decode image")
        val scaled = scaleDown(bmp, 2048)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
        val bytes = out.toByteArray()
        val ref = store(bytes, displayName(uri) ?: "imagem.jpg", "image/jpeg", scaled.width, scaled.height)
        Bytes.wipe(bytes)
        cache.put(ref.id, scaled)
        ref
    }

    suspend fun importFile(uri: Uri): AttachmentRef = withContext(Dispatchers.IO) {
        val cr = c.context.contentResolver
        val size = cr.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
        if (size != null && size > maxBytes) throw AttachmentTooLargeException(maxBytes)
        val bytes = cr.openInputStream(uri)?.use { input ->
            val buf = ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                total += n
                if (total > maxBytes) throw AttachmentTooLargeException(maxBytes)
                buf.write(chunk, 0, n)
            }
            buf.toByteArray()
        } ?: error("cannot read file")
        val mime = cr.getType(uri) ?: "application/octet-stream"
        store(bytes, displayName(uri) ?: "arquivo", mime, null, null).also { Bytes.wipe(bytes) }
    }

    private suspend fun store(plain: ByteArray, name: String, mime: String, w: Int?, h: Int?): AttachmentRef {
        val id = UUID.randomUUID().toString()
        val key = RecordCodec.newFileKey()
        val box = RecordCodec.encryptAttachment(key, id, plain)
        c.files.writeEncrypted(id, box)
        c.db.records().upsertAttachment(AttachmentEntity(id, pendingUpload = true, size = box.size.toLong(), createdAt = System.currentTimeMillis()))
        val ref = AttachmentRef(id, name.take(120), mime, plain.size.toLong(), Bytes.b64(key), w, h)
        Bytes.wipe(key)
        return ref
    }

    /** Decrypted bytes, downloading the ciphertext if this device does not have it yet. Null if unavailable. */
    suspend fun bytes(ref: AttachmentRef): ByteArray? = withContext(Dispatchers.IO) {
        val box = c.files.readEncrypted(ref.id) ?: runCatching { c.api.downloadAttachment(ref.id) }.getOrNull()?.also {
            c.files.writeEncrypted(ref.id, it)
            c.db.records().upsertAttachment(AttachmentEntity(ref.id, pendingUpload = false, size = it.size.toLong(), createdAt = System.currentTimeMillis()))
        } ?: return@withContext null
        val key = Bytes.unb64(ref.fileKey)
        try {
            RecordCodec.decryptAttachment(key, ref.id, box)
        } finally {
            Bytes.wipe(key)
        }
    }

    suspend fun bitmap(ref: AttachmentRef): Bitmap? {
        cache.get(ref.id)?.let { return it }
        val plain = bytes(ref) ?: return null
        val bmp = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(plain, 0, plain.size) }
        Bytes.wipe(plain)
        if (bmp != null) cache.put(ref.id, bmp)
        return bmp
    }

    /** Writes a temporary decrypted copy and returns a VIEW intent. The copy is wiped when the vault locks. */
    suspend fun openIntent(ref: AttachmentRef): Intent? = withContext(Dispatchers.IO) {
        val plain = bytes(ref) ?: return@withContext null
        c.files.openDir.mkdirs()
        val safe = ref.name.replace(Regex("[^A-Za-z0-9._ -]"), "_").ifBlank { "arquivo" }
        val dir = File(c.files.openDir, ref.id.take(8)).apply { mkdirs() }
        val f = File(dir, safe)
        f.writeBytes(plain)
        Bytes.wipe(plain)
        val uri = FileProvider.getUriForFile(c.context, c.context.packageName + ".files", f)
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, ref.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Removes local ciphertext and asks the server to delete the blob (best effort). */
    suspend fun delete(ids: Collection<String>) = withContext(Dispatchers.IO) {
        for (id in ids) {
            runCatching { c.files.delete(id) }
            c.db.records().deleteAttachment(id)
            cache.remove(id)
            runCatching { c.api.deleteAttachment(id) }
        }
    }

    /**
     * Deletes attachments no longer referenced by any note. Copies of a note share attachment ids,
     * so it only deletes when every space is unlocked (otherwise it cannot see all references).
     */
    suspend fun deleteIfOrphaned(lib: app.anots.core.vault.Library, candidates: Collection<String>) {
        if (candidates.isEmpty()) return
        val (notes, locked) = lib.notes()
        if (locked.isNotEmpty()) return
        val used = notes.flatMap { n -> n.content.attachments.map { it.id } }.toSet() +
            lib.spaces(includeTrashed = true).mapNotNull { it.meta.coverAttachment?.id }
        delete(candidates.filter { it !in used })
    }

    fun clearMemory() = cache.evictAll()

    fun cameraFile(): Pair<File, Uri> {
        val dir = File(c.context.cacheDir, "camera").apply { mkdirs() }
        val f = File(dir, "capture.jpg")
        return f to FileProvider.getUriForFile(c.context, c.context.packageName + ".files", f)
    }

    fun wipeCamera() {
        File(c.context.cacheDir, "camera").listFiles()?.forEach { it.delete() }
    }

    private fun displayName(uri: Uri): String? =
        c.context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }

    private fun scaleDown(b: Bitmap, max: Int): Bitmap {
        val m = maxOf(b.width, b.height)
        if (m <= max) return b
        val f = max.toFloat() / m
        return Bitmap.createScaledBitmap(b, (b.width * f).toInt(), (b.height * f).toInt(), true)
    }
}

fun Context.fileSizeLabel(bytes: Long): String = android.text.format.Formatter.formatShortFileSize(this, bytes)
