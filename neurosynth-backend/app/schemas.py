"""Strict Pydantic v2 request and structured JSON response schemas for NeuroChord."""

from __future__ import annotations

from enum import Enum
from typing import Optional

from pydantic import BaseModel, Field, field_validator, model_validator


class SynthMode(str, Enum):
    ORIGINAL = "Original"
    ORCHESTRAL_EPIC = "Orchestral Epic"
    ACOUSTIC_UNPLUGGED = "Acoustic Unplugged"
    CYBERPUNK_SYNTH = "Cyberpunk Synth"
    LOFI_WARM_TAPE = "Lo-Fi Warm Tape"
    DARK_MINOR_SHIFT = "Dark Minor Shift"
    HIGH_FOCUS_BINAURAL = "High-Focus Binaural"


class UniqueFeelTarget(str, Enum):
    LUCID_NOSTALGIA = "Lucid Nostalgia"
    COSMIC_AWE = "Cosmic Awe"
    ELECTRIC_CATHARSIS = "Electric Catharsis"
    HYPER_FLOW = "Hyper-Flow"
    TWILIGHT_FOCUS = "Twilight Focus"
    SERENE_CLARITY = "Serene Clarity"
    DEEP_DISSOCIATION = "Deep Dissociation"
    SURPRISE_ME = "Surprise Me"


class EntrainmentMode(str, Enum):
    BINAURAL = "binaural"
    ISOCHRONIC = "isochronic"
    HYBRID = "hybrid"


class BrainwaveBand(str, Enum):
    DELTA = "delta"
    THETA = "theta"
    ALPHA = "alpha"
    BETA = "beta"
    GAMMA = "gamma"


# ---------------------------------------------------------------------------
# Shared Domain Sub-Models
# ---------------------------------------------------------------------------


class DopamineHook(BaseModel):
    timestamp_sec: float = Field(..., ge=0.0, description="Timestamp in seconds")
    hook_type: str = Field(
        ...,
        description="e.g. pre_chorus_tension, harmonic_resolution, bass_drop, vocal_frisson, modulation",
    )
    itpra_phase: str = Field(
        ...,
        description="Imagination, Tension, Prediction, Reaction, or Appraisal",
    )
    predicted_frisson_score: float = Field(..., ge=0.0, le=1.0)
    rationale: str


class PlutchikEmotions(BaseModel):
    joy: float = Field(..., ge=0.0, le=1.0)
    trust: float = Field(..., ge=0.0, le=1.0)
    fear: float = Field(..., ge=0.0, le=1.0)
    surprise: float = Field(..., ge=0.0, le=1.0)
    sadness: float = Field(..., ge=0.0, le=1.0)
    disgust: float = Field(..., ge=0.0, le=1.0)
    anger: float = Field(..., ge=0.0, le=1.0)
    anticipation: float = Field(..., ge=0.0, le=1.0)


class TelemetryEvent(BaseModel):
    track_id: str
    title: Optional[str] = None
    artist: Optional[str] = None
    timestamp_ms: int = Field(..., ge=0)
    hour_of_day: int = Field(..., ge=0, le=23)
    completion_ratio: float = Field(..., ge=0.0, le=1.0)
    skip_latency_ms: Optional[int] = Field(default=None, ge=0)
    rewind_count: int = Field(default=0, ge=0)
    volume_spike_delta: float = Field(default=0.0, ge=-1.0, le=1.0)
    repeat_trigger: bool = False
    playback_speed: float = Field(default=1.0, gt=0.25, le=3.0)
    active_synth_mode: str = SynthMode.ORIGINAL.value
    bpm: Optional[float] = Field(default=None, ge=30.0, le=240.0)
    key: Optional[str] = None
    arousal: Optional[float] = Field(default=None, ge=-1.0, le=1.0)
    valence: Optional[float] = Field(default=None, ge=-1.0, le=1.0)


