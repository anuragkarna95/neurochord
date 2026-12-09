"""Zero-Cold-Start Corpus Backfill & Continuous Deep Analysis Bus (SQLite-backed)."""

from __future__ import annotations

import json
import sqlite3
import time
from pathlib import Path
from typing import Any, Optional


class ContinuousAnalysisBus:
    """Logs deep multi-layer listening telemetry, hardware profiles, and `swipes_to_accept`."""

    def __init__(self, db_path: str | Path = "data/neuro_analytics.db") -> None:
        self.db_path = Path(db_path)
        self.db_path.parent.mkdir(parents=True, exist_ok=True)
        self._init_db()

    def _connect(self) -> sqlite3.Connection:
        conn = sqlite3.connect(self.db_path)
        conn.row_factory = sqlite3.Row
        return conn

    def _init_db(self) -> None:
        with self._connect() as conn:
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS listening_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    track_id TEXT NOT NULL,
                    title TEXT,
                    artist TEXT,
                    genre TEXT,
                    bpm REAL,
                    musical_key TEXT,
                    spectral_flux REAL DEFAULT 0.5,
                    vocal_density REAL DEFAULT 0.5,
                    dissonance_score REAL DEFAULT 0.2,
                    burnout_slope REAL DEFAULT 0.0,
                    completion_ratio REAL DEFAULT 0.85,
                    skip_latency_ms INTEGER,
                    swipes_to_accept INTEGER DEFAULT 0,
                    hardware_profile_json TEXT,
                    timestamp_ms INTEGER NOT NULL
                )
                """
            )
            conn.execute(
                """
                CREATE TABLE IF NOT EXISTS corpus_tracks (
                    track_id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    artist TEXT NOT NULL,
                    genre TEXT DEFAULT 'unknown',
                    play_count INTEGER DEFAULT 1,
                    liked INTEGER DEFAULT 0,
                    bpm REAL DEFAULT 104.0,
                    musical_key TEXT DEFAULT 'A minor',
                    arousal REAL DEFAULT 0.0,
                    valence REAL DEFAULT 0.0,
                    synced_lyrics TEXT,
                    updated_at_ms INTEGER NOT NULL
                )
                """
            )

    def backfill_corpus(self, items: list[dict[str, Any]]) -> dict[str, Any]:
        """Warm-starts local corpus from existing BitChord Room history + YTM library."""
        now_ms = int(time.time() * 1000)
        inserted = 0
        genre_counts: dict[str, int] = {}
        with self._connect() as conn:
            for item in items:
                genre = (item.get("genre") or "indie").strip().lower()
                genre_counts[genre] = genre_counts.get(genre, 0) + 1
                conn.execute(
                    """
                    INSERT INTO corpus_tracks (
                        track_id, title, artist, genre, play_count, liked,
                        bpm, musical_key, arousal, valence, synced_lyrics, updated_at_ms
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT(track_id) DO UPDATE SET
                        play_count = MAX(corpus_tracks.play_count, excluded.play_count),
                        liked = MAX(corpus_tracks.liked, excluded.liked),
                        bpm = COALESCE(excluded.bpm, corpus_tracks.bpm),
                        updated_at_ms = excluded.updated_at_ms
                    """,
                    (
                        item["track_id"],
                        item.get("title", "Unknown"),
                        item.get("artist", "Unknown"),
                        genre,
                        int(item.get("play_count", 1)),
                        1 if item.get("liked", False) else 0,
                        float(item.get("bpm") or 104.0),
                        item.get("musical_key") or "A minor",
                        float(item.get("arousal") or 0.0),
                        float(item.get("valence") or 0.0),
                        item.get("synced_lyrics"),
                        now_ms,
                    ),
                )
                inserted += 1
        return {
            "backfilled_count": inserted,
            "top_genres": sorted(genre_counts.keys(), key=lambda g: genre_counts[g], reverse=True)[:5],
            "cold_start_eliminated": inserted > 0,
        }

    def log_event(
        self,
        track_id: str,
        title: str = "",
        artist: str = "",
        genre: str = "unknown",
        bpm: float = 104.0,
        musical_key: str = "A minor",
        spectral_flux: float = 0.5,
        vocal_density: float = 0.5,
        dissonance_score: float = 0.2,
        burnout_slope: float = 0.0,
        completion_ratio: float = 0.85,
        skip_latency_ms: Optional[int] = None,
        swipes_to_accept: int = 0,
        hardware_profile: Optional[dict[str, Any]] = None,
    ) -> dict[str, Any]:
        now_ms = int(time.time() * 1000)
        with self._connect() as conn:
            conn.execute(
                """
                INSERT INTO listening_events (
                    track_id, title, artist, genre, bpm, musical_key,
                    spectral_flux, vocal_density, dissonance_score, burnout_slope,
                    completion_ratio, skip_latency_ms, swipes_to_accept,
                    hardware_profile_json, timestamp_ms
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (
                    track_id,
                    title,
                    artist,
                    genre,
                    bpm,
                    musical_key,
                    spectral_flux,
                    vocal_density,
                    dissonance_score,
                    burnout_slope,
                    completion_ratio,
                    skip_latency_ms,
                    max(0, int(swipes_to_accept)),
                    json.dumps(hardware_profile or {}),
                    now_ms,
                ),
            )
        return self.frustration_summary()

    def frustration_summary(self, window: int = 20) -> dict[str, Any]:
        """Computes rolling user frustration metrics driven by `swipes_to_accept` & <15s skips."""
        with self._connect() as conn:
            rows = conn.execute(
                """
                SELECT swipes_to_accept, skip_latency_ms, completion_ratio
                FROM listening_events
                ORDER BY id DESC
                LIMIT ?
                """,
                (window,),
            ).fetchall()

        if not rows:
            return {
                "avg_swipes_to_accept": 0.0,
                "fast_skip_rate": 0.0,
                "frustration_score": 0.0,
                "sample_count": 0,
            }

        avg_swipes = sum(r["swipes_to_accept"] for r in rows) / len(rows)
        fast_skips = sum(
            1 for r in rows if r["skip_latency_ms"] is not None and r["skip_latency_ms"] < 15_000
        )
        fast_skip_rate = fast_skips / len(rows)
        frustration = min(1.0, (avg_swipes / 4.0) * 0.60 + fast_skip_rate * 0.40)
        return {
            "avg_swipes_to_accept": round(avg_swipes, 3),
            "fast_skip_rate": round(fast_skip_rate, 3),
            "frustration_score": round(frustration, 3),
            "sample_count": len(rows),
        }

    def get_corpus_tracks(self, limit: int = 50) -> list[dict[str, Any]]:
        with self._connect() as conn:
            rows = conn.execute(
                "SELECT * FROM corpus_tracks ORDER BY liked DESC, play_count DESC LIMIT ?",
                (limit,),
            ).fetchall()
        return [dict(r) for r in rows]
