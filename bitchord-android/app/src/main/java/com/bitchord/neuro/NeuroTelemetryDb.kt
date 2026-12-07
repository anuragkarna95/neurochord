package com.bitchord.neuro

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

@Entity(tableName = "neuro_telemetry_events")
data class TelemetryEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackId: String,
    val title: String = "",
    val artist: String = "",
    val timestamp: Long,
    val hourOfDay: Int,
    val completionRatio: Float,
    val skipLatencyMs: Long?,
    val rewindCount: Int,
    val volumeSpikeDelta: Float,
    val repeatTrigger: Boolean,
    val playbackSpeed: Float,
    val activeSynthMode: String,
    val synced: Boolean = false,
)

@Entity(tableName = "neuro_cached_sentiment")
data class CachedSentimentEntity(
    @PrimaryKey val trackId: String,
    val pillLabel: String,
    val dissonanceScore: Float,
    val inferredUserMood: String,
    val recommendedSynthMode: String,
    val targetEntrainmentHz: Float,
    val entrainmentMixDb: Float,
    val lyricalPolarity: Float,
    val acousticArousal: Float,
    val acousticValence: Float,
    val updatedAtMs: Long,
)

@Dao
interface NeuroTelemetryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvent(event: TelemetryEventEntity): Long

    @Query("SELECT * FROM neuro_telemetry_events WHERE synced = 0 ORDER BY timestamp ASC LIMIT :limit")
    suspend fun getUnsyncedEvents(limit: Int = 100): List<TelemetryEventEntity>

    @Query("SELECT * FROM neuro_telemetry_events ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentEvents(limit: Int = 50): List<TelemetryEventEntity>

    @Query("UPDATE neuro_telemetry_events SET synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSentiment(entity: CachedSentimentEntity)

    @Query("SELECT * FROM neuro_cached_sentiment WHERE trackId = :trackId LIMIT 1")
    suspend fun getSentiment(trackId: String): CachedSentimentEntity?

    @Query("SELECT * FROM neuro_cached_sentiment ORDER BY updatedAtMs DESC LIMIT :limit")
    suspend fun getRecentSentiments(limit: Int = 20): List<CachedSentimentEntity>
}

@Database(
    entities = [TelemetryEventEntity::class, CachedSentimentEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class NeuroTelemetryDb : RoomDatabase() {
    abstract fun dao(): NeuroTelemetryDao

    companion object {
        @Volatile
        private var instance: NeuroTelemetryDb? = null

        fun getInstance(context: Context): NeuroTelemetryDb =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    NeuroTelemetryDb::class.java,
                    "neurochord_telemetry.db",
                ).fallbackToDestructiveMigration(dropAllTables = true).build().also { instance = it }
            }
    }
}