class BrainwaveVector(BaseModel):
    delta: float = Field(..., ge=0.0, le=1.0, description="0.5-4 Hz")
    theta: float = Field(..., ge=0.0, le=1.0, description="4-8 Hz")
    alpha: float = Field(..., ge=0.0, le=1.0, description="8-13 Hz")
    beta: float = Field(..., ge=0.0, le=1.0, description="13-30 Hz")
    gamma: float = Field(..., ge=0.0, le=1.0, description="30-100 Hz")

    @model_validator(mode="after")
    def ensure_normalized(self) -> "BrainwaveVector":
        total = self.delta + self.theta + self.alpha + self.beta + self.gamma
        if total <= 0.0:
            raise ValueError("Brainwave probabilities must sum to a positive value")
        if abs(total - 1.0) > 1e-3:
            self.delta = round(self.delta / total, 4)
            self.theta = round(self.theta / total, 4)
            self.alpha = round(self.alpha / total, 4)
            self.beta = round(self.beta / total, 4)
            self.gamma = round(
                max(0.0, 1.0 - (self.delta + self.theta + self.alpha + self.beta)), 4
            )
        return self

    def dominant_band(self) -> BrainwaveBand:
        pairs = [
            (BrainwaveBand.DELTA, self.delta),
            (BrainwaveBand.THETA, self.theta),
            (BrainwaveBand.ALPHA, self.alpha),
            (BrainwaveBand.BETA, self.beta),
            (BrainwaveBand.GAMMA, self.gamma),
        ]
        return max(pairs, key=lambda x: x[1])[0]


class BleEegSample(BaseModel):
    device_name: Optional[str] = None
    signal_quality: float = Field(default=0.0, ge=0.0, le=1.0)
    delta_power: float = Field(default=0.0, ge=0.0)
    theta_power: float = Field(default=0.0, ge=0.0)
    alpha_power: float = Field(default=0.0, ge=0.0)
    beta_power: float = Field(default=0.0, ge=0.0)
    gamma_power: float = Field(default=0.0, ge=0.0)


class StemGains(BaseModel):
    vocals: float = Field(default=1.0, ge=0.0, le=2.0)
    drums: float = Field(default=1.0, ge=0.0, le=2.0)
    bass: float = Field(default=1.0, ge=0.0, le=2.0)
    other: float = Field(default=1.0, ge=0.0, le=2.0)


class DspSynthParameters(BaseModel):
    preset: SynthMode
    stem_gains: StemGains
    low_shelf_db: float = Field(default=0.0, ge=-12.0, le=12.0)
    mid_presence_db: float = Field(default=0.0, ge=-12.0, le=12.0)
    high_shelf_db: float = Field(default=0.0, ge=-12.0, le=12.0)
    reverb_wet: float = Field(default=0.15, ge=0.0, le=1.0)
    tape_saturation: float = Field(default=0.0, ge=0.0, le=1.0)
    pitch_shift_semitones: float = Field(default=0.0, ge=-6.0, le=6.0)
    stereo_width: float = Field(default=1.0, ge=0.5, le=2.0)


# ---------------------------------------------------------------------------
# 1. POST /v1/neuro/analyze-track
# ---------------------------------------------------------------------------


class AnalyzeTrackRequest(BaseModel):
    track_id: str
    title: str
    artist: str
    album: Optional[str] = None
    duration_sec: Optional[float] = Field(default=None, gt=0.0)
    genres: list[str] = Field(default_factory=list)
    automix_bpm: Optional[float] = Field(default=None, ge=30.0, le=240.0)
    automix_key: Optional[str] = None
    vocal_activity_ratio: Optional[float] = Field(default=None, ge=0.0, le=1.0)
    audio_clip_base64: Optional[str] = Field(
        default=None,
        description="Optional base64-encoded 30s audio clip (audio/mp3, audio/wav, audio/ogg)",
    )
    audio_mime_type: str = Field(default="audio/mp3")


class AnalyzeTrackResponse(BaseModel):
    track_id: str
    key: str
    mode: str = Field(..., description="major, minor, dorian, lydian, mixolydian, phrygian")
    bpm: float = Field(..., ge=30.0, le=240.0)
    instrumentation: list[str]
    arousal: float = Field(..., ge=-1.0, le=1.0)
    valence: float = Field(..., ge=-1.0, le=1.0)
    depth: float = Field(..., ge=0.0, le=1.0)
    dopamine_hooks: list[DopamineHook]
    itpra_tension_score: float = Field(..., ge=0.0, le=1.0)
    recommended_entrainment_band: BrainwaveBand
    model_used: str


# ---------------------------------------------------------------------------
# 2. POST /v1/neuro/sentiment
# ---------------------------------------------------------------------------


