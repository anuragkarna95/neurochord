# NeuroChord (BitChord NeuroSynth Fork)

**NeuroChord** is a full-stack fork of [BitChord](https://github.com/kushagrasinghx/BitChord) combining:
- **Android Client (`./bitchord-android`)**: Media3/ExoPlayer AI Music Synthesis & Brainwave Entrainment DSP (`AiSynthAudioProcessor`), Qualcomm Snapdragon 8 Gen 5 Hexagon NPU (ONNX Runtime QNN), micro-behavioral Room telemetry (`NeuroTelemetryTracker`), synced-lyrics multimodal sentiment bridge, BLE EEG closed-loop interface, autonomous **Mood Pilot** Iso-Principle queue steering, and Haze frosted-glass Jetpack Compose UI targeting Android 16 (API 36, `arm64-v8a`, 16 KB page-size aligned).
- **Neuro-Taste & Brainwave Backend (`./neurosynth-backend`)**: FastAPI + Pydantic v2 service powered by `google-genai>=2.34.0` targeting `gemini-4-hydrogen` with a >4,096-token prefix-cached neuroscience & neuromarketing system rubric (Huron's ITPRA theory, psychoacoustic circumplex & MUSIC model, mere-exposure / hedonic satiation detection, Peak-End rule, and 5-band cortical entrainment Iso-Principle controller).

## Upstream Credit & License

NeuroChord is forked from **[kushagrasinghx/BitChord](https://github.com/kushagrasinghx/BitChord)** and preserves BitChord's **GNU General Public License v3.0 (GPL-3.0)** license. See [LICENSE](./LICENSE).

## Quick Start

### Backend (`./neurosynth-backend`)
```bash
cd neurosynth-backend
uv sync
export GEMINI_API_KEY="your-key"
uv run uvicorn app.main:app --host 0.0.0.0 --port 8000
```

### Android (`./bitchord-android`)
```bash
cd bitchord-android
./gradlew testDebugUnitTest
./gradlew assembleRelease
```
