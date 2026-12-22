package com.tomi.app.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.tomi.app.domain.model.CaptureSource
import com.tomi.app.domain.model.ClipItem
import com.tomi.app.domain.model.ClipKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Entity(
    tableName = "clips",
    indices = [
        Index(value = ["deleted", "pinned", "updatedAtMillis"]),
        Index(value = ["text"])
    ]
)
data class ClipEntity(
    @PrimaryKey val id: String,
    val text: String,
    val kind: String,
    val source: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val useCount: Int,
    val pinned: Boolean,
    val deleted: Boolean,
    val sensitive: Boolean
) {
    fun toDomain(): ClipItem = ClipItem(
        id = id,
        text = text,
        kind = runCatching { ClipKind.valueOf(kind) }.getOrDefault(ClipKind.PLAIN),
        source = runCatching { CaptureSource.valueOf(source) }.getOrDefault(CaptureSource.MANUAL),
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis,
        useCount = useCount,
        pinned = pinned,
        deleted = deleted,
        sensitive = sensitive
    )

    companion object {
        fun fromDomain(item: ClipItem): ClipEntity = ClipEntity(
            id = item.id,
            text = item.text,
            kind = item.kind.name,
            source = item.source.name,
            createdAtMillis = item.createdAtMillis,
            updatedAtMillis = item.updatedAtMillis,
            useCount = item.useCount,
            pinned = item.pinned,
            deleted = item.deleted,
            sensitive = item.sensitive
        )
    }
}

/** Room FTS4 external-content index (supported natively across API 29+). */
@Fts4(
    contentEntity = ClipEntity::class,
    tokenizer = FtsOptions.TOKENIZER_UNICODE61
)
@Entity(tableName = "clips_fts")
data class ClipFtsEntity(
    val text: String
)

@Dao
interface ClipDao {
    @Query("SELECT * FROM clips WHERE deleted = 0 ORDER BY pinned DESC, updatedAtMillis DESC")
    fun observeLive(): Flow<List<ClipEntity>>

    @Query("SELECT * FROM clips WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ClipEntity?

    @Query("SELECT * FROM clips WHERE deleted = 0 AND text = :text LIMIT 1")
    suspend fun findLiveByText(text: String): ClipEntity?

    @Query("SELECT * FROM clips WHERE deleted = 0 ORDER BY pinned DESC, updatedAtMillis DESC")
    suspend fun getAllLive(): List<ClipEntity>

    @Query("SELECT * FROM clips")
    suspend fun getAllIncludingDeleted(): List<ClipEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ClipEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<ClipEntity>)
}

@Database(
    entities = [ClipEntity::class, ClipFtsEntity::class],
    version = 1,
    exportSchema = true
)
abstract class TomiDatabase : RoomDatabase() {
    abstract fun clipDao(): ClipDao

    companion object {
        @Volatile
        private var instance: TomiDatabase? = null

        fun getInstance(context: Context): TomiDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    TomiDatabase::class.java,
                    "tomi.db"
                ).build().also { instance = it }
            }
    }
}

fun Flow<List<ClipEntity>>.toDomainFlow(): Flow<List<ClipItem>> =
    map { list -> list.map { it.toDomain() } }
