package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.model.ClipAnalysisResult
import com.example.data.model.ClipMoment
import com.example.data.model.ClipStyle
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
            )
        }
    }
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

@Database(entities = [HistoryEntity::class], version = 1, exportSchema = false)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun historyDao(): HistoryDao

    companion object {
        @Volatile
        private var instance: HistoryDatabase? = null

        fun getInstance(context: Context): HistoryDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    HistoryDatabase::class.java,
                    "clipperkit_history.db",
                ).build().also { instance = it }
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
