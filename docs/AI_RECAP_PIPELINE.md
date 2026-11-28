# AI recap pipeline

Stack decision: **self-hosted inference**, configurable model source —
**no AssemblyAI**.

| Stage | Model (default) | License / notes |
|---|---|---|
| Import / validate | — (MediaExtractor on device) | validate format/duration/tracks; never bypass DRM |
| Extract audio | Android `MediaExtractor` | extract supported audio locally only |
| Transcribe | `openai/whisper-large-v3-turbo` | MIT; segments + timestamps |
| Script / summarize | `google/mt5-base` (or suitable) | Apache-2.0; chronological recap narrative |
| Scene analysis | configured vision model (e.g. CLIP ViT-L/14) | frame sampling; must not claim understanding absent in audio |
| Narrate | `coqui/XTTS-v2` | Coqui Public Model License — **verify licensing before commercial use**; any compatible TTS may be substituted |
| Assemble + export | native Media3 `VideoExportPipeline` | final MP4 |

## Model validation

`ModelLicenseValidator` documents reviewed defaults and flags divergences at
job-creation time. Model choice is configurable per environment
(`AI_INFERENCE_MODELS` / `model_ids` on jobs); a new model must be license- and
hardware-reviewed before use. Hardware guidance: Whisper L8T >= 8 GB RAM,
mT5 >= 4 GB, XTTS-v2 >= 6 GB, vision >= 4 GB.

## Orchestration

- Android -> `POST /api/v1/ai/jobs` (authenticated, `ai:create_jobs`).
- Worker stores `ai_jobs`, dispatches to the self-hosted service
  (`AI_INFERENCE_BASE_URL`), never running inference itself.
- The inference service posts `POST /api/v1/ai/jobs/:id/events` with
  `X-Job-Callback-Secret` (constant-time verified) to update stage/progress and
  to complete/fail. Failures auto-retry up to `max_retries` then mark failed.
- Android polls `GET /api/v1/ai/jobs` or `:id`, can `POST .../cancel`.

## On-device rules

- No models are bundled in the APK; transcription/script/narration happen on
  the inference service, not on the phone. The app only drives the job and
  renders preview/export from the returned timeline config.
- Job states: `queued running awaiting_device completed failed cancelled retry`.