"""Core Gemini 4 Hydrogen Neuro-Taste, Sentiment & Brainwave Engine.

Uses `google-genai>=2.34.0` targeting `model="gemini-4-hydrogen"` with the static >4,096-token
`NEURO_SYSTEM_RUBRIC` prefix for automatic implicit context caching and strict Pydantic
structured JSON outputs. Includes a deterministic psychoacoustic/neuroscience fallback when
running offline or without an API key so tests and local dev remain 100% deterministic.
"""

from __future__ import annotations

import base64
import logging
import os
import re
from collections import defaultdict
from typing import Optional, Type, TypeVar

import httpx
from google import genai
from google.genai import types
from pydantic import BaseModel

from app.rubric import NEURO_SYSTEM_RUBRIC
from app.schemas import (
    AcousticSentiment,
    AnalyzeTrackRequest,
    AnalyzeTrackResponse,
    BrainwaveBand,
    BrainwaveStateRequest,
    BrainwaveStateResponse,
    BrainwaveVector,
    BurnoutAlert,
    DopamineHook,
    DspSynthParameters,
    EntrainmentMode,
    IsoSynthDirective,
    LyricalSentiment,
    NeuroTasteVector,
    NextQueueSeed,
    PlutchikEmotions,
    SentimentRequest,
    SentimentResponse,
    SteerNextRequest,
    SteerNextResponse,
    StemGains,
    SynthMode,
    SynthRemixRequest,
    SynthRemixResponse,
    TransitionStep,
    TasteProfileRequest,
    TasteProfileResponse,
    UniqueFeelTarget,
)

logger = logging.getLogger("neurochord.engine")

HYDROGEN_MODEL = "gemini-4-hydrogen"
T = TypeVar("T", bound=BaseModel)


PRESET_DSP_MAP: dict[SynthMode, DspSynthParameters] = {
    SynthMode.ORIGINAL: DspSynthParameters(
        preset=SynthMode.ORIGINAL,
        stem_gains=StemGains(vocals=1.0, drums=1.0, bass=1.0, other=1.0),
        low_shelf_db=0.0,
        mid_presence_db=0.0,
        high_shelf_db=0.0,
        reverb_wet=0.0,
        tape_saturation=0.0,
        pitch_shift_semitones=0.0,
        stereo_width=1.0,
    ),
    SynthMode.ORCHESTRAL_EPIC: DspSynthParameters(
        preset=SynthMode.ORCHESTRAL_EPIC,
        stem_gains=StemGains(vocals=0.95, drums=1.10, bass=1.20, other=1.35),
        low_shelf_db=2.5,
        mid_presence_db=1.0,
        high_shelf_db=2.0,
        reverb_wet=0.42,
        tape_saturation=0.08,
        pitch_shift_semitones=0.0,
        stereo_width=1.35,
    ),
    SynthMode.ACOUSTIC_UNPLUGGED: DspSynthParameters(
        preset=SynthMode.ACOUSTIC_UNPLUGGED,
        stem_gains=StemGains(vocals=1.20, drums=0.65, bass=0.80, other=1.25),
        low_shelf_db=-1.0,
        mid_presence_db=2.0,
        high_shelf_db=1.0,
        reverb_wet=0.22,
        tape_saturation=0.10,
        pitch_shift_semitones=0.0,
        stereo_width=1.05,
    ),
    SynthMode.CYBERPUNK_SYNTH: DspSynthParameters(
        preset=SynthMode.CYBERPUNK_SYNTH,
        stem_gains=StemGains(vocals=0.95, drums=1.25, bass=1.35, other=1.20),
        low_shelf_db=3.5,
        mid_presence_db=0.5,
        high_shelf_db=3.5,
        reverb_wet=0.25,
        tape_saturation=0.28,
        pitch_shift_semitones=0.0,
        stereo_width=1.40,
    ),
    SynthMode.LOFI_WARM_TAPE: DspSynthParameters(
        preset=SynthMode.LOFI_WARM_TAPE,
        stem_gains=StemGains(vocals=0.90, drums=0.85, bass=1.10, other=1.15),
        low_shelf_db=3.0,
        mid_presence_db=-0.5,
        high_shelf_db=-4.5,
        reverb_wet=0.30,
        tape_saturation=0.55,
        pitch_shift_semitones=-0.5,
        stereo_width=0.92,
    ),
    SynthMode.DARK_MINOR_SHIFT: DspSynthParameters(
        preset=SynthMode.DARK_MINOR_SHIFT,
        stem_gains=StemGains(vocals=1.05, drums=0.95, bass=1.30, other=1.15),
        low_shelf_db=3.5,
        mid_presence_db=-1.0,
        high_shelf_db=-2.5,
        reverb_wet=0.45,
        tape_saturation=0.20,
        pitch_shift_semitones=-1.5,
        stereo_width=1.20,
    ),
    SynthMode.HIGH_FOCUS_BINAURAL: DspSynthParameters(
        preset=SynthMode.HIGH_FOCUS_BINAURAL,
        stem_gains=StemGains(vocals=0.45, drums=0.85, bass=0.95, other=1.15),
        low_shelf_db=0.5,
        mid_presence_db=-0.5,
        high_shelf_db=0.5,
        reverb_wet=0.15,
        tape_saturation=0.0,
        pitch_shift_semitones=0.0,
        stereo_width=1.10,
    ),
}


