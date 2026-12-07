# NeuroChord (BitChord NeuroSynth Fork)

**NeuroChord** is a full-stack fork of **[kushagrasinghx/BitChord](https://github.com/kushagrasinghx/BitChord)** combining on-device AI music synthesis, neuroscience-driven taste profiling, multimodal sentiment fusion, and closed-loop brainwave-entrainment mood steering.

## Target Hardware & Build Compliance
- **Target Device:** Motorola Signature (1st Gen) — Qualcomm Snapdragon 8 Gen 5 (`arm64-v8a`), Android 16 (API 36).
- **Android Gradle Config:** `compileSdk = 36`, `targetSdk = 36`, `abiFilters += listOf("arm64-v8a")`, `jniLibs.useLegacyPackaging = false` (16 KB page-size alignment for native ONNX Runtime / QNN `.so` libraries).
- **On-Device NPU Runtime:** `com.microsoft.onnxruntime:onnxruntime-android-qnn:1.29.0` (Snapdragon Hexagon NPU / QNN HTP with zero-latency 4-band DSP fallback).
- **License:** Preserves BitChord's **GNU General Public License v3.0 (GPL-3.0)** — see [LICENSE](./LICENSE). Upstream remote `upstream` points to `https://github.com/kushagrasinghx/BitChord.git`.

---

## Monorepo Architecture

```text
neurochord/
├── bitchord-android/          # Android 16 (API 36) Kotlin + Compose + Media3 + QNN client
│   └── app/src/main/java/
│       ├── com/bitchord/synth/
│       │   ├── AiSynthAudioProcessor.kt         # Media3 BaseAudioProcessor + BitChord FloatAudioProcessor
│       │   ├── QnnStemEngine.kt                 # Snapdragon QNN HTP + 4-band crossover DSP fallback
│       │   ├── NeuroSynthController.kt          # Preset, 4-stem, headphone/speaker routing singleton
│       │   ├── SynthModels.kt                   # 7 presets, 4-stem gains, Unique Feel targets
│       │   └── entrainment/
│       │       └── BrainwaveEntrainmentGenerator.kt  # Binaural (headphones) / Isochronic (speakers), -24..-18 dB
│       └── com/bitchord/neuro/
│           ├── NeuroTelemetryDb.kt              # Room DB (TelemetryEventEntity, CachedSentimentEntity)
│           ├── NeuroTelemetryTracker.kt         # ExoPlayer Player.Listener (skip latency, 5-20s rewinds, vol spikes)
│           ├── NeuroApiClient.kt                # OkHttp 4.12.0 + kotlinx.serialization client
│           ├── NeuroHub.kt                      # Lyrics sentiment bridge + 70%-completion Mood Pilot
│           ├── NeuroSyncWorker.kt               # WorkManager periodic taste-profile sync
│           ├── BleEegProvider.kt                # GATT EEG headband interface (Acoustic Proxy -> Live EEG)
│           ├── NeuroSettings.kt                 # EncryptedSharedPreferences (Backend URL, Colab URL, Gemini Key)
│           └── ui/
│               ├── NeuroComponents.kt           # Haze frosted-glass Sentiment Pill, 5-Band Visualizer, Synth Sheet
│               └── NeuroTasteLabScreen.kt       # MUSIC Radar Chart, Trajectory, Dopamine & Burnout Feed, Settings
└── neurosynth-backend/        # Python (uv) FastAPI + Pydantic v2 + google-genai>=2.34.0 (gemini-4-hydrogen)
    ├── app/
    │   ├── rubric.py          # >4,096-token static prefix-cached neuroscience & neuromarketing rubric
    │   ├── schemas.py         # Strict Pydantic v2 structured JSON schemas
    │   ├── engine.py          # Gemini 4 Hydrogen orchestrator + deterministic neuro fallback + Colab offload
    │   └── main.py            # FastAPI app & 6 REST endpoints
    └── tests/
        └── test_neuro_api.py  # 7 pytest integration & invariant tests
```

---

## Backend API (`./neurosynth-backend`)

Powered by `google-genai>=2.34.0` targeting `model="gemini-4-hydrogen"` with a static >4,096-token system prompt (`app/rubric.py`) for automatic implicit prefix caching encoding Huron's ITPRA theory, dopaminergic prediction error, Russell's Circumplex + Rentfrow's MUSIC model, Mere-Exposure hedonic satiation (burnout detection), Kahneman's Peak-End rule, circadian chronobiology, and 5-band cortical Iso-Principle entrainment.

| Endpoint | Purpose |
| --- | --- |
| `GET /health` | Health check, model version, and prefix-cache token count verification |
| `POST /v1/neuro/analyze-track` | Track metadata + optional 30s native audio clip → key, mode, BPM, instrumentation, arousal/valence, dopamine hooks |
| `POST /v1/neuro/sentiment` | Fuses synced lyrics + audio prosody + user telemetry → Plutchik 8 emotions, `dissonance_score`, `pill_label`, `iso_synth_directive` |
| `POST /v1/neuro/taste-profile` | Batched telemetry + listening history → Neuro-Taste Vector, Dopamine Peaks, Burnout Alerts, Next-Queue Seeds |
| `POST /v1/neuro/brainwave-state` | Last 5 tracks + telemetry + optional BLE EEG → normalized 5-band cortical vector (`delta..gamma` = 1.0) + confidence |
| `POST /v1/neuro/steer-next` | Autonomous Iso-Principle Mood Controller → ±8–15 BPM YouTube Music bridge query, AI Synth preset, entrainment Hz (0.5–40 Hz) & mix (-24 to -18 dB) |
| `POST /v1/synth/remix` | Optional Colab GPU worker offload (HTDemucs + MusicGen-Melody) with local DSP parameter fallback |

### Run & Test Backend
```bash
cd neurosynth-backend
uv sync
uv run pytest -v
export GEMINI_API_KEY="your-key"
uv run uvicorn app.main:app --host 0.0.0.0 --port 8000
```

---

## Android Client (`./bitchord-android`)

### Run Unit Tests
```bash
cd bitchord-android
./gradlew :app:testProdDebugUnitTest --tests "com.bitchord.*" -Pbitchord.bundleWear=false
```

### Build Signed Release APK (`arm64-v8a`)
Create `bitchord-android/keystore.properties` (see `keystore.properties.example`, gitignored) and run:
```bash
cd bitchord-android
./gradlew :app:assembleProdRelease -Pbitchord.bundleWear=false
```
Output APK: `bitchord-android/app/build/outputs/apk/prod/release/app-prod-release.apk`.

---

## Upstream Attribution & License
Forked from **[kushagrasinghx/BitChord](https://github.com/kushagrasinghx/BitChord)**. Distributed under the **GNU General Public License v3.0 (GPL-3.0)**.
