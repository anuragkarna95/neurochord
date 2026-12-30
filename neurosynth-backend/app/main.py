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


# ---------------------------------------------------------------------------
# NeuroChord v2.0 Endpoints: Backfill, Swipe-Feedback, Next-Deck, Agents, Narada
# ---------------------------------------------------------------------------

from typing import Any
from pydantic import BaseModel, Field

from app.analytics import ContinuousAnalysisBus
from app.agent_factory import AgentFactory
from app.playlist_merger import TriPoolPlaylistMerger
from app.unsupervised_core import UnsupervisedCore

analytics_bus = ContinuousAnalysisBus()
unsupervised_core = UnsupervisedCore()
agent_factory = AgentFactory()
playlist_merger = TriPoolPlaylistMerger()


class BackfillItem(BaseModel):
    track_id: str
    title: str
    artist: str
    genre: str = "indie"
    play_count: int = 1
    liked: bool = False
    bpm: Optional[float] = 104.0
    musical_key: Optional[str] = "A minor"
    arousal: float = 0.0
    valence: float = 0.0
    synced_lyrics: Optional[str] = None


class BackfillRequest(BaseModel):
    tracks: list[BackfillItem] = Field(default_factory=list)


class SwipeFeedbackRequest(BaseModel):
    track_id: str
    title: str = ""
    artist: str = ""
    genre: str = "unknown"
    bpm: float = 104.0
    arousal: float = 0.0
    valence: float = 0.0
    dissonance_score: float = 0.2
    completion_ratio: float = 0.85
    skip_latency_ms: Optional[int] = None
    swipes_to_accept: int = Field(default=0, ge=0)
    hour_of_day: int = Field(default=20, ge=0, le=23)
    hardware_profile: dict[str, Any] = Field(default_factory=dict)


class NextDeckRequest(BaseModel):
    current_bpm: float = 104.0
    current_artist: Optional[str] = None
    current_mood: str = "Balanced"
    target_feel: str = "Lucid Nostalgia"
    liked_genres: list[str] = Field(default_factory=list)
    hardware_profile: dict[str, Any] = Field(default_factory=dict)


class AgentManageRequest(BaseModel):
    action: str = Field(..., description="list, spawn, train, query, dispose")
    name: Optional[str] = None
    purpose: Optional[str] = None
    features: list[float] = Field(default_factory=list)
    swipes_to_accept: int = 0
    completion_ratio: float = 0.85
    skip_latency_ms: Optional[int] = None


class NaradaScreenContext(BaseModel):
    current_screen: str = "NowPlaying"
    track_id: Optional[str] = None
    track_title: Optional[str] = None
    track_artist: Optional[str] = None
    current_lyric_line: Optional[str] = None
    hardware_profile: dict[str, Any] = Field(default_factory=dict)
    eq_and_fx: dict[str, Any] = Field(default_factory=dict)
    play_next_deck_titles: list[str] = Field(default_factory=list)
    frustration_score: float = 0.0


class NaradaRequest(BaseModel):
    message: str
    screen_context: NaradaScreenContext = Field(default_factory=NaradaScreenContext)


class NaradaActionChip(BaseModel):
    tool_name: str
    label: str
    arguments: dict[str, Any] = Field(default_factory=dict)
    undoable: bool = True


class NaradaStreamResponse(BaseModel):
    reply: str
    actions: list[NaradaActionChip] = Field(default_factory=list)
    agent_traces: list[str] = Field(default_factory=list)
    frustration_score: float = 0.0
    active_regime_id: int = 0
    model_used: str = HYDROGEN_MODEL


@app.post("/v1/neuro/backfill")
def backfill_corpus(req: BackfillRequest) -> dict[str, Any]:
    summary = analytics_bus.backfill_corpus([t.model_dump() for t in req.tracks])
    # Warm-start unsupervised core with first few tracks
    last_state = None
    for t in req.tracks[:5]:
        last_state = unsupervised_core.observe(
            bpm=t.bpm or 104.0,
            arousal=t.arousal,
            valence=t.valence,
            completion=0.92 if t.liked else 0.78,
            swipes_to_accept=0,
        )
    return {
        **summary,
        "unsupervised_warm_start": last_state.__dict__ if last_state else None,
    }