UNIQUE_FEEL_BLUEPRINTS: dict[str, dict] = {
    UniqueFeelTarget.LUCID_NOSTALGIA.value: {
        "bands": BrainwaveVector(delta=0.10, theta=0.48, alpha=0.26, beta=0.10, gamma=0.06),
        "target_bpm": 78.0,
        "hz": 6.0,
        "mix_db": -20.5,
        "preset": SynthMode.LOFI_WARM_TAPE,
        "query_tags": "dream pop nostalgic analog synth warm mellow",
    },
    UniqueFeelTarget.COSMIC_AWE.value: {
        "bands": BrainwaveVector(delta=0.06, theta=0.18, alpha=0.16, beta=0.16, gamma=0.44),
        "target_bpm": 104.0,
        "hz": 40.0,
        "mix_db": -21.0,
        "preset": SynthMode.ORCHESTRAL_EPIC,
        "query_tags": "cinematic space ambient orchestral synth expansive awe",
    },
    UniqueFeelTarget.ELECTRIC_CATHARSIS.value: {
        "bands": BrainwaveVector(delta=0.04, theta=0.10, alpha=0.14, beta=0.44, gamma=0.28),
        "target_bpm": 128.0,
        "hz": 18.0,
        "mix_db": -19.5,
        "preset": SynthMode.CYBERPUNK_SYNTH,
        "query_tags": "melodic dark synthwave euphoric cathartic electronic",
    },
    UniqueFeelTarget.HYPER_FLOW.value: {
        "bands": BrainwaveVector(delta=0.03, theta=0.09, alpha=0.18, beta=0.30, gamma=0.40),
        "target_bpm": 124.0,
        "hz": 38.0,
        "mix_db": -22.0,
        "preset": SynthMode.HIGH_FOCUS_BINAURAL,
        "query_tags": "instrumental deep focus electronic polyrhythmic flow",
    },
    UniqueFeelTarget.TWILIGHT_FOCUS.value: {
        "bands": BrainwaveVector(delta=0.08, theta=0.32, alpha=0.38, beta=0.14, gamma=0.08),
        "target_bpm": 86.0,
        "hz": 8.5,
        "mix_db": -21.5,
        "preset": SynthMode.HIGH_FOCUS_BINAURAL,
        "query_tags": "downtempo instrumental neoclassical warm focus beats",
    },
    UniqueFeelTarget.SERENE_CLARITY.value: {
        "bands": BrainwaveVector(delta=0.12, theta=0.18, alpha=0.50, beta=0.14, gamma=0.06),
        "target_bpm": 80.0,
        "hz": 10.0,
        "mix_db": -22.0,
        "preset": SynthMode.ACOUSTIC_UNPLUGGED,
        "query_tags": "acoustic fingerstyle ambient piano serene clarity",
    },
    UniqueFeelTarget.DEEP_DISSOCIATION.value: {
        "bands": BrainwaveVector(delta=0.52, theta=0.30, alpha=0.12, beta=0.04, gamma=0.02),
        "target_bpm": 62.0,
        "hz": 2.5,
        "mix_db": -20.0,
        "preset": SynthMode.DARK_MINOR_SHIFT,
        "query_tags": "sub bass ambient drone slow atmospheric floating pads",
    },
}


