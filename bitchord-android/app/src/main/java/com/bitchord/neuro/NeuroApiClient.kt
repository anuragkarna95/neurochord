package com.bitchord.neuro

import com.bitchord.synth.StemGains
import com.bitchord.synth.SynthPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

@Serializable
data class BrainwaveVectorDto(
    val delta: Float = 0.12f,
    val theta: Float = 0.22f,
    val alpha: Float = 0.30f,
    val beta: Float = 0.24f,
    val gamma: Float = 0.12f,
)

@Serializable
data class StemGainsDto(
    val vocals: Float = 1.0f,
    val drums: Float = 1.0f,
    val bass: Float = 1.0f,
    val other: Float = 1.0f,
) {
    fun toDomain(): StemGains = StemGains(vocals, drums, bass, other).coerced()
}

@Serializable
data class TelemetryEventDto(
    @SerialName("track_id") val trackId: String,
    val title: String? = null,
    val artist: String? = null,
    @SerialName("timestamp_ms") val timestampMs: Long,
    @SerialName("hour_of_day") val hourOfDay: Int,
    @SerialName("completion_ratio") val completionRatio: Float,
    @SerialName("skip_latency_ms") val skipLatencyMs: Long? = null,
    @SerialName("rewind_count") val rewindCount: Int = 0,
    @SerialName("volume_spike_delta") val volumeSpikeDelta: Float = 0f,
    @SerialName("repeat_trigger") val repeatTrigger: Boolean = false,
    @SerialName("playback_speed") val playbackSpeed: Float = 1.0f,
    @SerialName("active_synth_mode") val activeSynthMode: String = "Original",
)

@Serializable
data class SentimentRequestDto(
    @SerialName("track_id") val trackId: String,
    val title: String,
    val artist: String,
    @SerialName("synced_lyrics") val syncedLyrics: String? = null,
    @SerialName("automix_bpm") val automixBpm: Float? = null,
    @SerialName("automix_key") val automixKey: String? = null,
    @SerialName("recent_telemetry") val recentTelemetry: List<TelemetryEventDto> = emptyList(),
)

@Serializable
data class LyricalSentimentDto(
    val polarity: Float = 0f,
    @SerialName("dominant_emotion") val dominantEmotion: String = "anticipation",
    @SerialName("key_themes") val keyThemes: List<String> = emptyList(),
)

@Serializable
data class AcousticSentimentDto(
    val arousal: Float = 0f,
    val valence: Float = 0f,
    @SerialName("prosody_label") val prosodyLabel: String = "Balanced",
    @SerialName("harmonic_tension") val harmonicTension: Float = 0.4f,
)

@Serializable
data class IsoSynthDirectiveDto(
    @SerialName("recommended_synth_mode") val recommendedSynthMode: String = "Original",
    @SerialName("target_entrainment_hz") val targetEntrainmentHz: Float = 10.0f,
    @SerialName("entrainment_mix_db") val entrainmentMixDb: Float = -21.0f,
    @SerialName("stem_gains") val stemGains: StemGainsDto = StemGainsDto(),
    val rationale: String = "",
)

@Serializable
data class SentimentResponseDto(
    @SerialName("track_id") val trackId: String,
    @SerialName("pill_label") val pillLabel: String,
    @SerialName("lyrical_sentiment") val lyricalSentiment: LyricalSentimentDto = LyricalSentimentDto(),
    @SerialName("acoustic_sentiment") val acousticSentiment: AcousticSentimentDto = AcousticSentimentDto(),
    @SerialName("dissonance_score") val dissonanceScore: Float = 0.2f,
    @SerialName("inferred_user_mood") val inferredUserMood: String = "Balanced",
    @SerialName("iso_synth_directive") val isoSynthDirective: IsoSynthDirectiveDto = IsoSynthDirectiveDto(),
)

@Serializable
data class BrainwaveStateRequestDto(
    @SerialName("recent_tracks") val recentTracks: List<TrackSignatureDto> = emptyList(),
    @SerialName("local_hour") val localHour: Int = 20,
    @SerialName("ble_eeg") val bleEeg: BleEegDto? = null,
)

@Serializable
data class TrackSignatureDto(
    @SerialName("track_id") val trackId: String,
    val title: String,
    val artist: String,
    val bpm: Float? = null,
    val arousal: Float = 0f,
    val valence: Float = 0f,
    @SerialName("dissonance_score") val dissonanceScore: Float = 0.2f,
    @SerialName("completion_ratio") val completionRatio: Float = 0.85f,
    @SerialName("active_synth_mode") val activeSynthMode: String = "Original",
)

@Serializable
data class BleEegDto(
    @SerialName("device_name") val deviceName: String? = null,
    @SerialName("signal_quality") val signalQuality: Float = 0f,
    @SerialName("delta_power") val deltaPower: Float = 0f,
    @SerialName("theta_power") val thetaPower: Float = 0f,
    @SerialName("alpha_power") val alphaPower: Float = 0f,
    @SerialName("beta_power") val betaPower: Float = 0f,
    @SerialName("gamma_power") val gammaPower: Float = 0f,
)

@Serializable
data class BrainwaveStateResponseDto(
    val bands: BrainwaveVectorDto = BrainwaveVectorDto(),
    @SerialName("dominant_band") val dominantBand: String = "alpha",
    @SerialName("entrainment_confidence") val entrainmentConfidence: Float = 0.65f,
    @SerialName("estimation_mode") val estimationMode: String = "Acoustic Proxy Mode",
    @SerialName("estimated_cognitive_state") val estimatedCognitiveState: String = "Calm Focused Clarity",
)