@app.post("/v1/neuro/swipe-feedback")
def log_swipe_feedback(req: SwipeFeedbackRequest) -> dict[str, Any]:
    frustration = analytics_bus.log_event(
        track_id=req.track_id,
        title=req.title,
        artist=req.artist,
        genre=req.genre,
        bpm=req.bpm,
        dissonance_score=req.dissonance_score,
        completion_ratio=req.completion_ratio,
        skip_latency_ms=req.skip_latency_ms,
        swipes_to_accept=req.swipes_to_accept,
        hardware_profile=req.hardware_profile,
    )
    usb_dac = bool(req.hardware_profile.get("output_type") == "USB_DAC")
    unsup = unsupervised_core.observe(
        bpm=req.bpm,
        arousal=req.arousal,
        valence=req.valence,
        dissonance=req.dissonance_score,
        completion=req.completion_ratio,
        swipes_to_accept=req.swipes_to_accept,
        hour_of_day=req.hour_of_day,
        usb_dac_active=usb_dac,
    )
    feats = [
        (req.bpm - 100.0) / 50.0,
        req.arousal,
        req.valence,
        req.dissonance_score,
        req.completion_ratio,
        min(1.0, req.swipes_to_accept / 4.0),
        req.hour_of_day / 23.0,
        1.0 if usb_dac else 0.0,
    ]
    skip_update = agent_factory.train_neural_agent(
        name="skip_gru",
        features=feats,
        swipes_to_accept=req.swipes_to_accept,
        completion_ratio=req.completion_ratio,
        skip_latency_ms=req.skip_latency_ms,
    )
    return {
        "frustration": frustration,
        "unsupervised_state": unsup.__dict__,
        "skip_gru_update": skip_update,
    }


@app.post("/v1/neuro/next-deck")
def build_next_deck(req: NextDeckRequest) -> dict[str, Any]:
    usb_dac = bool(req.hardware_profile.get("output_type") == "USB_DAC")
    unsup = unsupervised_core.observe(
        bpm=req.current_bpm,
        usb_dac_active=usb_dac,
    )
    preds = agent_factory.query_neural_agents(
        [(req.current_bpm - 100.0) / 50.0, 0.1, 0.1, 0.2, 0.85, 0.0, 0.8, 1.0 if usb_dac else 0.0]
    )
    skip_accept = float(preds["predictions"].get("skip_gru", [0.82])[0])
    deck = playlist_merger.build_next_deck(
        current_bpm=req.current_bpm,
        current_artist=req.current_artist,
        current_mood=req.current_mood,
        target_feel=req.target_feel,
        epistemic_uncertainty=unsup.epistemic_uncertainty,
        mode=unsup.mode,
        liked_genres=req.liked_genres or None,
        skip_gru_acceptance=skip_accept,
    )
    return {
        **deck,
        "regime_id": unsup.regime_id,
        "novel_regime_detected": unsup.novel_regime_detected,
        "frustration": analytics_bus.frustration_summary(),
    }


@app.post("/v1/neuro/agents/manage")
def manage_neural_agents(req: AgentManageRequest) -> dict[str, Any]:
    if req.action == "list":
        return {"agents": agent_factory.list_agents()}
    if req.action == "spawn" and req.name:
        return agent_factory.spawn_neural_agent(req.name, req.purpose or "Ephemeral mood specialist")
    if req.action == "train" and req.name:
        return agent_factory.train_neural_agent(
            req.name,
            req.features or [0.1] * 8,
            swipes_to_accept=req.swipes_to_accept,
            completion_ratio=req.completion_ratio,
            skip_latency_ms=req.skip_latency_ms,
        )
    if req.action == "query":
        return agent_factory.query_neural_agents(req.features or [0.1] * 8)
    if req.action == "dispose" and req.name:
        return agent_factory.dispose_neural_agent(req.name)
    return {"status": "invalid_action", "supported": ["list", "spawn", "train", "query", "dispose"]}


@app.post("/v1/narada/stream")
def narada_stream_removed() -> Any:
    """Narada chat was removed in NeuroChord v2.1; return 410 Gone."""
    from fastapi.responses import JSONResponse

    return JSONResponse(
        status_code=410,
        content={"detail": "Narada chat endpoint has been removed in NeuroChord v2.1."},
    )


