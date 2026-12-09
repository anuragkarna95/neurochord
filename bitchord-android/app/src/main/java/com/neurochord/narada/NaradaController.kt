package com.neurochord.narada

import androidx.compose.runtime.Immutable
import com.bitchord.neuro.NeuroSettings
import com.bitchord.synth.NeuroSynthController
import com.bitchord.synth.SynthPreset
import com.neurochord.audio.VirtualAtmosMode
import com.neurochord.audio.hardware.CastorSwitchPosition
import com.neurochord.audio.hardware.HardwareAudioDetector
import com.neurochord.audio.hardware.IemModel
import com.neurochord.audio.spatial.DolbyAtmosController
import com.neurochord.bandit.PlayNextDeckController
import com.neurochord.customize.HelloColorEngine
import com.neurochord.customize.HelloUiCustomizeStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

@Immutable
data class NaradaActionUi(
    val toolName: String,
    val label: String,
    val undoable: Boolean = true,
    val undone: Boolean = false,
)

@Immutable
data class NaradaChatMessage(
    val id: Long,
    val fromUser: Boolean,
    val text: String,
    val actions: List<NaradaActionUi> = emptyList(),
    val agentTraces: List<String> = emptyList(),
)

@Immutable
data class NaradaUiState(
    val isOpen: Boolean = false,
    val isThinking: Boolean = false,
    val messages: List<NaradaChatMessage> = listOf(
        NaradaChatMessage(
            id = 0L,
            fromUser = false,
            text = "I'm Narada. I see your live track, USB DAC, EQ, and Play-Next deck — ask me to tune Castor Pro, toggle 3D Atmos, dial NeuroSing vocals, or steer your next song.",
        ),
    ),
)

@Serializable
private data class NaradaScreenContextWire(
    @SerialName("current_screen") val currentScreen: String = "NowPlaying",
    @SerialName("track_id") val trackId: String? = null,
    @SerialName("track_title") val trackTitle: String? = null,
    @SerialName("track_artist") val trackArtist: String? = null,
    @SerialName("current_lyric_line") val currentLyricLine: String? = null,
    @SerialName("hardware_profile") val hardwareProfile: Map<String, String> = emptyMap(),
    @SerialName("frustration_score") val frustrationScore: Float = 0f,
)

@Serializable
private data class NaradaReqWire(
    val message: String,
    @SerialName("screen_context") val screenContext: NaradaScreenContextWire,
)

@Serializable
private data class NaradaActionWire(
    @SerialName("tool_name") val toolName: String,
    val label: String,
    val arguments: JsonObject = JsonObject(emptyMap()),
    val undoable: Boolean = true,
)

@Serializable
private data class NaradaRespWire(
    val reply: String,
    val actions: List<NaradaActionWire> = emptyList(),
    @SerialName("agent_traces") val agentTraces: List<String> = emptyList(),
)

