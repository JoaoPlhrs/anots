package app.anots.android.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Mirror of server records. `payload` is ciphertext; nothing private is stored in clear text. */
@Entity(tableName = "records", indices = [Index("kind"), Index("dirty")])
data class RecordEntity(
    @PrimaryKey val id: String,
    val kind: String,
    val keyId: String?,
    val payload: String?,
    val deleted: Boolean,
    val serverRev: Long,
    val dirty: Boolean,
    val localSeq: Long,
    val updatedAt: Long,
)

@Entity(tableName = "conflicts")
data class ConflictEntity(
    @PrimaryKey val id: String,
    val recordId: String,
    val kind: String,
    val keyId: String?,
    val payload: String?,
    val deleted: Boolean,
    val remoteRev: Long,
    val createdAt: Long,
)

/** Encrypted attachment files on disk (filesDir/att/<id>.bin). */
@Entity(tableName = "attachments")
data class AttachmentEntity(
    @PrimaryKey val id: String,
    val pendingUpload: Boolean,
    val size: Long,
    val createdAt: Long,
)

@Entity(tableName = "meta")
data class MetaEntity(@PrimaryKey val key: String, val value: String)

@Dao
interface RecordDao {
    @Query("SELECT * FROM records WHERE id = :id")
    suspend fun get(id: String): RecordEntity?

    @Query("SELECT * FROM records WHERE id = :id")
    fun observe(id: String): Flow<RecordEntity?>

    @Upsert
    suspend fun upsert(r: RecordEntity)

    @Query("SELECT * FROM records WHERE dirty = 1 ORDER BY updatedAt LIMIT :limit")
    suspend fun dirty(limit: Int): List<RecordEntity>

    @Query("SELECT COUNT(*) FROM records WHERE dirty = 1")
    suspend fun dirtyCount(): Int

    @Query("SELECT COUNT(*) FROM records WHERE dirty = 1")
    fun observeDirtyCount(): Flow<Int>

    @Query("SELECT * FROM records WHERE kind = :kind")
    suspend fun byKind(kind: String): List<RecordEntity>

    /** Emits whenever any record changes; used to refresh decrypted views. */
    @Query("SELECT COUNT(*) + COALESCE(SUM(localSeq), 0) + COALESCE(SUM(serverRev), 0) FROM records")
    fun observeVersion(): Flow<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addConflict(c: ConflictEntity)

    @Query("SELECT * FROM conflicts ORDER BY createdAt")
    suspend fun conflicts(): List<ConflictEntity>

    @Query("SELECT COUNT(*) FROM conflicts")
    fun observeConflictCount(): Flow<Int>

    @Query("DELETE FROM conflicts WHERE id = :id")
    suspend fun removeConflict(id: String)

    @Query("SELECT value FROM meta WHERE `key` = :key")
    suspend fun meta(key: String): String?

    @Upsert
    suspend fun setMeta(m: MetaEntity)

    @Upsert
    suspend fun upsertAttachment(a: AttachmentEntity)

    @Query("SELECT id FROM attachments WHERE pendingUpload = 1")
    suspend fun pendingUploads(): List<String>

    @Query("SELECT COUNT(*) FROM attachments WHERE pendingUpload = 1")
    fun observePendingUploads(): Flow<Int>

    @Query("UPDATE attachments SET pendingUpload = 0 WHERE id = :id")
    suspend fun markUploaded(id: String)

    @Query("SELECT * FROM attachments WHERE id = :id")
    suspend fun attachment(id: String): AttachmentEntity?

    @Query("SELECT * FROM attachments")
    suspend fun allAttachments(): List<AttachmentEntity>

    @Query("DELETE FROM attachments WHERE id = :id")
    suspend fun deleteAttachment(id: String)
}

@Database(entities = [RecordEntity::class, ConflictEntity::class, AttachmentEntity::class, MetaEntity::class], version = 1, exportSchema = true)
abstract class AnotsDatabase : RoomDatabase() {
    abstract fun records(): RecordDao
}