# ---------------------------------------------------------------------------
# NeuroForge, Merged-Stream/Replan & SFT JSONL Export Endpoints
# ---------------------------------------------------------------------------

from fastapi.responses import PlainTextResponse
from app.neuroforge import NeuroForgeEngine
from app.optimize_rubric import export_sft_jsonl

neuroforge_engine = NeuroForgeEngine(unsupervised_core=unsupervised_core, agent_factory=agent_factory)


class NeuroForgeGenerateRequest(BaseModel):
    vibe_seed: str = "Lucid Nostalgia"
    target_bpm: float = 92.0
    musical_key: str = "D minor"
    brainwave_band: str = "theta"
    regime_id: int = 0
    hardware_profile: dict[str, Any] = Field(default_factory=dict)
    avoid_motifs: list[str] = Field(default_factory=list)
    n_candidates: int = Field(default=3, ge=1, le=5)
    colab_worker_url: Optional[str] = None


class NeuroForgeFeedbackRequest(BaseModel):
    track_id: str
    liked: bool
    completion_ratio: float = 0.9


class ReplanRequest(BaseModel):
    skipped_track_id: str
    skip_latency_ms: int = 4000
    current_bpm: float = 104.0
    target_feel: str = "Lucid Nostalgia"


@app.post("/v1/neuro/event")
def ingest_telemetry_event(req: SwipeFeedbackRequest) -> dict[str, Any]:
    """Silent fire-and-forget telemetry ingestion training PyTorch agents & unsupervised core."""
    return log_swipe_feedback(req)


@app.post("/v1/neuro/merged-stream")
def merged_stream(req: NextDeckRequest) -> dict[str, Any]:
    return build_next_deck(req)


@app.post("/v1/neuro/merged-stream/replan")
@app.post("/v1/neuro/replan")
def replan_on_instant_skip(req: ReplanRequest) -> dict[str, Any]:
    analytics_bus.log_event(
        track_id=req.skipped_track_id,
        bpm=req.current_bpm,
        completion_ratio=0.05,
        skip_latency_ms=req.skip_latency_ms,
        swipes_to_accept=1,
    )
    agent_factory.train_neural_agent(
        name="skip_gru",
        features=[(req.current_bpm - 100.0) / 50.0, 0.0, 0.0, 0.4, 0.05, 0.25, 0.8, 0.0],
        swipes_to_accept=1,
        completion_ratio=0.05,
        skip_latency_ms=req.skip_latency_ms,
    )
    replanned = playlist_merger.build_next_deck(
        current_bpm=max(68.0, req.current_bpm - 10.0),
        current_mood="Re-Calibrated Calm Pivot",
        target_feel=req.target_feel,
        mode="ACTIVE_PROBE",
    )
    return {"replanned": True, **replanned}


@app.get("/v1/neuro/export-sft-jsonl", response_class=PlainTextResponse)
def get_sft_jsonl(limit: int = 200) -> str:
    return export_sft_jsonl(analytics_bus, limit=limit)


@app.get("/v1/neuroforge/feed")
def neuroforge_feed(limit: int = 20) -> dict[str, Any]:
    return {"tracks": neuroforge_engine.list_feed(limit=limit)}


@app.post("/v1/neuroforge/generate")
def neuroforge_generate(
    req: NeuroForgeGenerateRequest,
    x_colab_remix_url: Optional[str] = Header(default=None),
) -> dict[str, Any]:
    return neuroforge_engine.generate_best_of_n(
        vibe_seed=req.vibe_seed,
        target_bpm=req.target_bpm,
        musical_key=req.musical_key,
        brainwave_band=req.brainwave_band,
        regime_id=req.regime_id,
        hardware_profile=req.hardware_profile,
        avoid_motifs=req.avoid_motifs,
        n_candidates=req.n_candidates,
        colab_worker_url=req.colab_worker_url or x_colab_remix_url,
    )


@app.post("/v1/neuroforge/feedback")
def neuroforge_feedback(req: NeuroForgeFeedbackRequest) -> dict[str, Any]:
    return neuroforge_engine.record_feedback(
        track_id=req.track_id,
        liked=req.liked,
        completion_ratio=req.completion_ratio,
    )