object NaradaController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow(NaradaUiState())
    val state: StateFlow<NaradaUiState> = _state.asStateFlow()

    private var nextMsgId = 1L

    fun open() = _state.update { it.copy(isOpen = true) }
    fun close() = _state.update { it.copy(isOpen = false) }
    fun toggle() = _state.update { it.copy(isOpen = !it.isOpen) }

    fun sendPrompt(
        prompt: String,
        currentScreen: String = "NowPlaying",
        trackId: String? = null,
        trackTitle: String? = null,
        trackArtist: String? = null,
        currentLyricLine: String? = null,
    ) {
        val clean = prompt.trim()
        if (clean.isEmpty()) return

        _state.update {
            it.copy(
                isOpen = true,
                isThinking = true,
                messages = it.messages + NaradaChatMessage(id = nextMsgId++, fromUser = true, text = clean),
            )
        }

        scope.launch {
            val hw = HardwareAudioDetector.activeProfile.value
            val deck = PlayNextDeckController.state.value
            val wireReq = NaradaReqWire(
                message = clean,
                screenContext = NaradaScreenContextWire(
                    currentScreen = currentScreen,
                    trackId = trackId,
                    trackTitle = trackTitle,
                    trackArtist = trackArtist,
                    currentLyricLine = currentLyricLine,
                    hardwareProfile = mapOf(
                        "dac_name" to hw.dacName,
                        "sample_rate_hz" to hw.sampleRateHz.toString(),
                        "iem_model" to hw.iemModel.name,
                        "castor_switch_mode" to hw.castorSwitch.code,
                    ),
                    frustrationScore = (deck.avgSwipesToAccept / 4f).coerceIn(0f, 1f),
                ),
            )

            val remote = callBackend(wireReq)
            val replyText: String
            val actionChips: List<NaradaActionUi>
            val traces: List<String>

            if (remote != null) {
                replyText = remote.reply
                traces = remote.agentTraces
                actionChips = remote.actions.map { act ->
                    executeToolAction(act.toolName, act.arguments)
                    NaradaActionUi(toolName = act.toolName, label = act.label, undoable = act.undoable)
                }
            } else {
                val (localReply, localActions) = executeOfflineFallback(clean)
                replyText = localReply
                actionChips = localActions
                traces = listOf("Narada On-Device Tool Engine • Hardware=${hw.dacName}")
            }

            _state.update {
                it.copy(
                    isThinking = false,
                    messages = it.messages + NaradaChatMessage(
                        id = nextMsgId++,
                        fromUser = false,
                        text = replyText,
                        actions = actionChips,
                        agentTraces = traces,
                    ),
                )
            }
        }
    }

    fun undoAction(messageId: Long, toolName: String) {
        when (toolName) {
            "set_sound_profile", "set_vocal_level", "set_entrainment" -> {
                NeuroSynthController.selectPreset(SynthPreset.ORIGINAL)
                NeuroSynthController.updateAudiophileConfig {
                    it.copy(clarityEnhancerDb = 0f, analogTapeWarmth = 0f, subBassPunchDb = 0f, reverbWet = 0f)
                }
            }
            "set_spatial_atmos" -> {
                DolbyAtmosController.setVirtualAtmosMode(VirtualAtmosMode.OFF)
                NeuroSynthController.updateAudiophileConfig { it.copy(virtualAtmosMode = VirtualAtmosMode.OFF) }
            }
            "adjust_ui_theme" -> {
                HelloUiCustomizeStore.update { it.copy(colorEngine = HelloColorEngine.DYNAMIC_ALBUM_ART) }
            }
        }
        _state.update { st ->
            st.copy(
                messages = st.messages.map { msg ->
                    if (msg.id == messageId) {
                        msg.copy(
                            actions = msg.actions.map { a ->
                                if (a.toolName == toolName) a.copy(undone = true) else a
                            },
                        )
                    } else {
                        msg
                    }
                },
            )
        }
    }

    private fun executeToolAction(toolName: String, args: JsonObject) {
        when (toolName) {
            "set_hardware_profile" -> {
                val sw = args["castor_switch_mode"]?.jsonPrimitive?.content?.let {
                    runCatching { CastorSwitchPosition.valueOf(it) }.getOrNull()
                } ?: CastorSwitchPosition.UUDD
                val bitPerfect = args["bit_perfect"]?.jsonPrimitive?.booleanOrNull ?: false
                HardwareAudioDetector.updateCurrentDeviceBinding(
                    iemModel = IemModel.KZ_CASTOR_PRO,
                    castorSwitch = sw,
                    bitPerfectDirect = bitPerfect,
                )
            }
            "set_spatial_atmos" -> {
                val mode = args["virtual_atmos_mode"]?.jsonPrimitive?.content?.let {
                    runCatching { VirtualAtmosMode.valueOf(it) }.getOrNull()
                } ?: VirtualAtmosMode.STUDIO
                DolbyAtmosController.setVirtualAtmosMode(mode)
                NeuroSynthController.updateAudiophileConfig { it.copy(virtualAtmosMode = mode) }
            }
            "set_vocal_level" -> {
                val gain = args["vocal_gain"]?.jsonPrimitive?.floatOrNull ?: 0.2f
                val cur = NeuroSynthController.state.value.stemGains
                NeuroSynthController.setStemGains(cur.copy(vocals = gain))
            }
            "set_sound_profile" -> {
                val clarity = args["clarity_db"]?.jsonPrimitive?.floatOrNull ?: 1.8f
                val warmth = args["warmth"]?.jsonPrimitive?.floatOrNull ?: 0.3f
                val sub = args["sub_bass_db"]?.jsonPrimitive?.floatOrNull ?: 1.5f
                val rev = args["reverb_wet"]?.jsonPrimitive?.floatOrNull ?: 0.15f
                val width = args["width"]?.jsonPrimitive?.floatOrNull ?: 1.12f
                NeuroSynthController.updateAudiophileConfig {
                    it.copy(
                        clarityEnhancerDb = clarity,
                        analogTapeWarmth = warmth,
                        subBassPunchDb = sub,
                        reverbWet = rev,
                        stereoWidth = width,
                    )
                }
            }
            "set_entrainment" -> {
                val enabled = args["enabled"]?.jsonPrimitive?.booleanOrNull ?: true
                val hz = args["hz"]?.jsonPrimitive?.floatOrNull ?: 10.0f
                val mixDb = args["mix_db"]?.jsonPrimitive?.floatOrNull ?: -21.0f
                NeuroSynthController.setEntrainment(enabled, hz, mixDb)
            }
            "steer_play_next_deck" -> {
                val genre = args["genre_or_mood"]?.jsonPrimitive?.content ?: "Indie Acoustic"
                PlayNextDeckController.steerDeckToGenreOrMood(genre)
            }
            "adjust_ui_theme" -> {
                val oled = args["oled_black"]?.jsonPrimitive?.booleanOrNull ?: false
                HelloUiCustomizeStore.update {
                    it.copy(
                        colorEngine = if (oled) HelloColorEngine.OLED_PITCH_BLACK else HelloColorEngine.DYNAMIC_ALBUM_ART,
                    )
                }
            }
        }
    }

    private fun executeOfflineFallback(prompt: String): Pair<String, List<NaradaActionUi>> {
        val low = prompt.lowercase()
        return when {
            "castor" in low || "uudd" in low || "dac" in low -> {
                executeToolAction("set_hardware_profile", JsonObject(mapOf("castor_switch_mode" to JsonPrimitive("UUDD"))))
                "Applied KZ Castor Pro [UUDD] dual-driver crossover DSP locally." to
                    listOf(NaradaActionUi("set_hardware_profile", "Castor Pro [UUDD]"))
            }
            "atmos" in low || "spatial" in low -> {
                executeToolAction("set_spatial_atmos", JsonObject(mapOf("virtual_atmos_mode" to JsonPrimitive("CONCERT_HALL"))))
                "Enabled 3D Virtual Atmos (Concert Hall) HRTF spatializer." to
                    listOf(NaradaActionUi("set_spatial_atmos", "3D Atmos • Concert Hall"))
            }
            "vocal" in low || "sing" in low || "neurosing" in low -> {
                executeToolAction("set_vocal_level", JsonObject(mapOf("vocal_gain" to JsonPrimitive(0.15f))))
                "NeuroSing active: vocals attenuated to 15%." to
                    listOf(NaradaActionUi("set_vocal_level", "NeuroSing 15%"))
            }
            "oled" in low || "black" in low -> {
                executeToolAction("adjust_ui_theme", JsonObject(mapOf("oled_black" to JsonPrimitive(true))))
                "Switched NeuroChord Hello-UI theme to OLED Pitch-Black." to
                    listOf(NaradaActionUi("adjust_ui_theme", "OLED Pitch-Black"))
            }
            else -> {
                executeToolAction("set_sound_profile", JsonObject(emptyMap()))
                "Applied Studio Clarity + subtle warmth locally." to
                    listOf(NaradaActionUi("set_sound_profile", "Studio Clarity"))
            }
        }
    }

    private fun callBackend(req: NaradaReqWire): NaradaRespWire? {
        val cfg = NeuroSettings.config.value
        val url = "${cfg.backendBaseUrl.trimEnd('/')}/v1/narada/stream"
        val body = json.encodeToString(req).toRequestBody("application/json; charset=utf-8".toMediaType())
        val builder = Request.Builder().url(url).post(body)
        if (cfg.geminiApiKey.isNotBlank()) builder.header("X-Gemini-Api-Key", cfg.geminiApiKey)
        return runCatching {
            http.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()?.let { json.decodeFromString<NaradaRespWire>(it) }
            }
        }.getOrNull()
    }
}
