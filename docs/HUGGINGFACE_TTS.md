# Text-to-Speech (HuggingFace free TTS)

The app does **not** download AI models to the device. For TTS it calls the
HuggingFace Inference API with free, open, serverless models.

## Model used

| Language | Model | Status |
|---|---|---|
| Burmese (mya) | `facebook/mms-tts-mya` | public, free, serverless (verified reachable) |

`android-app/.../tts/FreeTtsModels` is the only allow-list of models the app may
call. Unknown or private models are never advertised; if a model becomes gated
the provider returns zero Myanmar voices and the UI says so.

## Provider abstraction

`TtsProvider` (`tts/TtsProvider.kt`):

- `myanmarVoices()` — returns Myanmar voices the provider genuinely reports;
  empty when none (never fabricated).
- `synthesize(settings, text)` — returns WAV bytes.
- `supportsSpeed` / `supportsPitch` — honest capability flags. The HF inference
  API exposes neither, so this provider reports `false`.

Implementations:
- `HuggingFaceTtsProvider` — free serverless TTS; token from Settings.
- `DeviceTtsProvider` — Android `TextToSpeech` (speed/pitch real; Myanmar only
  if a `my` system voice is installed).
- `ElevenLabsTtsProvider` — optional cloud provider; voices come from the
  connected account; speed/pitch not claimed.

## Token security

The Hugging Face token is stored on-device with Android Keystore-backed AES-GCM
(`core/security/KeystorePrefs.kt`). It is never written to source, build config,
or logs. A server-side vault that never ships the token to the app is preferred
when available; the local Keystore path is the documented BYO-key fallback.

## Testing

`app/src/test/java/.../tts/TtsProviderTest.kt` covers voice tagging, the HF
allow-list, and the honest no-token behavior.