class NeuroHydrogenEngine:
    """Orchestrates Gemini 4 Hydrogen structured calls with deterministic neuro fallback."""

    def __init__(self, model: str = HYDROGEN_MODEL) -> None:
        self.model = model

    def _resolve_api_key(self, override_key: Optional[str]) -> Optional[str]:
        if override_key and override_key.strip():
            return override_key.strip()
        env_key = os.getenv("GEMINI_API_KEY", "").strip()
        return env_key or None

    def _call_hydrogen(
        self,
        prompt: str,
        response_schema: Type[T],
        api_key: Optional[str] = None,
        audio_b64: Optional[str] = None,
        audio_mime: str = "audio/mp3",
    ) -> Optional[T]:
        resolved_key = self._resolve_api_key(api_key)
        if not resolved_key:
            return None

        try:
            client = genai.Client(api_key=resolved_key)
            contents: list = [prompt]
            if audio_b64:
                audio_bytes = base64.b64decode(audio_b64)
                contents.append(types.Part.from_bytes(data=audio_bytes, mime_type=audio_mime))

            response = client.models.generate_content(
                model=self.model,
                contents=contents,
                config=types.GenerateContentConfig(
                    system_instruction=NEURO_SYSTEM_RUBRIC,
                    response_mime_type="application/json",
                    response_schema=response_schema,
                    temperature=0.25,
                ),
            )
            if response.parsed is not None:
                return response.parsed
            if response.text:
                return response_schema.model_validate_json(response.text)
        except Exception as exc:  # pragma: no cover - live API fallback path
            logger.warning("Gemini 4 Hydrogen call failed, falling back to local neuro engine: %s", exc)
        return None

    # ------------------------------------------------------------------
    # 1. Track Analysis
    # ------------------------------------------------------------------
    def analyze_track(
        self,
        req: AnalyzeTrackRequest,
        api_key: Optional[str] = None,
    ) -> AnalyzeTrackResponse:
        prompt = (
            "Analyze this track using Huron's ITPRA theory, psychoacoustic circumplex, and "
            "neural entrainment mapping. Populate `model_used` with 'gemini-4-hydrogen'.\n"
            f"Payload: {req.model_dump_json(exclude={'audio_clip_base64'})}"
        )
        llm_res = self._call_hydrogen(
            prompt=prompt,
            response_schema=AnalyzeTrackResponse,
            api_key=api_key,
            audio_b64=req.audio_clip_base64,
            audio_mime=req.audio_mime_type,
        )
        if llm_res is not None:
            return llm_res

        bpm = req.automix_bpm or self._infer_bpm_from_genres(req.genres)
        key = req.automix_key or "A minor"
        mode = "minor" if "min" in key.lower() or key.strip().endswith("m") else "major"
        arousal = round(max(-1.0, min(1.0, (bpm - 100.0) / 50.0)), 3)
        valence = round(-0.25 if mode == "minor" else 0.35, 3)
        depth = round(0.72 if mode == "minor" else 0.55, 3)
        duration = req.duration_sec or 210.0

        hooks = [
            DopamineHook(
                timestamp_sec=round(duration * 0.14, 1),
                hook_type="pre_chorus_tension",
                itpra_phase="Tension",
                predicted_frisson_score=0.74,
                rationale="Anticipatory harmonic lift recruiting dorsal striatal tension.",
            ),
            DopamineHook(
                timestamp_sec=round(duration * 0.24, 1),
                hook_type="harmonic_resolution",
                itpra_phase="Prediction",
                predicted_frisson_score=0.86,
                rationale="First chorus tonic arrival delivering positive reward prediction error.",
            ),
            DopamineHook(
                timestamp_sec=round(duration * 0.68, 1),
                hook_type="vocal_frisson",
                itpra_phase="Appraisal",
                predicted_frisson_score=0.91,
                rationale="Final-third dynamic peak driving Peak-End contrastive valence.",
            ),
        ]

        band = self._bpm_to_band(bpm)
        instrumentation = self._infer_instrumentation(req.genres, req.vocal_activity_ratio)
        return AnalyzeTrackResponse(
            track_id=req.track_id,
            key=key,
            mode=mode,
            bpm=round(bpm, 1),
            instrumentation=instrumentation,
            arousal=arousal,
            valence=valence,
            depth=depth,
            dopamine_hooks=hooks,
            itpra_tension_score=round(min(1.0, 0.55 + abs(arousal) * 0.35), 3),
            recommended_entrainment_band=band,
            model_used=f"{self.model}-local-fallback",
        )

    # ------------------------------------------------------------------
    # 2. Multimodal Sentiment Fusion (Lyrics + Prosody + Telemetry)
    # ------------------------------------------------------------------
    def analyze_sentiment(
        self,
        req: SentimentRequest,
        api_key: Optional[str] = None,
    ) -> SentimentResponse:
        prompt = (
            "Fuse all 3 signals (synced lyrics, native audio prosody/automix, and recent user "
            "telemetry) to compute Plutchik's 8 lyrical emotions, acoustic sentiment, "
            "dissonance_score (0.0-1.0), inferred_user_mood, and iso_synth_directive. "
            "Populate `model_used` with 'gemini-4-hydrogen'.\n"
            f"Payload: {req.model_dump_json(exclude={'audio_clip_base64'})}"
        )
        llm_res = self._call_hydrogen(
            prompt=prompt,
            response_schema=SentimentResponse,
            api_key=api_key,
            audio_b64=req.audio_clip_base64,
            audio_mime=req.audio_mime_type,
        )
        if llm_res is not None:
            return llm_res

        lyrics_text = (req.synced_lyrics or "").lower()
        clean_lyrics = re.sub(r"\[\d+:\d+(?:\.\d+)?\]", " ", lyrics_text)

        pos_words = ("love", "light", "shine", "dance", "free", "alive", "gold", "dream", "smile", "joy", "hope", "fly")
        sad_words = ("cry", "tears", "alone", "lost", "broken", "gone", "goodbye", "empty", "cold", "hurt", "bleed", "fade", "miss", "dead")
        anger_words = ("burn", "rage", "hate", "scream", "fight", "break", "fire", "storm", "fury")
        fear_words = ("dark", "shadow", "afraid", "ghost", "fall", "drown", "void", "tremble")
        anticipation_words = ("wait", "tonight", "tomorrow", "rise", "coming", "ready", "horizon", "run")

        pos_hits = sum(clean_lyrics.count(w) for w in pos_words)
        sad_hits = sum(clean_lyrics.count(w) for w in sad_words)
        anger_hits = sum(clean_lyrics.count(w) for w in anger_words)
        fear_hits = sum(clean_lyrics.count(w) for w in fear_words)
        ant_hits = sum(clean_lyrics.count(w) for w in anticipation_words)

        total_hits = max(1, pos_hits + sad_hits + anger_hits + fear_hits + ant_hits)
        joy = round(min(1.0, 0.15 + (pos_hits / total_hits) * 0.8), 3)
        sadness = round(min(1.0, 0.12 + (sad_hits / total_hits) * 0.85), 3)
        anger = round(min(1.0, 0.08 + (anger_hits / total_hits) * 0.85), 3)
        fear = round(min(1.0, 0.10 + (fear_hits / total_hits) * 0.8), 3)
        anticipation = round(min(1.0, 0.20 + (ant_hits / total_hits) * 0.75), 3)
        trust = round(min(1.0, 0.25 + (pos_hits / total_hits) * 0.5), 3)
        surprise = round(min(1.0, 0.18 + ((ant_hits + fear_hits) / (2 * total_hits)) * 0.5), 3)
        disgust = round(min(1.0, 0.05 + (anger_hits / total_hits) * 0.45), 3)

        emotions = PlutchikEmotions(
            joy=joy,
            trust=trust,
            fear=fear,
            surprise=surprise,
            sadness=sadness,
            disgust=disgust,
            anger=anger,
            anticipation=anticipation,
        )
        lyrical_polarity = round(
            max(-1.0, min(1.0, (joy + trust - sadness - anger - fear) / 1.5)), 3
        )
        emotion_pairs = emotions.model_dump()
        dominant_emotion = max(emotion_pairs, key=emotion_pairs.get)

        bpm = req.automix_bpm or 108.0
        key = (req.automix_key or "C major").lower()
        is_minor = "min" in key or key.endswith("m")
        acoustic_arousal = round(max(-1.0, min(1.0, (bpm - 100.0) / 48.0)), 3)
        acoustic_valence = round(
            max(-1.0, min(1.0, (-0.30 if is_minor else 0.42) + acoustic_arousal * 0.25)), 3
        )

        # Lyric/sound dissonance computation per Section 8 rubric
        base_div = abs(lyrical_polarity - acoustic_valence) / 2.0
        energy_bonus = 0.0
        if lyrical_polarity < -0.20 and acoustic_arousal > 0.25:
            energy_bonus = 0.25
        elif lyrical_polarity > 0.30 and acoustic_arousal < -0.35:
            energy_bonus = 0.22
        dissonance = round(min(1.0, base_div + energy_bonus), 3)

        # Fuse recent telemetry context
        rewinds = sum(e.rewind_count for e in req.recent_telemetry)
        avg_completion = (
            sum(e.completion_ratio for e in req.recent_telemetry) / len(req.recent_telemetry)
            if req.recent_telemetry
            else 0.85
        )

        if dissonance >= 0.55:
            pill = "Bittersweet"
            inferred_mood = "Bittersweet Cathartic Elevation"
            rec_mode = SynthMode.LOFI_WARM_TAPE if acoustic_arousal < 0.2 else SynthMode.CYBERPUNK_SYNTH
            target_hz = 6.5 if acoustic_arousal < 0.2 else 14.5
        elif lyrical_polarity >= 0.35 and acoustic_arousal >= 0.25:
            pill = "Euphoric"
            inferred_mood = "Uplifted High-Reward Flow"
            rec_mode = SynthMode.ORCHESTRAL_EPIC if rewinds > 0 else SynthMode.ORIGINAL
            target_hz = 18.0
        elif lyrical_polarity <= -0.25 and avg_completion >= 0.75:
            pill = "Cathartic"
            inferred_mood = "Deep Reflective Catharsis"
            rec_mode = SynthMode.ACOUSTIC_UNPLUGGED if acoustic_arousal < 0.0 else SynthMode.DARK_MINOR_SHIFT
            target_hz = 7.0
        elif acoustic_arousal >= 0.45:
            pill = "Kinetic"
            inferred_mood = "Energized Cognitive Drive"
            rec_mode = SynthMode.CYBERPUNK_SYNTH
            target_hz = 20.0
        else:
            pill = "Serene"
            inferred_mood = "Balanced Alpha Clarity"
            rec_mode = SynthMode.HIGH_FOCUS_BINAURAL
            target_hz = 10.0

        themes = [dominant_emotion]
        if dissonance >= 0.55:
            themes.append("lyric-sound contrast")
        if rewinds > 0:
            themes.append("frisson replay")

        return SentimentResponse(
            track_id=req.track_id,
            pill_label=pill,
            lyrical_sentiment=LyricalSentiment(
                emotions=emotions,
                polarity=lyrical_polarity,
                dominant_emotion=dominant_emotion,
                key_themes=themes,
            ),
            acoustic_sentiment=AcousticSentiment(
                arousal=acoustic_arousal,
                valence=acoustic_valence,
                prosody_label="Bright Energetic" if acoustic_valence > 0.1 else "Dark Atmospheric",
                harmonic_tension=round(0.68 if is_minor else 0.38, 3),
            ),
            dissonance_score=dissonance,
            inferred_user_mood=inferred_mood,
            iso_synth_directive=IsoSynthDirective(
                recommended_synth_mode=rec_mode,
                target_entrainment_hz=target_hz,
                entrainment_mix_db=-21.0,
                stem_gains=PRESET_DSP_MAP[rec_mode].stem_gains,
                rationale=(
                    f"Fused {dominant_emotion} lyrics (polarity {lyrical_polarity:+.2f}) with "
                    f"{bpm:.0f} BPM prosody (dissonance {dissonance:.2f}) -> {rec_mode.value} @ {target_hz} Hz."
                ),
            ),
            model_used=f"{self.model}-local-fallback",
        )

    # ------------------------------------------------------------------
    # 3. Neuro-Taste Profile & Hedonic Satiation (Burnout) Detector
    # ------------------------------------------------------------------
    def compute_taste_profile(
        self,
        req: TasteProfileRequest,
        api_key: Optional[str] = None,
    ) -> TasteProfileResponse:
        prompt = (
            "Compute the user's multi-axis Neuro-Taste Vector (Circumplex + MUSIC + Depth), "
            "identify dopamine peak tracks (rewinds/volume spikes) and hedonic satiation "
            "burnout alerts (high play velocity + declining completion), recommend AI Synth "
            "modes, and output calibrated Next-Queue Seeds. Populate `model_used` with "
            "'gemini-4-hydrogen'.\n"
            f"Payload: {req.model_dump_json()}"
        )
        llm_res = self._call_hydrogen(
            prompt=prompt,
            response_schema=TasteProfileResponse,
            api_key=api_key,
        )
        if llm_res is not None:
            return llm_res

        by_track: dict[str, list] = defaultdict(list)
        for ev in req.telemetry_batch:
            by_track[ev.track_id].append(ev)

        history_counts = {h.track_id: h.play_count for h in req.listening_history}
        history_meta = {h.track_id: (h.title, h.artist) for h in req.listening_history}

        dopamine_peaks: list[str] = []
        burnout_alerts: list[BurnoutAlert] = []
        arousals: list[float] = []
        valences: list[float] = []

        for track_id, events in by_track.items():
            avg_comp = sum(e.completion_ratio for e in events) / len(events)
            total_rewinds = sum(e.rewind_count for e in events)
            max_vol_spike = max((e.volume_spike_delta for e in events), default=0.0)
            fast_skips = sum(
                1 for e in events if e.skip_latency_ms is not None and e.skip_latency_ms < 5000
            )
            play_velocity = float(len(events) + history_counts.get(track_id, 0))

            for e in events:
                if e.arousal is not None:
                    arousals.append(e.arousal)
                elif e.bpm is not None:
                    arousals.append(max(-1.0, min(1.0, (e.bpm - 100.0) / 50.0)))
                if e.valence is not None:
                    valences.append(e.valence)

            if (total_rewinds >= 1 or max_vol_spike >= 0.10) and avg_comp >= 0.70:
                dopamine_peaks.append(track_id)

            # Mere-Exposure Inverted-U Burnout Detection
            if (play_velocity >= 4 and avg_comp < 0.65) or (play_velocity >= 3 and fast_skips >= 1):
                satiation = round(min(1.0, 0.55 + (1.0 - avg_comp) * 0.40 + min(0.15, play_velocity * 0.02)), 3)
                title = events[0].title or history_meta.get(track_id, (track_id, "Unknown"))[0]
                artist = events[0].artist or history_meta.get(track_id, (track_id, "Unknown"))[1]
                refresh_mode = (
                    SynthMode.ACOUSTIC_UNPLUGGED
                    if events[-1].active_synth_mode != SynthMode.ACOUSTIC_UNPLUGGED.value
                    else SynthMode.LOFI_WARM_TAPE
                )
                burnout_alerts.append(
                    BurnoutAlert(
                        track_id=track_id,
                        title=title,
                        artist=artist,
                        satiation_score=satiation,
                        play_count_velocity=play_velocity,
                        avg_completion_ratio=round(avg_comp, 3),
                        recommended_refresh_mode=refresh_mode,
                        reason=(
                            f"Play velocity ({play_velocity:.0f}) with declining completion "
                            f"({avg_comp:.0%}) indicates inverted-U hedonic satiation."
                        ),
                    )
                )

        mean_arousal = round(sum(arousals) / len(arousals), 3) if arousals else 0.15
        mean_valence = round(sum(valences) / len(valences), 3) if valences else 0.10
        late_night = req.local_hour >= 21 or req.local_hour <= 4

        taste = NeuroTasteVector(
            arousal_preference=mean_arousal,
            valence_preference=mean_valence,
            depth=round(0.74 if late_night else 0.62, 3),
            mellow=round(max(0.15, min(0.95, 0.55 - mean_arousal * 0.35)), 3),
            unpretentious=0.48,
            sophisticated=round(0.70 if len(dopamine_peaks) > 0 else 0.58, 3),
            intense=round(max(0.10, min(0.95, 0.45 + mean_arousal * 0.40)), 3),
            contemporary=0.68,
            novelty_seeking=round(0.75 if burnout_alerts else 0.58, 3),
            prediction_error_tolerance=0.66,
        )

        rec_modes = (
            [SynthMode.LOFI_WARM_TAPE, SynthMode.ORCHESTRAL_EPIC, SynthMode.HIGH_FOCUS_BINAURAL]
            if late_night
            else [SynthMode.CYBERPUNK_SYNTH, SynthMode.HIGH_FOCUS_BINAURAL, SynthMode.ACOUSTIC_UNPLUGGED]
        )

        seeds = [
            NextQueueSeed(
                search_query="atmospheric progressive synth instrumental nocturnal"
                if late_night
                else "melodic kinetic electronic groove high clarity",
                target_bpm_range=(76, 94) if late_night else (112, 128),
                rationale="Calibrated to circadian window and optimal dopaminergic RPE.",
                suggested_synth_mode=rec_modes[0],
            ),
            NextQueueSeed(
                search_query="lush orchestral indie hybrid warm catharsis",
                target_bpm_range=(88, 108),
                rationale="Bridges Depth and Sophisticated preference without fatigue.",
                suggested_synth_mode=SynthMode.ORCHESTRAL_EPIC,
            ),
        ]

        circadian_summary = (
            f"Hour {req.local_hour:02d}:00 — Nocturnal decompression window; prioritizing Theta/Alpha warmth."
            if late_night
            else f"Hour {req.local_hour:02d}:00 — Active daytime window; balancing Beta/Gamma engagement."
        )

        return TasteProfileResponse(
            user_id=req.user_id,
            neuro_taste_vector=taste,
            dopamine_peak_track_ids=dopamine_peaks,
            burnout_alerts=burnout_alerts,
            recommended_synth_modes=rec_modes,
            next_queue_seeds=seeds,
            circadian_summary=circadian_summary,
            model_used=f"{self.model}-local-fallback",
        )

    # ------------------------------------------------------------------
    # 4. Cortical Brainwave State Estimator
    # ------------------------------------------------------------------
    def estimate_brainwave_state(
        self,
        req: BrainwaveStateRequest,
        api_key: Optional[str] = None,
    ) -> BrainwaveStateResponse:
        prompt = (
            "Estimate the user's probabilistic 5-band cortical vector (delta, theta, alpha, beta, "
            "gamma summing to 1.0) and entrainment_confidence from the last 5 tracks, "
            "micro-telemetry, circadian hour, and optional BLE EEG input. Populate `model_used` "
            "with 'gemini-4-hydrogen'.\n"
            f"Payload: {req.model_dump_json()}"
        )
        llm_res = self._call_hydrogen(
            prompt=prompt,
            response_schema=BrainwaveStateResponse,
            api_key=api_key,
        )
        if llm_res is not None:
            return llm_res

        # Acoustic proxy calculation from last 5 tracks
        tracks = req.recent_tracks[-5:]
        if tracks:
            avg_bpm = sum(t.bpm or 98.0 for t in tracks) / len(tracks)
            avg_arousal = sum(t.arousal for t in tracks) / len(tracks)
            avg_dissonance = sum(t.dissonance_score for t in tracks) / len(tracks)
        else:
            avg_bpm = 92.0
            avg_arousal = 0.0
            avg_dissonance = 0.2

        scores = {
            "delta": max(0.05, 0.55 - max(0.0, (avg_bpm - 65.0) / 80.0)),
            "theta": max(0.08, 0.50 - abs(avg_bpm - 76.0) / 65.0 + avg_dissonance * 0.12),
            "alpha": max(0.08, 0.52 - abs(avg_bpm - 90.0) / 65.0),
            "beta": max(0.06, 0.15 + max(0.0, (avg_bpm - 95.0) / 70.0) + max(0.0, avg_arousal) * 0.25),
            "gamma": max(0.05, 0.12 + max(0.0, avg_arousal) * 0.20 + avg_dissonance * 0.15),
        }

        # Circadian bias
        if req.local_hour >= 22 or req.local_hour <= 4:
            scores["delta"] += 0.12
            scores["theta"] += 0.14
        elif 9 <= req.local_hour <= 17:
            scores["beta"] += 0.10
            scores["gamma"] += 0.06

        # Fuse BLE EEG if connected with valid signal quality
        estimation_mode = "Acoustic Proxy Mode"
        confidence = round(min(0.82, 0.48 + len(tracks) * 0.06), 3)

        if req.ble_eeg and req.ble_eeg.signal_quality >= 0.4:
            eeg_total = (
                req.ble_eeg.delta_power
                + req.ble_eeg.theta_power
                + req.ble_eeg.alpha_power
                + req.ble_eeg.beta_power
                + req.ble_eeg.gamma_power
            )
            if eeg_total > 0:
                proxy_total = sum(scores.values())
                eeg_map = {
                    "delta": req.ble_eeg.delta_power / eeg_total,
                    "theta": req.ble_eeg.theta_power / eeg_total,
                    "alpha": req.ble_eeg.alpha_power / eeg_total,
                    "beta": req.ble_eeg.beta_power / eeg_total,
                    "gamma": req.ble_eeg.gamma_power / eeg_total,
                }
                for band in scores:
                    scores[band] = 0.80 * eeg_map[band] + 0.20 * (scores[band] / proxy_total)
                estimation_mode = "Live EEG Closed-Loop Mode"
                confidence = round(min(0.98, 0.72 + req.ble_eeg.signal_quality * 0.25), 3)

        bands = BrainwaveVector(**scores)
        dominant = bands.dominant_band()
        state_labels = {
            BrainwaveBand.DELTA: "Deep Somatic Relaxation",
            BrainwaveBand.THETA: "Reflective Creative Drift",
            BrainwaveBand.ALPHA: "Calm Focused Clarity",
            BrainwaveBand.BETA: "Active Kinetic Engagement",
            BrainwaveBand.GAMMA: "High-Complexity Hyper-Binding",
        }

        return BrainwaveStateResponse(
            bands=bands,
            dominant_band=dominant,
            entrainment_confidence=confidence,
            estimation_mode=estimation_mode,
            estimated_cognitive_state=state_labels[dominant],
            model_used=f"{self.model}-local-fallback",
        )

    # ------------------------------------------------------------------
    # 5. Autonomous Iso-Principle Mood Steering Controller
    # ------------------------------------------------------------------
    def steer_next(
        self,
        req: SteerNextRequest,
        api_key: Optional[str] = None,
    ) -> SteerNextResponse:
        prompt = (
            "Act as the autonomous Iso-Principle Mood Controller. Produce a smooth multi-step "
            "transition (+/-8 to +/-15 BPM bridge per step) from the user's current state to the "
            "target Unique Feel. Enforce 0.5 <= entrainment_hz <= 40.0 and "
            "-24.0 <= entrainment_mix_db <= -18.0. Populate `model_used` with 'gemini-4-hydrogen'.\n"
            f"Payload: {req.model_dump_json()}"
        )
        llm_res = self._call_hydrogen(
            prompt=prompt,
            response_schema=SteerNextResponse,
            api_key=api_key,
        )
        if llm_res is not None:
            return llm_res

        resolved_feel = req.target_feel
        if resolved_feel == UniqueFeelTarget.SURPRISE_ME.value or resolved_feel not in UNIQUE_FEEL_BLUEPRINTS:
            dom = req.current_bands.dominant_band()
            surprise_map = {
                BrainwaveBand.BETA: UniqueFeelTarget.COSMIC_AWE.value,
                BrainwaveBand.ALPHA: UniqueFeelTarget.ELECTRIC_CATHARSIS.value,
                BrainwaveBand.DELTA: UniqueFeelTarget.TWILIGHT_FOCUS.value,
                BrainwaveBand.THETA: UniqueFeelTarget.HYPER_FLOW.value,
                BrainwaveBand.GAMMA: UniqueFeelTarget.LUCID_NOSTALGIA.value,
            }
            resolved_feel = surprise_map[dom]

        bp = UNIQUE_FEEL_BLUEPRINTS[resolved_feel]
        target_bpm: float = bp["target_bpm"]
        target_hz: float = bp["hz"]
        target_mix_db: float = bp["mix_db"]
        target_preset: SynthMode = bp["preset"]
        entrainment_mode = (
            EntrainmentMode.BINAURAL if req.headphones_connected else EntrainmentMode.ISOCHRONIC
        )

        # Estimate current dominant Hz
        band_center_hz = {
            BrainwaveBand.DELTA: 2.5,
            BrainwaveBand.THETA: 6.0,
            BrainwaveBand.ALPHA: 10.0,
            BrainwaveBand.BETA: 18.0,
            BrainwaveBand.GAMMA: 38.0,
        }
        start_hz = band_center_hz[req.current_bands.dominant_band()]

        steps: list[TransitionStep] = []
        running_bpm = req.current_bpm
        for idx in range(1, req.steps_count + 1):
            frac = idx / req.steps_count
            diff = target_bpm - running_bpm
            # Enforce +/-8 to +/-15 BPM Iso-Principle bridge per step when moving significantly
            if abs(diff) > 15.0:
                step_delta = 12.0 if diff > 0 else -12.0
            elif abs(diff) > 8.0:
                step_delta = diff
            else:
                step_delta = diff
            step_bpm = round(max(45.0, min(200.0, running_bpm + step_delta)), 1)
            step_hz = round(max(0.5, min(40.0, start_hz + (target_hz - start_hz) * frac)), 2)
            step_mix = round(max(-24.0, min(-18.0, target_mix_db - (1.0 - frac) * 1.5)), 1)

            if idx == 1 and req.steps_count > 1:
                step_preset = SynthMode.LOFI_WARM_TAPE if target_bpm < req.current_bpm else SynthMode.HIGH_FOCUS_BINAURAL
                note = "Iso-Match & gentle pivot within ±12 BPM to avoid prediction-error rejection."
            elif idx < req.steps_count:
                step_preset = target_preset
                note = "Transitional entrainment bridge aligning cortical rhythm toward target band."
            else:
                step_preset = target_preset
                note = f"Target lock onto {resolved_feel} at {step_hz} Hz ({entrainment_mode.value})."

            artist_anchor = f"{req.current_track_artist} vibe " if req.current_track_artist and idx == 1 else ""
            query = f"{artist_anchor}{bp['query_tags']} {int(round(step_bpm))} bpm".strip()

            steps.append(
                TransitionStep(
                    step_index=idx,
                    youtube_music_query=query,
                    target_bpm=step_bpm,
                    bpm_delta_from_current=round(step_bpm - running_bpm, 1),
                    target_synth_preset=step_preset,
                    entrainment_hz=step_hz,
                    entrainment_mix_db=step_mix,
                    entrainment_mode=entrainment_mode,
                    iso_phase_note=note,
                )
            )
            running_bpm = step_bpm

        first = steps[0]
        return SteerNextResponse(
            resolved_target_feel=resolved_feel,
            target_bands=bp["bands"],
            immediate_next_query=first.youtube_music_query,
            immediate_synth_preset=first.target_synth_preset,
            immediate_entrainment_hz=first.entrainment_hz,
            immediate_entrainment_mix_db=first.entrainment_mix_db,
            recommended_entrainment_mode=entrainment_mode,
            transition_steps=steps,
            iso_principle_rationale=(
                f"Iso-Principle trajectory from {req.current_bands.dominant_band().value} "
                f"({req.current_bpm:.0f} BPM) to {resolved_feel} ({target_bpm:.0f} BPM, {target_hz} Hz) "
                f"in {req.steps_count} smooth steps."
            ),
            model_used=f"{self.model}-local-fallback",
        )

    # ------------------------------------------------------------------
    # 6. Cloud GPU Remix Hook / Local DSP Fallback
    # ------------------------------------------------------------------
    async def synth_remix(
        self,
        req: SynthRemixRequest,
        header_colab_url: Optional[str] = None,
    ) -> SynthRemixResponse:
        dsp_params = PRESET_DSP_MAP[req.target_mode].model_copy(deep=True)
        worker_url = (
            req.colab_worker_url
            or header_colab_url
            or os.getenv("COLAB_REMIX_WORKER_URL", "").strip()
            or None
        )

        if worker_url:
            endpoint = f"{worker_url.rstrip('/')}/remix"
            try:
                async with httpx.AsyncClient(timeout=20.0) as client:
                    resp = await client.post(
                        endpoint,
                        json={
                            "track_id": req.track_id,
                            "title": req.title,
                            "artist": req.artist,
                            "target_mode": req.target_mode.value,
                            "target_instruments": req.target_instruments,
                            "audio_url": req.audio_url,
                            "bpm": req.bpm,
                        },
                    )
                    resp.raise_for_status()
                    payload = resp.json()
                    return SynthRemixResponse(
                        track_id=req.track_id,
                        execution_target="cloud_gpu_worker",
                        status=payload.get("status", "completed"),
                        remixed_audio_url=payload.get("remixed_audio_url"),
                        local_dsp_params=dsp_params,
                        worker_message=payload.get(
                            "message",
                            "HTDemucs + MusicGen-Melody cloud GPU re-instrumentation completed.",
                        ),
                    )
            except Exception as exc:
                logger.warning("Colab GPU worker unreachable (%s); returning local DSP params.", exc)
                return SynthRemixResponse(
                    track_id=req.track_id,
                    execution_target="local_dsp_fallback",
                    status="fallback_ready",
                    remixed_audio_url=None,
                    local_dsp_params=dsp_params,
                    worker_message=(
                        f"Cloud GPU worker unreachable ({exc.__class__.__name__}); "
                        f"applied local Snapdragon QNN/DSP parameters for {req.target_mode.value}."
                    ),
                )

        return SynthRemixResponse(
            track_id=req.track_id,
            execution_target="local_dsp_fallback",
            status="ready",
            remixed_audio_url=None,
            local_dsp_params=dsp_params,
            worker_message=(
                f"No Colab GPU worker configured; returning calibrated local DSP parameters "
                f"for {req.target_mode.value}."
            ),
        )

    # ------------------------------------------------------------------
    # Helpers
    # ------------------------------------------------------------------
    @staticmethod
    def _infer_bpm_from_genres(genres: list[str]) -> float:
        joined = " ".join(genres).lower()
        if any(k in joined for k in ("ambient", "drone", "sleep")):
            return 64.0
        if any(k in joined for k in ("lofi", "lo-fi", "chill", "r&b")):
            return 78.0
        if any(k in joined for k in ("techno", "dnb", "drum and bass", "metal", "synthwave")):
            return 132.0
        if any(k in joined for k in ("house", "edm", "dance", "pop")):
            return 122.0
        return 104.0

    @staticmethod
    def _bpm_to_band(bpm: float) -> BrainwaveBand:
        if bpm < 68.0:
            return BrainwaveBand.DELTA
        if bpm < 84.0:
            return BrainwaveBand.THETA
        if bpm < 110.0:
            return BrainwaveBand.ALPHA
        if bpm < 134.0:
            return BrainwaveBand.BETA
        return BrainwaveBand.GAMMA

    @staticmethod
    def _infer_instrumentation(genres: list[str], vocal_ratio: Optional[float]) -> list[str]:
        joined = " ".join(genres).lower()
        instruments: list[str] = []
        if vocal_ratio is None or vocal_ratio >= 0.2:
            instruments.append("vocals")
        if any(k in joined for k in ("synth", "electronic", "cyberpunk", "pop")):
            instruments.extend(["analog_synth", "drum_machine", "sub_bass"])
        elif any(k in joined for k in ("orchestral", "classical", "cinematic")):
            instruments.extend(["strings", "brass", "timpani", "piano"])
        else:
            instruments.extend(["electric_guitar", "bass_guitar", "acoustic_drums", "keys"])
        return instruments
