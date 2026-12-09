"""Tests for NeuroChord v2.0 backend: backfill, JEPA/VQ-VAE/Ensemble/TTT, PyTorch agents, Tri-Pool & Narada."""

from __future__ import annotations

from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)


def test_corpus_backfill_and_unsupervised_warm_start() -> None:
    payload = {
        "tracks": [
            {
                "track_id": "bf_1",
                "title": "Nights",
                "artist": "Frank Ocean",
                "genre": "indie r&b",
                "play_count": 14,
                "liked": True,
                "bpm": 90.0,
                "arousal": 0.1,
                "valence": 0.2,
            },
            {
                "track_id": "bf_2",
                "title": "Resonance",
                "artist": "HOME",
                "genre": "synthwave",
                "play_count": 9,
                "liked": True,
                "bpm": 100.0,
                "arousal": -0.1,
                "valence": 0.35,
            },
        ]
    }
    resp = client.post("/v1/neuro/backfill", json=payload)
    assert resp.status_code == 200
    body = resp.json()
    assert body["backfilled_count"] == 2
    assert body["cold_start_eliminated"] is True
    assert body["unsupervised_warm_start"] is not None
    assert 0 <= body["unsupervised_warm_start"]["regime_id"] < 32


def test_swipe_feedback_applies_frustration_penalty_to_skip_gru() -> None:
    payload = {
        "track_id": "sw_1",
        "title": "Skipped Track",
        "artist": "Test Artist",
        "bpm": 132.0,
        "completion_ratio": 0.12,
        "skip_latency_ms": 4200,
        "swipes_to_accept": 3,
        "hardware_profile": {"output_type": "USB_DAC", "dac_name": "Audiocular CX31993"},
    }
    resp = client.post("/v1/neuro/swipe-feedback", json=payload)
    assert resp.status_code == 200
    body = resp.json()
    assert body["frustration"]["frustration_score"] > 0.0
    assert body["skip_gru_update"]["status"] == "trained"
    assert body["skip_gru_update"]["frustration_penalty"] > 1.0
    assert body["unsupervised_state"]["ttt_adaptation_steps"] >= 1


def test_tri_pool_next_deck_returns_5_ordered_cards() -> None:
    payload = {
        "current_bpm": 108.0,
        "current_artist": "Tame Impala",
        "current_mood": "Dreamy",
        "target_feel": "Lucid Nostalgia",
        "liked_genres": ["Indie Acoustic", "Dark Synthwave", "Hindi Melodic"],
        "hardware_profile": {"output_type": "USB_DAC"},
    }
    resp = client.post("/v1/neuro/next-deck", json=payload)
    assert resp.status_code == 200
    body = resp.json()
    assert body["playlist_name"] == "NeuroStream"
    assert len(body["cards"]) == 5
    assert body["cards"][0]["card_index"] == 0
    assert body["t_plus_2_lookahead"]
    assert body["mode"] in ("EXPLOIT", "ACTIVE_PROBE")


def test_pytorch_agent_lifecycle_spawn_train_query_dispose() -> None:
    # List 4 permanent agents
    r_list = client.post("/v1/neuro/agents/manage", json={"action": "list"})
    assert r_list.status_code == 200
    names = {a["name"] for a in r_list.json()["agents"]}
    assert {"skip_gru", "eeg_cnn", "burnout_mlp", "dsp_tuner_mlp"}.issubset(names)

    # Spawn ephemeral specialist
    r_spawn = client.post(
        "/v1/neuro/agents/manage",
        json={"action": "spawn", "name": "test_ephemeral_jazz", "purpose": "Late-night jazz focus"},
    )
    assert r_spawn.status_code == 200
    assert r_spawn.json()["status"] in ("spawned", "exists")

    # Train & query
    r_train = client.post(
        "/v1/neuro/agents/manage",
        json={"action": "train", "name": "test_ephemeral_jazz", "swipes_to_accept": 1, "completion_ratio": 0.9},
    )
    assert r_train.status_code == 200
    assert r_train.json()["status"] == "trained"

    r_query = client.post("/v1/neuro/agents/manage", json={"action": "query"})
    assert r_query.status_code == 200
    assert "test_ephemeral_jazz" in r_query.json()["predictions"]

    # Dispose ephemeral specialist (and verify permanent agent is protected)
    r_disp = client.post("/v1/neuro/agents/manage", json={"action": "dispose", "name": "test_ephemeral_jazz"})
    assert r_disp.status_code == 200
    assert r_disp.json()["status"] == "disposed"

    r_prot = client.post("/v1/neuro/agents/manage", json={"action": "dispose", "name": "skip_gru"})
    assert r_prot.status_code == 200
    assert r_prot.json()["status"] == "protected"


def test_narada_stream_executes_hardware_and_atmos_tool_calls() -> None:
    resp = client.post(
        "/v1/narada/stream",
        json={
            "message": "Tune my KZ Castor Pro on UUDD with bit-perfect mode",
            "screen_context": {
                "current_screen": "NowPlaying",
                "track_title": "Let It Happen",
                "hardware_profile": {"dac_name": "Audiocular CX31993"},
            },
        },
    )
    assert resp.status_code == 200
    body = resp.json()
    assert len(body["actions"]) == 1
    assert body["actions"][0]["tool_name"] == "set_hardware_profile"
    assert body["actions"][0]["arguments"]["castor_switch_mode"] == "UUDD"
    assert body["actions"][0]["arguments"]["bit_perfect"] is True
    assert len(body["agent_traces"]) >= 1


def test_neuroforge_best_of_n_reranking_and_feed() -> None:
    gen_resp = client.post(
        "/v1/neuroforge/generate",
        json={
            "vibe_seed": "Twilight Castor Pro Drift",
            "target_bpm": 88.0,
            "musical_key": "F minor",
            "brainwave_band": "theta",
            "regime_id": 7,
            "hardware_profile": {"output_type": "USB_DAC", "dac_name": "Audiocular CX31993", "iem_model": "KZ_CASTOR_PRO"},
            "n_candidates": 3,
        },
    )
    assert gen_resp.status_code == 200
    body = gen_resp.json()
    assert body["candidates_evaluated"] == 3
    assert body["rejected_count"] == 2
    assert body["persisted_only_top_1"] is True
    winner_id = body["winner"]["candidate_id"]
    assert 0.0 <= body["winner"]["taste_match_score"] <= 100.0

    feed = client.get("/v1/neuroforge/feed")
    assert feed.status_code == 200
    assert any(t["track_id"] == winner_id for t in feed.json()["tracks"])

    fb = client.post("/v1/neuroforge/feedback", json={"track_id": winner_id, "liked": True, "completion_ratio": 0.96})
    assert fb.status_code == 200
    assert fb.json()["skip_gru_update"]["status"] == "trained"


def test_merged_stream_replan_and_sft_jsonl_export() -> None:
    ms = client.post("/v1/neuro/merged-stream", json={"current_bpm": 112.0, "target_feel": "Cosmic Awe"})
    assert ms.status_code == 200
    assert ms.json()["playlist_name"] == "NeuroStream"

    rp = client.post("/v1/neuro/replan", json={"skipped_track_id": "skip_99", "skip_latency_ms": 3200, "current_bpm": 128.0})
    assert rp.status_code == 200
    assert rp.json()["replanned"] is True
    assert rp.json()["mode"] == "ACTIVE_PROBE"

    sft = client.get("/v1/neuro/export-sft-jsonl")
    assert sft.status_code == 200
