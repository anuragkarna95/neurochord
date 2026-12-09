"""Tri-Pool Hidden Backend -> Single Unified NeuroStream Playlist & 5-Card Horizontal Play-Next Deck.

Maintains 3 hidden backend pools (`anchor_pool`, `trajectory_pool`, `probe_pool`), dynamically
merged into ONE unified playlist (*NeuroStream*) on the frontend with intelligent lookahead for
Next (`t+1`) and Next-to-Next (`t+2`), plus the 5-card Horizontal Play-Next Candidate Deck
ordered by predicted acceptance probability to minimize `swipes_to_accept`.
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any


@dataclass
class NextDeckCard:
    card_index: int
    pool_source: str
    vibe_tag: str
    genre_label: str
    youtube_music_query: str
    predicted_acceptance: float
    target_bpm: float
    recommended_synth_preset: str
    entrainment_hz: float
    t_plus_2_lookahead_query: str


class TriPoolPlaylistMerger:
    """Merges `anchor_pool`, `trajectory_pool`, and `probe_pool` into NeuroStream + 5-card Play-Next Deck."""

    def build_next_deck(
        self,
        current_bpm: float = 104.0,
        current_artist: str | None = None,
        current_mood: str = "Balanced",
        target_feel: str = "Lucid Nostalgia",
        epistemic_uncertainty: float = 0.04,
        mode: str = "EXPLOIT",
        liked_genres: list[str] | None = None,
        skip_gru_acceptance: float = 0.82,
    ) -> dict[str, Any]:
        genres = liked_genres or ["Indie Acoustic", "Dark Synthwave", "Hindi Melodic", "Ambient Electronic"]
        anchor_artist = f"{current_artist} " if current_artist else ""

        # Hidden Tri-Pool candidate generation
        anchor_pool = [
            {
                "pool": "anchor_pool",
                "genre": genres[0] if len(genres) > 0 else "Indie Acoustic",
                "vibe": f"{current_mood} • High Familiarity",
                "query": f"{anchor_artist}{target_feel.lower()} {int(round(current_bpm))} bpm",
                "bpm": round(current_bpm, 1),
                "preset": "Studio Clarity",
                "hz": 10.0,
                "base_prob": min(0.96, max(0.65, skip_gru_acceptance + 0.08)),
                "t2": f"{target_feel.lower()} smooth continuation {int(round(current_bpm - 4))} bpm",
            },
            {
                "pool": "anchor_pool",
                "genre": genres[0] if len(genres) > 0 else "Indie Acoustic",
                "vibe": "Indie Acoustic • Warm",
                "query": f"indie acoustic warm vocals {int(round(max(72.0, current_bpm - 10)))} bpm",
                "bpm": round(max(72.0, current_bpm - 10), 1),
                "preset": "Acoustic Unplugged",
                "hz": 8.5,
                "base_prob": 0.81,
                "t2": "acoustic fingerstyle indie chill continuation",
            },
        ]

        trajectory_pool = [
            {
                "pool": "trajectory_pool",
                "genre": genres[1] if len(genres) > 1 else "Dark Synthwave",
                "vibe": "Dark Synthwave • Focus",
                "query": f"dark synthwave melodic focus {int(round(min(138.0, current_bpm + 10)))} bpm",
                "bpm": round(min(138.0, current_bpm + 10), 1),
                "preset": "Cyberpunk Synth",
                "hz": 18.0,
                "base_prob": 0.77,
                "t2": "retrowave instrumental deep focus bridge",
            },
            {
                "pool": "trajectory_pool",
                "genre": genres[2] if len(genres) > 2 else "Hindi Melodic",
                "vibe": "Hindi/Melodic • Nostalgia",
                "query": f"melodic hindi indie lo-fi nostalgia {int(round(max(74.0, current_bpm - 8)))} bpm",
                "bpm": round(max(74.0, current_bpm - 8), 1),
                "preset": "Lo-Fi Warm Tape",
                "hz": 6.0,
                "base_prob": 0.74,
                "t2": "warm acoustic bollywood indie midnight chill",
            },
        ]

        probe_pool = [
            {
                "pool": "probe_pool",
                "genre": "Active Probe",
                "vibe": "Active Probe • Discovery",
                "query": f"cinematic polyrhythmic orchestral electronic awe {int(round(current_bpm + 6))} bpm",
                "bpm": round(current_bpm + 6, 1),
                "preset": "Orchestral Epic",
                "hz": 40.0,
                "base_prob": 0.79 if mode == "ACTIVE_PROBE" else 0.66,
                "t2": "expansive cosmic ambient neoclassical bridge",
            }
        ]

        merged = [
            anchor_pool[0],
            anchor_pool[1],
            trajectory_pool[0],
            trajectory_pool[1],
            probe_pool[0],
        ]
        # Card 0 is always the highest-confidence merged primary pick; Cards 1-4 sorted by acceptance
        primary = merged[0]
        pivots = sorted(merged[1:], key=lambda c: c["base_prob"], reverse=True)
        ordered = [primary] + pivots

        cards = [
            NextDeckCard(
                card_index=idx,
                pool_source=c["pool"],
                vibe_tag=c["vibe"],
                genre_label=c["genre"],
                youtube_music_query=c["query"],
                predicted_acceptance=round(c["base_prob"], 3),
                target_bpm=c["bpm"],
                recommended_synth_preset=c["preset"],
                entrainment_hz=c["hz"],
                t_plus_2_lookahead_query=c["t2"],
            )
            for idx, c in enumerate(ordered)
        ]

        return {
            "playlist_name": "NeuroStream",
            "mode": mode,
            "epistemic_uncertainty": epistemic_uncertainty,
            "pool_weights": {
                "anchor_pool": 0.45 if mode == "EXPLOIT" else 0.30,
                "trajectory_pool": 0.40 if mode == "EXPLOIT" else 0.35,
                "probe_pool": 0.15 if mode == "EXPLOIT" else 0.35,
            },
            "cards": [c.__dict__ for c in cards],
            "t_plus_1_primary": cards[0].__dict__,
            "t_plus_2_lookahead": cards[0].t_plus_2_lookahead_query,
        }
