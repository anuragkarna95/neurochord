package com.bitchord.neuro

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * WorkManager periodic worker syncing micro-behavioral telemetry from Room ([NeuroTelemetryDb])
 * to NeuroChord's `/v1/neuro/taste-profile` endpoint.
 */
class NeuroSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        NeuroSettings.init(applicationContext)
        val db = NeuroTelemetryDb.getInstance(applicationContext)
        val dao = db.dao()
        val unsynced = dao.getUnsyncedEvents(limit = 100)
        if (unsynced.isEmpty()) return Result.success()

        val payload = TasteProfileRequestDto(
            telemetryBatch = unsynced.map { e ->
                TelemetryEventDto(
                    trackId = e.trackId,
                    title = e.title.ifBlank { null },
                    artist = e.artist.ifBlank { null },
                    timestampMs = e.timestamp,
                    hourOfDay = e.hourOfDay,
                    completionRatio = e.completionRatio,
                    skipLatencyMs = e.skipLatencyMs,
                    rewindCount = e.rewindCount,
                    volumeSpikeDelta = e.volumeSpikeDelta,
                    repeatTrigger = e.repeatTrigger,
                    playbackSpeed = e.playbackSpeed,
                    activeSynthMode = e.activeSynthMode,
                )
            },
            localHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
        )

        val response = NeuroApiClient().syncTasteProfile(payload)
        return if (response != null) {
            dao.markSynced(unsynced.map { it.id })
            NeuroHub.updateTasteProfile(response)
            Result.success()
        } else {
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "neurochord_taste_profile_sync"

        fun schedulePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<NeuroSyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            runCatching {
                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request,
                )
            }
        }
    }
}
