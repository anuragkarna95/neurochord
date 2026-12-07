"""FastAPI application for NeuroChord Gemini 4 Hydrogen Backend."""

from __future__ import annotations

from typing import Optional

from fastapi import FastAPI, Header
from fastapi.middleware.cors import CORSMiddleware

from app import __version__
from app.engine import HYDROGEN_MODEL, NeuroHydrogenEngine
from app.rubric import estimate_rubric_tokens
from app.schemas import (
    AnalyzeTrackRequest,
    AnalyzeTrackResponse,
    BrainwaveStateRequest,
    BrainwaveStateResponse,
    SentimentRequest,
    SentimentResponse,
    SteerNextRequest,
    SteerNextResponse,
    SynthRemixRequest,
    SynthRemixResponse,
    TasteProfileRequest,
    TasteProfileResponse,
)

app = FastAPI(
    title="NeuroChord Hydrogen Neuro-Taste & Brainwave API",
    version=__version__,
    description=(
        "Gemini 4 Hydrogen neuroscience-driven taste profiling, multimodal sentiment fusion, "
        "cortical brainwave estimation, and autonomous Iso-Principle mood steering backend."
    ),
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

engine = NeuroHydrogenEngine(model=HYDROGEN_MODEL)


@app.get("/health")
def health() -> dict:
    return {
        "status": "ok",
        "version": __version__,
        "model": HYDROGEN_MODEL,
        "rubric_estimated_tokens": estimate_rubric_tokens(),
        "prefix_cache_eligible": estimate_rubric_tokens() >= 4096,
    }


@app.post("/v1/neuro/analyze-track", response_model=AnalyzeTrackResponse)
def analyze_track(
    req: AnalyzeTrackRequest,
    x_gemini_api_key: Optional[str] = Header(default=None),
) -> AnalyzeTrackResponse:
    return engine.analyze_track(req, api_key=x_gemini_api_key)


@app.post("/v1/neuro/sentiment", response_model=SentimentResponse)
def analyze_sentiment(
    req: SentimentRequest,
    x_gemini_api_key: Optional[str] = Header(default=None),
) -> SentimentResponse:
    return engine.analyze_sentiment(req, api_key=x_gemini_api_key)


@app.post("/v1/neuro/taste-profile", response_model=TasteProfileResponse)
def compute_taste_profile(
    req: TasteProfileRequest,
    x_gemini_api_key: Optional[str] = Header(default=None),
) -> TasteProfileResponse:
    return engine.compute_taste_profile(req, api_key=x_gemini_api_key)


@app.post("/v1/neuro/brainwave-state", response_model=BrainwaveStateResponse)
def estimate_brainwave_state(
    req: BrainwaveStateRequest,
    x_gemini_api_key: Optional[str] = Header(default=None),
) -> BrainwaveStateResponse:
    return engine.estimate_brainwave_state(req, api_key=x_gemini_api_key)


@app.post("/v1/neuro/steer-next", response_model=SteerNextResponse)
def steer_next(
    req: SteerNextRequest,
    x_gemini_api_key: Optional[str] = Header(default=None),
) -> SteerNextResponse:
    return engine.steer_next(req, api_key=x_gemini_api_key)


@app.post("/v1/synth/remix", response_model=SynthRemixResponse)
async def synth_remix(
    req: SynthRemixRequest,
    x_colab_remix_url: Optional[str] = Header(default=None),
) -> SynthRemixResponse:
    return await engine.synth_remix(req, header_colab_url=x_colab_remix_url)
