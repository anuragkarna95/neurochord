"""Weekly Gemini 4 Hydrogen Rubric Optimizer (thinking_level='XHIGH') & SFT JSONL Exporter."""

from __future__ import annotations

import json
import os
from typing import Any

from google import genai
from google.genai import types

from app.analytics import ContinuousAnalysisBus
from app.rubric import NEURO_SYSTEM_RUBRIC


def export_sft_jsonl(bus: ContinuousAnalysisBus, limit: int = 200) -> str:
    """Exports high-signal listening sessions as SFT JSONL for offline model tuning."""
    tracks = bus.get_corpus_tracks(limit=limit)
    lines: list[str] = []
    for t in tracks:
        record = {
            "messages": [
                {"role": "system", "content": "NeuroChord low-frustration taste & brainwave predictor."},
                {
                    "role": "user",
                    "content": json.dumps(
                        {
                            "title": t["title"],
                            "artist": t["artist"],
                            "genre": t["genre"],
                            "bpm": t["bpm"],
                            "key": t["musical_key"],
                        }
                    ),
                },
                {
                    "role": "assistant",
                    "content": json.dumps(
                        {
                            "liked": bool(t["liked"]),
                            "play_count": t["play_count"],
                            "arousal": t["arousal"],
                            "valence": t["valence"],
                        }
                    ),
                },
            ]
        }
        lines.append(json.dumps(record))
    return "\n".join(lines)


def optimize_rubric_weekly(bus: ContinuousAnalysisBus) -> dict[str, Any]:
    """Uses Gemini 4 Hydrogen (`thinking_level='XHIGH'`) to propose rubric weight refinements."""
    frustration = bus.frustration_summary(window=50)
    api_key = os.getenv("GEMINI_API_KEY", "").strip()
    if not api_key:
        return {
            "status": "offline_proposal",
            "thinking_level": "XHIGH",
            "frustration_snapshot": frustration,
            "recommended_delta": (
                "Increase Card-0 familiarity anchor weight by +0.05 when avg_swipes_to_accept > 1.2; "
                "prioritize ±10 BPM Iso-Principle bridges."
            ),
        }

    client = genai.Client(api_key=api_key)
    resp = client.models.generate_content(
        model="gemini-4-hydrogen",
        contents=(
            "Analyze the rolling frustration metrics below and propose concise rubric weight "
            f"adjustments to minimize swipes_to_accept:\n{json.dumps(frustration)}"
        ),
        config=types.GenerateContentConfig(
            system_instruction=NEURO_SYSTEM_RUBRIC,
            thinking_config=types.ThinkingConfig(thinking_level="XHIGH"),
        ),
    )
    return {
        "status": "optimized",
        "thinking_level": "XHIGH",
        "frustration_snapshot": frustration,
        "recommended_delta": resp.text or "",
    }