class LyricalSentiment(BaseModel):
    emotions: PlutchikEmotions
    polarity: float = Field(..., ge=-1.0, le=1.0)
    dominant_emotion: str
    key_themes: list[str]


class AcousticSentiment(BaseModel):
    arousal: float = Field(..., ge=-1.0, le=1.0)
    valence: float = Field(..., ge=-1.0, le=1.0)
    prosody_label: str
    harmonic_tension: float = Field(..., ge=0.0, le=1.0)


class IsoSynthDirective(BaseModel):
    recommended_synth_mode: SynthMode
    target_entrainment_hz: float = Field(..., ge=0.5, le=40.0)
    entrainment_mix_db: float = Field(..., ge=-24.0, le=-18.0)
    stem_gains: StemGains
    rationale: str


class SentimentRequest(BaseModel):
    track_id: str
    title: str
    artist: str
    synced_lyrics: Optional[str] = Field(
        default=None,
        description="LRC or plain synced lyrics from LRCLIB / BetterLyrics / LyricsPlus / SimpMusic",
    )
    audio_clip_base64: Optional[str] = None
    audio_mime_type: str = Field(default="audio/mp3")
    automix_bpm: Optional[float] = Field(default=None, ge=30.0, le=240.0)
    automix_key: Optional[str] = None
    recent_telemetry: list[TelemetryEvent] = Field(default_factory=list)


class SentimentResponse(BaseModel):
    track_id: str
    pill_label: str = Field(
        ...,
        description="Concise UI badge e.g. Cathartic, Euphoric, Bittersweet, Lucid, Kinetic",
    )
    lyrical_sentiment: LyricalSentiment
    acoustic_sentiment: AcousticSentiment
    dissonance_score: float = Field(
        ...,
        ge=0.0,
        le=1.0,
        description="0.0 = lyric/sound alignment, 1.0 = stark emotional contrast",
    )
    inferred_user_mood: str
    iso_synth_directive: IsoSynthDirective
    model_used: str


# ---------------------------------------------------------------------------
# 3. POST /v1/neuro/taste-profile
# ---------------------------------------------------------------------------


class ListeningHistoryItem(BaseModel):
    source: str = Field(default="youtube_music", description="youtube_music, lastfm, listenbrainz")
    track_id: str
    title: str
    artist: str
    play_count: int = Field(default=1, ge=1)
    last_played_ms: Optional[int] = None
    tags: list[str] = Field(default_factory=list)


class NeuroTasteVector(BaseModel):
    arousal_preference: float = Field(..., ge=-1.0, le=1.0)
    valence_preference: float = Field(..., ge=-1.0, le=1.0)
    depth: float = Field(..., ge=0.0, le=1.0)
    mellow: float = Field(..., ge=0.0, le=1.0)
    unpretentious: float = Field(..., ge=0.0, le=1.0)
    sophisticated: float = Field(..., ge=0.0, le=1.0)
    intense: float = Field(..., ge=0.0, le=1.0)
    contemporary: float = Field(..., ge=0.0, le=1.0)
    novelty_seeking: float = Field(..., ge=0.0, le=1.0)
    prediction_error_tolerance: float = Field(..., ge=0.0, le=1.0)


class BurnoutAlert(BaseModel):
    track_id: str
    title: str
    artist: str
    satiation_score: float = Field(..., ge=0.0, le=1.0)
    play_count_velocity: float = Field(..., ge=0.0)
    avg_completion_ratio: float = Field(..., ge=0.0, le=1.0)
    recommended_refresh_mode: SynthMode
    reason: str


class NextQueueSeed(BaseModel):
    search_query: str
    target_bpm_range: tuple[int, int]
    rationale: str
    suggested_synth_mode: SynthMode


class TasteProfileRequest(BaseModel):
    user_id: str = "default"
    telemetry_batch: list[TelemetryEvent] = Field(default_factory=list)
    listening_history: list[ListeningHistoryItem] = Field(default_factory=list)
    local_hour: int = Field(default=20, ge=0, le=23)


class TasteProfileResponse(BaseModel):
    user_id: str
    neuro_taste_vector: NeuroTasteVector
    dopamine_peak_track_ids: list[str]
    burnout_alerts: list[BurnoutAlert]
    recommended_synth_modes: list[SynthMode]
    next_queue_seeds: list[NextQueueSeed]
    circadian_summary: str
    model_used: str


