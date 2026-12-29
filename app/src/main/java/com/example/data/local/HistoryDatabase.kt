package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.AiProvider
import com.example.data.model.CachedMomentResponse
import com.example.data.model.ClipAnalysisResult
import com.example.data.model.ClipMoment
import com.example.data.model.ClipStyle
import com.example.data.model.KeySlot
import com.example.data.model.LimitEvent
import com.example.data.model.LimitEventType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray

@Entity(tableName = "analysis_history")
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val youtubeUrl: String,
    val videoId: String,
    val styleId: String,
    val targetDurationSeconds: Int,
    val modelId: String,
    val momentsJson: String,
    val createdAtMillis: Long,
    val providerId: String = AiProvider.GEMINI.id,
    val keySlotId: String = KeySlot.PRIMARY.id,
) {
    fun toDomain(): ClipAnalysisResult {
        val moments = runCatching {
            val arr = JSONArray(momentsJson)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { add(ClipMoment.fromJsonObject(it)) }
                }
            }.sortedByDescending { it.skor }
        }.getOrDefault(emptyList())

        return ClipAnalysisResult(
            id = id,
            youtubeUrl = youtubeUrl,
            videoId = videoId,
            style = ClipStyle.fromId(styleId),
            targetDurationSeconds = targetDurationSeconds,
            modelId = modelId,
            moments = moments,
            createdAtMillis = createdAtMillis,
            provider = AiProvider.fromId(providerId),
            keySlot = KeySlot.fromId(keySlotId),
        )
    }

    companion object {
        fun fromDomain(result: ClipAnalysisResult): HistoryEntity {
            val arr = JSONArray()
            result.moments.forEach { arr.put(it.toJsonObject()) }
            return HistoryEntity(
                youtubeUrl = result.youtubeUrl,
                videoId = result.videoId,
                styleId = result.style.id,
                targetDurationSeconds = result.targetDurationSeconds,
                modelId = result.modelId,
                momentsJson = arr.toString(),
                createdAtMillis = result.createdAtMillis,
                providerId = result.provider.id,
                keySlotId = result.keySlot.id,
            )
        }
    }
}

@Entity(tableName = "response_cache")
data class ResponseCacheEntity(
    @PrimaryKey val cacheKey: String,
    val providerId: String,
    val modelId: String,
    val responseJson: String,
    val createdAtMillis: Long,
    val lastAccessedMillis: Long,
) {
    fun toDomain() = CachedMomentResponse(
        cacheKey = cacheKey,
        providerId = providerId,
        modelId = modelId,
        responseJson = responseJson,
        createdAtMillis = createdAtMillis,
        lastAccessedMillis = lastAccessedMillis,
    )
}

@Entity(tableName = "limit_events")
data class LimitEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val occurredAtMillis: Long,
    val providerId: String,
    val modelId: String,
    val keySlotId: String,
    val eventType: String,
    val detail: String,
) {
    fun toDomain() = LimitEvent(
        id = id,
        occurredAtMillis = occurredAtMillis,
        provider = AiProvider.fromId(providerId),
        modelId = modelId,
        keySlot = KeySlot.fromId(keySlotId),
        eventType = LimitEventType.fromName(eventType),
        detail = detail,
    )
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM analysis_history ORDER BY createdAtMillis DESC LIMIT 50")
    fun observeAll(): Flow<List<HistoryEntity>>

    @Insert
    suspend fun insert(entity: HistoryEntity): Long

    @Query("DELETE FROM analysis_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM analysis_history")
    suspend fun deleteAll()
}

@Dao
interface ResponseCacheDao {
    @Query("SELECT * FROM response_cache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getByKey(cacheKey: String): ResponseCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ResponseCacheEntity)

    @Query("UPDATE response_cache SET lastAccessedMillis = :nowMillis WHERE cacheKey = :cacheKey")
    suspend fun touch(cacheKey: String, nowMillis: Long)

    @Query("SELECT COUNT(*) FROM response_cache")
    fun observeCount(): Flow<Int>

    @Query(
        "DELETE FROM response_cache WHERE cacheKey NOT IN " +
            "(SELECT cacheKey FROM response_cache ORDER BY lastAccessedMillis DESC LIMIT :maxEntries)"
    )
    suspend fun trimToMax(maxEntries: Int)

    @Query("DELETE FROM response_cache")
    suspend fun clearAll()
}

@Dao
interface LimitEventDao {
    @Query("SELECT * FROM limit_events ORDER BY occurredAtMillis DESC LIMIT 50")
    fun observeRecent(): Flow<List<LimitEventEntity>>

