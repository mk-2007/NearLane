package com.instant.data.room

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * PRD §4 "Local history": opt-in, device-local, no filenames by default, sender alias + date +
 * result + aggregate size only. If a future setting exposes filenames, add a nullable column —
 * never repurpose this one, so "no filenames by default" stays auditable in the schema itself.
 */
@Entity(tableName = "transfer_history")
data class TransferHistoryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "sender_alias") val senderAlias: String,
    @ColumnInfo(name = "occurred_at_epoch_millis") val occurredAtEpochMillis: Long,
    @ColumnInfo(name = "result") val result: String, // "COMPLETE" | "FAILED" | "CANCELLED"
    @ColumnInfo(name = "aggregate_size_bytes") val aggregateSizeBytes: Long,
    @ColumnInfo(name = "file_count") val fileCount: Int
)

@Dao
interface TransferHistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TransferHistoryEntity)

    @Query("SELECT * FROM transfer_history ORDER BY occurred_at_epoch_millis DESC")
    suspend fun all(): List<TransferHistoryEntity>

    /** PRD §4 "Privacy controls": one-tap Clear History. */
    @Query("DELETE FROM transfer_history")
    suspend fun clearAll()
}

/**
 * PRD FR-07 + §10 "Resume": encrypted resume record, valid for 24 hours, so an interrupted
 * transfer can skip already-verified chunks on reconnect. `verifiedChunkIndicesCsv` is a plain
 * CSV of indices, not file content — no payload bytes are ever persisted here (FR-09).
 */
@Entity(tableName = "resume_records")
data class ResumeRecordEntity(
    @PrimaryKey val fileId: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "manifest_version") val manifestVersion: Int,
    @ColumnInfo(name = "expected_sha256") val expectedSha256: String,
    @ColumnInfo(name = "expected_chunk_count") val expectedChunkCount: Long,
    @ColumnInfo(name = "verified_chunk_indices_csv") val verifiedChunkIndicesCsv: String,
    @ColumnInfo(name = "created_at_epoch_millis") val createdAtEpochMillis: Long
) {
    companion object {
        const val RESUME_WINDOW_MILLIS = 24L * 60 * 60 * 1000
    }

    fun isExpired(nowEpochMillis: Long) = nowEpochMillis - createdAtEpochMillis > RESUME_WINDOW_MILLIS
}

@Dao
interface ResumeRecordDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ResumeRecordEntity)

    @Query("SELECT * FROM resume_records WHERE fileId = :fileId")
    suspend fun find(fileId: String): ResumeRecordEntity?

    @Delete
    suspend fun delete(entity: ResumeRecordEntity)

    /**
     * Housekeeping pass — call on app start so expired resume windows don't linger (PRD §10).
     * 86_400_000L below is ResumeRecordEntity.RESUME_WINDOW_MILLIS (24h); Room @Query annotations
     * must be compile-time constant strings, so it's inlined rather than referenced.
     */
    @Query("DELETE FROM resume_records WHERE (:nowEpochMillis - created_at_epoch_millis) > 86400000")
    suspend fun deleteExpired(nowEpochMillis: Long)
}

@androidx.room.Database(
    entities = [TransferHistoryEntity::class, ResumeRecordEntity::class],
    version = 1,
    exportSchema = true
)
abstract class InstantDatabase : RoomDatabase() {
    abstract fun transferHistoryDao(): TransferHistoryDao
    abstract fun resumeRecordDao(): ResumeRecordDao
}