# ---------------------------------------------------------------------------
# 4. POST /v1/neuro/brainwave-state
# ---------------------------------------------------------------------------


class TrackSignature(BaseModel):
    track_id: str
    title: str
    artist: str
    bpm: Optional[float] = Field(default=None, ge=30.0, le=240.0)
    arousal: float = Field(default=0.0, ge=-1.0, le=1.0)
    valence: float = Field(default=0.0, ge=-1.0, le=1.0)
    dissonance_score: float = Field(default=0.2, ge=0.0, le=1.0)
    completion_ratio: float = Field(default=0.85, ge=0.0, le=1.0)
    active_synth_mode: str = SynthMode.ORIGINAL.value


class BrainwaveStateRequest(BaseModel):
    recent_tracks: list[TrackSignature] = Field(
        default_factory=list,
        max_length=10,
        description="Last 5 tracks' acoustic/sentiment signatures",
    )
    recent_telemetry: list[TelemetryEvent] = Field(default_factory=list)
    ble_eeg: Optional[BleEegSample] = None
    local_hour: int = Field(default=20, ge=0, le=23)


class BrainwaveStateResponse(BaseModel):
    bands: BrainwaveVector
    dominant_band: BrainwaveBand
    entrainment_confidence: float = Field(..., ge=0.0, le=1.0)
    estimation_mode: str = Field(
        ...,
        description="Live EEG Closed-Loop Mode or Acoustic Proxy Mode",
    )
    estimated_cognitive_state: str
    model_used: str


# ---------------------------------------------------------------------------
# 5. POST /v1/neuro/steer-next
# ---------------------------------------------------------------------------


class TransitionStep(BaseModel):
    step_index: int = Field(..., ge=1)
    youtube_music_query: str
    target_bpm: float = Field(..., ge=40.0, le=220.0)
    bpm_delta_from_current: float
    target_synth_preset: SynthMode
    entrainment_hz: float = Field(..., ge=0.5, le=40.0)
    entrainment_mix_db: float = Field(..., ge=-24.0, le=-18.0)
    entrainment_mode: EntrainmentMode
    iso_phase_note: str


class SteerNextRequest(BaseModel):
    current_bands: BrainwaveVector
    current_mood: str = "Neutral"
    current_bpm: float = Field(default=100.0, ge=40.0, le=220.0)
    current_track_title: Optional[str] = None
    current_track_artist: Optional[str] = None
    target_feel: str = Field(
        default=UniqueFeelTarget.LUCID_NOSTALGIA.value,
        description="Target Unique Feel e.g. Lucid Nostalgia, Cosmic Awe, Electric Catharsis, Hyper-Flow, Surprise Me",
    )
    headphones_connected: bool = True
    steps_count: int = Field(default=3, ge=1, le=5)


class SteerNextResponse(BaseModel):
    resolved_target_feel: str
    target_bands: BrainwaveVector
    immediate_next_query: str
    immediate_synth_preset: SynthMode
    immediate_entrainment_hz: float = Field(..., ge=0.5, le=40.0)
    immediate_entrainment_mix_db: float = Field(..., ge=-24.0, le=-18.0)
    recommended_entrainment_mode: EntrainmentMode
    transition_steps: list[TransitionStep]
    iso_principle_rationale: str
    model_used: str


# ---------------------------------------------------------------------------
# 6. POST /v1/synth/remix
# ---------------------------------------------------------------------------


class SynthRemixRequest(BaseModel):
    track_id: str
    title: str
    artist: str
    target_mode: SynthMode = SynthMode.ORCHESTRAL_EPIC
    target_instruments: list[str] = Field(default_factory=list)
    audio_url: Optional[str] = None
    colab_worker_url: Optional[str] = None
    bpm: Optional[float] = Field(default=None, ge=30.0, le=240.0)


class SynthRemixResponse(BaseModel):
    track_id: str
    execution_target: str = Field(..., description="cloud_gpu_worker or local_dsp_fallback")
    status: str
    remixed_audio_url: Optional[str] = None
    local_dsp_params: DspSynthParameters
    worker_message: str

    @field_validator("execution_target")
    @classmethod
    def check_target(cls, v: str) -> str:
        if v not in {"cloud_gpu_worker", "local_dsp_fallback"}:
            raise ValueError("execution_target must be cloud_gpu_worker or local_dsp_fallback")
        return v