    @Insert
    suspend fun insert(entity: LimitEventEntity): Long

    @Query(
        "DELETE FROM limit_events WHERE id NOT IN " +
            "(SELECT id FROM limit_events ORDER BY occurredAtMillis DESC LIMIT 50)"
    )
    suspend fun trimOld()

    @Query("DELETE FROM limit_events")
    suspend fun clearAll()
}

@Database(
    entities = [HistoryEntity::class, ResponseCacheEntity::class, LimitEventEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun historyDao(): HistoryDao
    abstract fun responseCacheDao(): ResponseCacheDao
    abstract fun limitEventDao(): LimitEventDao

    companion object {
        const val MAX_CACHE_ENTRIES = 30

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE analysis_history ADD COLUMN providerId TEXT NOT NULL DEFAULT 'gemini'"
                )
                db.execSQL(
                    "ALTER TABLE analysis_history ADD COLUMN keySlotId TEXT NOT NULL DEFAULT 'primary'"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS response_cache (
                        cacheKey TEXT NOT NULL PRIMARY KEY,
                        providerId TEXT NOT NULL,
                        modelId TEXT NOT NULL,
                        responseJson TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        lastAccessedMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS limit_events (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        occurredAtMillis INTEGER NOT NULL,
                        providerId TEXT NOT NULL,
                        modelId TEXT NOT NULL,
                        keySlotId TEXT NOT NULL,
                        eventType TEXT NOT NULL,
                        detail TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var instance: HistoryDatabase? = null

        fun getInstance(context: Context): HistoryDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    HistoryDatabase::class.java,
                    "clipperkit_history.db",
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
    }
}

class HistoryRepository(private val dao: HistoryDao) {
    fun observeHistory(): Flow<List<ClipAnalysisResult>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun save(result: ClipAnalysisResult): Long =
        dao.insert(HistoryEntity.fromDomain(result))

    suspend fun delete(id: Long) = dao.deleteById(id)

    suspend fun clearAll() = dao.deleteAll()
}

class CacheRepository(
    private val dao: ResponseCacheDao,
    private val maxEntries: Int = HistoryDatabase.MAX_CACHE_ENTRIES,
) {
    fun observeEntryCount(): Flow<Int> = dao.observeCount()

    suspend fun get(cacheKey: String): CachedMomentResponse? {
        val hit = dao.getByKey(cacheKey) ?: return null
        dao.touch(cacheKey, System.currentTimeMillis())
        return hit.toDomain()
    }

    suspend fun put(
        cacheKey: String,
        providerId: String,
        modelId: String,
        responseJson: String,
    ) {
        val now = System.currentTimeMillis()
        dao.upsert(
            ResponseCacheEntity(
                cacheKey = cacheKey,
                providerId = providerId,
                modelId = modelId,
                responseJson = responseJson,
                createdAtMillis = now,
                lastAccessedMillis = now,
            )
        )
        dao.trimToMax(maxEntries)
    }

    suspend fun clearAll() = dao.clearAll()
}

class LimitEventRepository(private val dao: LimitEventDao) {
    fun observeEvents(): Flow<List<LimitEvent>> =
        dao.observeRecent().map { list -> list.map { it.toDomain() } }

    suspend fun record(
        provider: AiProvider,
        modelId: String,
        keySlot: KeySlot,
        type: LimitEventType,
        detail: String,
    ) {
        dao.insert(
            LimitEventEntity(
                occurredAtMillis = System.currentTimeMillis(),
                providerId = provider.id,
                modelId = modelId,
                keySlotId = keySlot.id,
                eventType = type.name,
                detail = detail.take(240),
            )
        )
        dao.trimOld()
    }

    suspend fun clearAll() = dao.clearAll()
}