@Serializable
data class SteerNextRequestDto(
    @SerialName("current_bands") val currentBands: BrainwaveVectorDto,
    @SerialName("current_mood") val currentMood: String = "Neutral",
    @SerialName("current_bpm") val currentBpm: Float = 100f,
    @SerialName("current_track_artist") val currentTrackArtist: String? = null,
    @SerialName("target_feel") val targetFeel: String = "Lucid Nostalgia",
    @SerialName("headphones_connected") val headphonesConnected: Boolean = true,
    @SerialName("steps_count") val stepsCount: Int = 3,
)

@Serializable
data class SteerNextResponseDto(
    @SerialName("resolved_target_feel") val resolvedTargetFeel: String,
    @SerialName("target_bands") val targetBands: BrainwaveVectorDto = BrainwaveVectorDto(),
    @SerialName("immediate_next_query") val immediateNextQuery: String,
    @SerialName("immediate_synth_preset") val immediateSynthPreset: String = "Lo-Fi Warm Tape",
    @SerialName("immediate_entrainment_hz") val immediateEntrainmentHz: Float = 6.0f,
    @SerialName("immediate_entrainment_mix_db") val immediateEntrainmentMixDb: Float = -20.5f,
    @SerialName("iso_principle_rationale") val isoPrincipleRationale: String = "",
)

@Serializable
data class TasteProfileRequestDto(
    @SerialName("user_id") val userId: String = "default",
    @SerialName("telemetry_batch") val telemetryBatch: List<TelemetryEventDto> = emptyList(),
    @SerialName("local_hour") val localHour: Int = 20,
)

@Serializable
data class NeuroTasteVectorDto(
    @SerialName("arousal_preference") val arousalPreference: Float = 0.15f,
    @SerialName("valence_preference") val valencePreference: Float = 0.12f,
    val depth: Float = 0.70f,
    val mellow: Float = 0.62f,
    val unpretentious: Float = 0.45f,
    val sophisticated: Float = 0.74f,
    val intense: Float = 0.52f,
    val contemporary: Float = 0.68f,
    @SerialName("novelty_seeking") val noveltySeeking: Float = 0.64f,
    @SerialName("prediction_error_tolerance") val predictionErrorTolerance: Float = 0.60f,
)

@Serializable
data class BurnoutAlertDto(
    @SerialName("track_id") val trackId: String,
    val title: String,
    val artist: String,
    @SerialName("satiation_score") val satiationScore: Float,
    @SerialName("recommended_refresh_mode") val recommendedRefreshMode: String,
    val reason: String,
)

@Serializable
data class TasteProfileResponseDto(
    @SerialName("neuro_taste_vector") val neuroTasteVector: NeuroTasteVectorDto = NeuroTasteVectorDto(),
    @SerialName("dopamine_peak_track_ids") val dopaminePeakTrackIds: List<String> = emptyList(),
    @SerialName("burnout_alerts") val burnoutAlerts: List<BurnoutAlertDto> = emptyList(),
    @SerialName("recommended_synth_modes") val recommendedSynthModes: List<String> = emptyList(),
    @SerialName("circadian_summary") val circadianSummary: String = "",
)

@Serializable
data class SynthRemixRequestDto(
    @SerialName("track_id") val trackId: String,
    val title: String,
    val artist: String,
    @SerialName("target_mode") val targetMode: String,
    @SerialName("colab_worker_url") val colabWorkerUrl: String? = null,
    val bpm: Float? = null,
)

@Serializable
data class SynthRemixResponseDto(
    @SerialName("track_id") val trackId: String,
    @SerialName("execution_target") val executionTarget: String,
    val status: String,
    @SerialName("remixed_audio_url") val remixedAudioUrl: String? = null,
    @SerialName("worker_message") val workerMessage: String = "",
)

/**
 * OkHttp 4.12.0 client communicating with NeuroChord's FastAPI Gemini 4 Hydrogen backend.
 */
class NeuroApiClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build(),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private suspend inline fun <reified Req, reified Res> postJson(
        path: String,
        body: Req,
    ): Res? = withContext(Dispatchers.IO) {
        val cfg = NeuroSettings.config.value
        val url = "${cfg.backendBaseUrl.trimEnd('/')}$path"
        val reqBody = json.encodeToString(body).toRequestBody(jsonMediaType)
        val reqBuilder = Request.Builder().url(url).post(reqBody)
        if (cfg.geminiApiKey.isNotBlank()) {
            reqBuilder.header("X-Gemini-Api-Key", cfg.geminiApiKey)
        }
        if (cfg.colabRemixUrl.isNotBlank()) {
            reqBuilder.header("X-Colab-Remix-Url", cfg.colabRemixUrl)
        }
        runCatching {
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val text = resp.body?.string() ?: return@use null
                json.decodeFromString<Res>(text)
            }
        }.getOrNull()
    }

    suspend fun analyzeSentiment(req: SentimentRequestDto): SentimentResponseDto? =
        postJson("/v1/neuro/sentiment", req)

    suspend fun estimateBrainwaveState(req: BrainwaveStateRequestDto): BrainwaveStateResponseDto? =
        postJson("/v1/neuro/brainwave-state", req)

    suspend fun steerNext(req: SteerNextRequestDto): SteerNextResponseDto? =
        postJson("/v1/neuro/steer-next", req)

    suspend fun syncTasteProfile(req: TasteProfileRequestDto): TasteProfileResponseDto? =
        postJson("/v1/neuro/taste-profile", req)

    suspend fun requestCloudRemix(req: SynthRemixRequestDto): SynthRemixResponseDto? =
        postJson("/v1/synth/remix", req)
}
