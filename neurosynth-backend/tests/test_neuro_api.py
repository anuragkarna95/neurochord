"""Comprehensive tests for NeuroChord FastAPI backend endpoints and neuro-rubric invariants."""

from __future__ import annotations

import math

from fastapi.testclient import TestClient

from app.main import app
from app.rubric import NEURO_SYSTEM_RUBRIC, estimate_rubric_tokens
from app.schemas import (
    AnalyzeTrackResponse,
    BrainwaveStateResponse,
    SentimentResponse,
    SteerNextResponse,
    SynthRemixResponse,
    TasteProfileResponse,
)

client = TestClient(app)


def test_health_and_prefix_cache_rubric_exceeds_4096_tokens() -> None:
    resp = client.get("/health")
    assert resp.status_code == 200
    body = resp.json()
    assert body["status"] == "ok"
    assert body["model"] == "gemini-4-hydrogen"
    assert body["prefix_cache_eligible"] is True
    assert estimate_rubric_tokens() > 4096
    assert "ITPRA" in NEURO_SYSTEM_RUBRIC
    assert "Iso-Principle" in NEURO_SYSTEM_RUBRIC
    assert "Mere-Exposure" in NEURO_SYSTEM_RUBRIC or "MERE-EXPOSURE" in NEURO_SYSTEM_RUBRIC


def test_analyze_track_structured_schema() -> None:
    payload = {
        "track_id": "yt_abc123",
        "title": "Midnight City",
        "artist": "M83",
        "duration_sec": 244.0,
        "genres": ["synthwave", "dream pop"],
        "automix_bpm": 105.0,
        "automix_key": "F# minor",
        "vocal_activity_ratio": 0.62,
    }
    resp = client.post("/v1/neuro/analyze-track", json=payload)
    assert resp.status_code == 200
    parsed = AnalyzeTrackResponse.model_validate(resp.json())
    assert parsed.track_id == "yt_abc123"
    assert parsed.mode == "minor"
    assert parsed.bpm == 105.0
    assert -1.0 <= parsed.arousal <= 1.0
    assert -1.0 <= parsed.valence <= 1.0
    assert len(parsed.dopamine_hooks) >= 2


def test_sentiment_fusion_detects_lyric_sound_dissonance() -> None:
    # Upbeat 130 BPM C-major pop paired with dark/sad lyrics -> high dissonance_score
    payload = {
        "track_id": "yt_diss_01",
        "title": "Dancing Through Tears",
        "artist": "Neon Pulse",
        "synced_lyrics": (
            "[00:10.00] I cry alone in the empty cold room\n"
            "[00:20.00] Broken heart and tears fade into the void\n"
            "[00:35.00] Goodbye forever I am lost and hurt\n"
        ),
        "automix_bpm": 130.0,
        "automix_key": "C major",
        "recent_telemetry": [
            {
                "track_id": "yt_diss_01",
                "timestamp_ms": 1700000000000,
                "hour_of_day": 22,
                "completion_ratio": 0.94,
                "rewind_count": 2,
                "volume_spike_delta": 0.12,
            }
        ],
    }
    resp = client.post("/v1/neuro/sentiment", json=payload)
    assert resp.status_code == 200
    parsed = SentimentResponse.model_validate(resp.json())
    assert parsed.dissonance_score >= 0.55
    assert parsed.pill_label == "Bittersweet"
    assert parsed.lyrical_sentiment.polarity < 0.0
    assert parsed.acoustic_sentiment.valence > 0.0
    assert 0.5 <= parsed.iso_synth_directive.target_entrainment_hz <= 40.0
    assert -24.0 <= parsed.iso_synth_directive.entrainment_mix_db <= -18.0


def test_taste_profile_detects_dopamine_peaks_and_burnout() -> None:
    payload = {
        "user_id": "anurag",
        "local_hour": 23,
        "listening_history": [
            {
                "source": "youtube_music",
                "track_id": "burnout_track",
                "title": "Overplayed Hit",
                "artist": "Pop Star",
                "play_count": 12,
            },
            {
                "source": "lastfm",
                "track_id": "peak_track",
                "title": "Frisson Anthem",
                "artist": "Cinematic Duo",
                "play_count": 3,
            },
        ],
        "telemetry_batch": [
            {
                "track_id": "burnout_track",
                "title": "Overplayed Hit",
                "artist": "Pop Star",
                "timestamp_ms": 1700000001000,
                "hour_of_day": 23,
                "completion_ratio": 0.25,
                "skip_latency_ms": 3800,
                "bpm": 124.0,
            },
            {
                "track_id": "burnout_track",
                "title": "Overplayed Hit",
                "artist": "Pop Star",
                "timestamp_ms": 1700000009000,
                "hour_of_day": 23,
                "completion_ratio": 0.35,
                "skip_latency_ms": 18000,
                "bpm": 124.0,
            },
            {
                "track_id": "peak_track",
                "title": "Frisson Anthem",
                "artist": "Cinematic Duo",
                "timestamp_ms": 1700000020000,
                "hour_of_day": 23,
                "completion_ratio": 0.98,
                "rewind_count": 3,
                "volume_spike_delta": 0.18,
                "bpm": 86.0,
            },
        ],
    }
    resp = client.post("/v1/neuro/taste-profile", json=payload)
    assert resp.status_code == 200
    parsed = TasteProfileResponse.model_validate(resp.json())
    assert "peak_track" in parsed.dopamine_peak_track_ids
    assert any(a.track_id == "burnout_track" for a in parsed.burnout_alerts)
    assert len(parsed.recommended_synth_modes) >= 1
    assert len(parsed.next_queue_seeds) >= 1


