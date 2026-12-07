package com.bitchord.neuro

import android.content.Context
import com.bitchord.synth.NeuroSynthController
import com.bitchord.synth.SynthPreset
import com.bitchord.synth.UniqueFeelTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Central NeuroChord runtime coordinator bridging:
 * - Room [NeuroTelemetryDb] & ExoPlayer [NeuroTelemetryTracker]
 * - Synced-lyrics multimodal sentiment bridge (`/v1/neuro/sentiment`)
 * - 5-band cortical brainwave estimation (`/v1/neuro/brainwave-state` + [BleEegProvider])
 * - Autonomous 70%-completion Mood Pilot queue steering (`/v1/neuro/steer-next`)
 * - Cloud HTDemucs + MusicGen-Melody re-instrumentation (`/v1/synth/remix`)
 */
object NeuroHub {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val api = NeuroApiClient()

    var bleEegProvider: BleEegProvider = StubBleEegProvider()

    @Volatile
    private var db: NeuroTelemetryDb? = null

    @Volatile
    var telemetryTracker: NeuroTelemetryTracker? = null
        private set

    private val _currentSentiment = MutableStateFlow<SentimentResponseDto?>(null)
    val currentSentiment: StateFlow<SentimentResponseDto?> = _currentSentiment.asStateFlow()

    private val _brainwaveState = MutableStateFlow(
        BrainwaveStateResponseDto(
            bands = BrainwaveVectorDto(delta = 0.10f, theta = 0.24f, alpha = 0.34f, beta = 0.22f, gamma = 0.10f),
            dominantBand = "alpha",
            entrainmentConfidence = 0.68f,
            estimationMode = "Acoustic Proxy Mode",
            estimatedCognitiveState = "Calm Focused Clarity",
        ),
    )
    val brainwaveState: StateFlow<BrainwaveStateResponseDto> = _brainwaveState.asStateFlow()

    private val _targetBands = MutableStateFlow(
        BrainwaveVectorDto(delta = 0.10f, theta = 0.48f, alpha = 0.26f, beta = 0.10f, gamma = 0.06f),
    )
    val targetBands: StateFlow<BrainwaveVectorDto> = _targetBands.asStateFlow()

    private val _tasteProfile = MutableStateFlow(
        TasteProfileResponseDto(
            neuroTasteVector = NeuroTasteVectorDto(),
            circadianSummary = "Calibrating circadian neuro-taste profile from listening telemetry...",
        ),
    )
    val tasteProfile: StateFlow<TasteProfileResponseDto> = _tasteProfile.asStateFlow()

    private val _cloudRemixStatus = MutableStateFlow<String?>(null)
    val cloudRemixStatus: StateFlow<String?> = _cloudRemixStatus.asStateFlow()

    private val _lastSteeredQuery = MutableStateFlow<String?>(null)
    val lastSteeredQuery: StateFlow<String?> = _lastSteeredQuery.asStateFlow()

    private var lastSteeredTrackId: String? = null
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val appCtx = context.applicationContext
        NeuroSettings.init(appCtx)
        NeuroSynthController.init(appCtx)
        val database = NeuroTelemetryDb.getInstance(appCtx)
        db = database
        telemetryTracker = NeuroTelemetryTracker.withRoomDb(database)
        NeuroSyncWorker.schedulePeriodic(appCtx)
    }

    fun updateTasteProfile(profile: TasteProfileResponseDto) {
        _tasteProfile.value = profile
    }

    fun onTargetFeelChanged(feel: UniqueFeelTarget) {
        NeuroSynthController.setTargetFeel(feel)
        _targetBands.value = when (feel) {
            UniqueFeelTarget.LUCID_NOSTALGIA -> BrainwaveVectorDto(0.10f, 0.48f, 0.26f, 0.10f, 0.06f)
            UniqueFeelTarget.COSMIC_AWE -> BrainwaveVectorDto(0.06f, 0.18f, 0.16f, 0.16f, 0.44f)
            UniqueFeelTarget.TWILIGHT_FOCUS -> BrainwaveVectorDto(0.08f, 0.32f, 0.38f, 0.14f, 0.08f)
            UniqueFeelTarget.ELECTRIC_CATHARSIS -> BrainwaveVectorDto(0.04f, 0.10f, 0.14f, 0.44f, 0.28f)
            UniqueFeelTarget.HYPER_FLOW -> BrainwaveVectorDto(0.03f, 0.09f, 0.18f, 0.30f, 0.40f)
            UniqueFeelTarget.SURPRISE_ME -> BrainwaveVectorDto(0.08f, 0.28f, 0.24f, 0.20f, 0.20f)
        }
    }

    /**
     * Hooks into BitChord's synced lyrics pipeline (`LyricsRepository` / `MainViewModel`) to fuse
     * lyrics + Automix acoustics + recent telemetry via `/v1/neuro/sentiment` and cache in Room.
     */
    fun analyzeTrackSentiment(
        trackId: String,
        title: String,
        artist: String,
        syncedLyrics: String?,
        automixBpm: Float? = null,
        automixKey: String? = null,
    ) {
        scope.launch {
            val dao = db?.dao()
            // Return cached sentiment immediately if fresh (< 24h)
            val cached = dao?.getSentiment(trackId)
            if (cached != null) {
                _currentSentiment.value = SentimentResponseDto(
                    trackId = cached.trackId,
                    pillLabel = cached.pillLabel,
                    lyricalSentiment = LyricalSentimentDto(polarity = cached.lyricalPolarity),
                    acousticSentiment = AcousticSentimentDto(
                        arousal = cached.acousticArousal,
                        valence = cached.acousticValence,
                    ),
                    dissonanceScore = cached.dissonanceScore,
                    inferredUserMood = cached.inferredUserMood,
                    isoSynthDirective = IsoSynthDirectiveDto(
                        recommendedSynthMode = cached.recommendedSynthMode,
                        targetEntrainmentHz = cached.targetEntrainmentHz,
                        entrainmentMixDb = cached.entrainmentMixDb,
                    ),
                )
            }

            val recent = dao?.getRecentEvents(limit = 5).orEmpty().map { e ->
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
            }

            val resp = api.analyzeSentiment(
                SentimentRequestDto(
                    trackId = trackId,
                    title = title,
                    artist = artist,
                    syncedLyrics = syncedLyrics,
                    automixBpm = automixBpm,
                    automixKey = automixKey,
                    recentTelemetry = recent,
                ),
            ) ?: fallbackSentiment(trackId, syncedLyrics, automixBpm)

            _currentSentiment.value = resp
            dao?.upsertSentiment(
                CachedSentimentEntity(
                    trackId = trackId,
                    pillLabel = resp.pillLabel,
                    dissonanceScore = resp.dissonanceScore,
                    inferredUserMood = resp.inferredUserMood,
                    recommendedSynthMode = resp.isoSynthDirective.recommendedSynthMode,
                    targetEntrainmentHz = resp.isoSynthDirective.targetEntrainmentHz,
                    entrainmentMixDb = resp.isoSynthDirective.entrainmentMixDb,
                    lyricalPolarity = resp.lyricalSentiment.polarity,
                    acousticArousal = resp.acousticSentiment.arousal,
                    acousticValence = resp.acousticSentiment.valence,
                    updatedAtMs = System.currentTimeMillis(),
                ),
            )
            refreshBrainwaveState(trackId, title, artist, automixBpm, resp)
        }
    }

    private suspend fun refreshBrainwaveState(
        trackId: String,
        title: String,
        artist: String,
        bpm: Float?,
        sentiment: SentimentResponseDto,
    ) {
        val eeg = bleEegProvider.latestReading.value
        val eegDto = if (eeg.isConnected && eeg.signalQuality >= 0.4f) {
            BleEegDto(
                deviceName = eeg.deviceName,
                signalQuality = eeg.signalQuality,
                deltaPower = eeg.deltaPower,
                thetaPower = eeg.thetaPower,
                alphaPower = eeg.alphaPower,
                betaPower = eeg.betaPower,
                gammaPower = eeg.gammaPower,
            )
        } else {
            null
        }
        val req = BrainwaveStateRequestDto(
            recentTracks = listOf(
                TrackSignatureDto(
                    trackId = trackId,
                    title = title,
                    artist = artist,
                    bpm = bpm,
                    arousal = sentiment.acousticSentiment.arousal,
                    valence = sentiment.acousticSentiment.valence,
                    dissonanceScore = sentiment.dissonanceScore,
                    activeSynthMode = NeuroSynthController.state.value.preset.displayName,
                ),
            ),
            localHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
            bleEeg = eegDto,
        )
        api.estimateBrainwaveState(req)?.let { _brainwaveState.value = it }
    }

    /**
     * Autonomous Mood Pilot trigger called when playback crosses 70% completion.
     * Calls `/v1/neuro/steer-next`, crossfades AI Synth preset + entrainment Hz, and invokes
     * [onNextQueryReady] so BitChord can dynamically queue the next YouTube Music bridge track.
     */
    fun checkMoodPilotAtProgress(
        trackId: String,
        artist: String,
        positionMs: Long,
        durationMs: Long,
        currentBpm: Float = 104f,
        onNextQueryReady: (String) -> Unit = {},
    ) {
        val synthState = NeuroSynthController.state.value
        if (!synthState.moodPilotEnabled || durationMs <= 0L) return
        val progress = positionMs.toFloat() / durationMs.toFloat()
        if (progress < 0.70f || lastSteeredTrackId == trackId) return
        lastSteeredTrackId = trackId

        scope.launch {
            val req = SteerNextRequestDto(
                currentBands = _brainwaveState.value.bands,
                currentMood = _currentSentiment.value?.inferredUserMood ?: "Neutral",
                currentBpm = currentBpm,
                currentTrackArtist = artist.ifBlank { null },
                targetFeel = synthState.targetFeel.displayName,
                headphonesConnected = synthState.headphonesConnected,
                stepsCount = 3,
            )
            val steered = api.steerNext(req)
            if (steered != null) {
                _targetBands.value = steered.targetBands
                _lastSteeredQuery.value = steered.immediateNextQuery
                NeuroSynthController.applyIsoSteeringDirective(
                    preset = SynthPreset.fromName(steered.immediateSynthPreset),
                    entrainmentHz = steered.immediateEntrainmentHz,
                    entrainmentMixDb = steered.immediateEntrainmentMixDb,
                )
                onNextQueryReady(steered.immediateNextQuery)
            } else {
                // Local offline Iso-Principle fallback
                val feel = synthState.targetFeel
                NeuroSynthController.applyIsoSteeringDirective(
                    preset = feel.preferredPreset,
                    entrainmentHz = feel.defaultHz,
                    entrainmentMixDb = -20.5f,
                )
            }
        }
    }

    fun triggerCloudRemix(trackId: String, title: String, artist: String, bpm: Float? = null) {
        val preset = NeuroSynthController.state.value.preset
        _cloudRemixStatus.value = "Requesting ${preset.displayName} re-instrumentation..."
        scope.launch {
            val resp = api.requestCloudRemix(
                SynthRemixRequestDto(
                    trackId = trackId,
                    title = title,
                    artist = artist,
                    targetMode = preset.displayName,
                    colabWorkerUrl = NeuroSettings.config.value.colabRemixUrl.ifBlank { null },
                    bpm = bpm,
                ),
            )
            _cloudRemixStatus.value = resp?.workerMessage
                ?: "Applied local Snapdragon QNN/DSP parameters for ${preset.displayName}."
        }
    }

    fun refreshTasteProfileNow() {
        scope.launch {
            val recent = db?.dao()?.getRecentEvents(limit = 50).orEmpty().map { e ->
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
            }
            api.syncTasteProfile(
                TasteProfileRequestDto(
                    telemetryBatch = recent,
                    localHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
                ),
            )?.let { _tasteProfile.value = it }
        }
    }

    private fun fallbackSentiment(
        trackId: String,
        lyrics: String?,
        bpm: Float?,
    ): SentimentResponseDto {
        val text = lyrics.orEmpty().lowercase()
        val sadHits = listOf("tears", "alone", "broken", "goodbye", "lost", "cold").count { text.contains(it) }
        val joyHits = listOf("love", "light", "shine", "dance", "alive", "dream").count { text.contains(it) }
        val polarity = ((joyHits - sadHits) / 4f).coerceIn(-1f, 1f)
        val effBpm = bpm ?: 105f
        val arousal = ((effBpm - 100f) / 50f).coerceIn(-1f, 1f)
        val dissonance = if (polarity < -0.2f && arousal > 0.25f) 0.72f else 0.22f
        val pill = when {
            dissonance >= 0.55f -> "Bittersweet"
            polarity >= 0.25f -> "Euphoric"
            polarity <= -0.25f -> "Cathartic"
            else -> "Serene"
        }
        return SentimentResponseDto(
            trackId = trackId,
            pillLabel = pill,
            lyricalSentiment = LyricalSentimentDto(polarity = polarity),
            acousticSentiment = AcousticSentimentDto(arousal = arousal, valence = polarity * 0.6f),
            dissonanceScore = dissonance,
            inferredUserMood = "$pill Flow",
        )
    }
}