def test_brainwave_state_proxy_and_live_eeg_modes() -> None:
    # Acoustic Proxy Mode
    proxy_payload = {
        "recent_tracks": [
            {"track_id": f"t{i}", "title": f"Track {i}", "artist": "Artist", "bpm": 74.0, "arousal": -0.35, "valence": 0.1}
            for i in range(5)
        ],
        "local_hour": 23,
    }
    resp_proxy = client.post("/v1/neuro/brainwave-state", json=proxy_payload)
    assert resp_proxy.status_code == 200
    parsed_proxy = BrainwaveStateResponse.model_validate(resp_proxy.json())
    total_proxy = (
        parsed_proxy.bands.delta
        + parsed_proxy.bands.theta
        + parsed_proxy.bands.alpha
        + parsed_proxy.bands.beta
        + parsed_proxy.bands.gamma
    )
    assert math.isclose(total_proxy, 1.0, abs_tol=1e-2)
    assert parsed_proxy.estimation_mode == "Acoustic Proxy Mode"

    # Live EEG Closed-Loop Mode
    eeg_payload = {
        **proxy_payload,
        "ble_eeg": {
            "device_name": "Muse-S-BLE",
            "signal_quality": 0.92,
            "delta_power": 0.05,
            "theta_power": 0.10,
            "alpha_power": 0.15,
            "beta_power": 0.20,
            "gamma_power": 0.50,
        },
    }
    resp_eeg = client.post("/v1/neuro/brainwave-state", json=eeg_payload)
    assert resp_eeg.status_code == 200
    parsed_eeg = BrainwaveStateResponse.model_validate(resp_eeg.json())
    assert parsed_eeg.estimation_mode == "Live EEG Closed-Loop Mode"
    assert parsed_eeg.dominant_band.value == "gamma"
    assert parsed_eeg.entrainment_confidence > parsed_proxy.entrainment_confidence


def test_steer_next_iso_principle_bridge_and_bounds() -> None:
    payload = {
        "current_bands": {"delta": 0.05, "theta": 0.10, "alpha": 0.15, "beta": 0.55, "gamma": 0.15},
        "current_mood": "Stressed Kinetic",
        "current_bpm": 136.0,
        "current_track_artist": "Daft Punk",
        "target_feel": "Lucid Nostalgia",
        "headphones_connected": True,
        "steps_count": 3,
    }
    resp = client.post("/v1/neuro/steer-next", json=payload)
    assert resp.status_code == 200
    parsed = SteerNextResponse.model_validate(resp.json())
    assert parsed.resolved_target_feel == "Lucid Nostalgia"
    assert parsed.recommended_entrainment_mode.value == "binaural"
    assert len(parsed.transition_steps) == 3

    # Verify Iso-Principle step-wise BPM bridge (never abrupt >15 BPM jump)
    for step in parsed.transition_steps:
        assert abs(step.bpm_delta_from_current) <= 15.0
        assert 0.5 <= step.entrainment_hz <= 40.0
        assert -24.0 <= step.entrainment_mix_db <= -18.0

    # Verify speaker fallback selects isochronic mode
    speaker_payload = {**payload, "headphones_connected": False, "target_feel": "Surprise Me"}
    resp_spk = client.post("/v1/neuro/steer-next", json=speaker_payload)
    assert resp_spk.status_code == 200
    parsed_spk = SteerNextResponse.model_validate(resp_spk.json())
    assert parsed_spk.recommended_entrainment_mode.value == "isochronic"
    assert parsed_spk.resolved_target_feel != "Surprise Me"


def test_synth_remix_local_dsp_fallback() -> None:
    payload = {
        "track_id": "yt_remix_1",
        "title": "Time",
        "artist": "Hans Zimmer",
        "target_mode": "Orchestral Epic",
        "target_instruments": ["strings", "brass"],
        "bpm": 90.0,
    }
    resp = client.post("/v1/synth/remix", json=payload)
    assert resp.status_code == 200
    parsed = SynthRemixResponse.model_validate(resp.json())
    assert parsed.execution_target == "local_dsp_fallback"
    assert parsed.local_dsp_params.preset.value == "Orchestral Epic"
    assert parsed.local_dsp_params.stem_gains.other > 1.0
