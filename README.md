# Smart Car Android

Kotlin and Jetpack Compose controller application for the ESP8266 (Wemos D1 Mini) smart car. It combines hybrid voice and text command processing (online OpenAI-compatible LLM routing with an offline TensorFlow Lite v2.5 BIO sequence tagger), real-time WebSocket and HTTP fallback control, persistent Twilio WhatsApp error alerting, and isolated Datadog Logs HTTP Intake v2 telemetry.

## Features

- **Hybrid AI Engine**: Supports three runtime modes (`Auto`, `LLM`, and `ML`) with optional wake-word gating. `Auto` prioritizes the configured OpenAI-compatible LLM router (for example, 9router) and falls back automatically to the on-device ML model when offline or when the router request fails.
- **Offline NLP v2.5 (TFLite)**: Runs a pure FP32 dual-input Subword-Aware Additive-Mask Transformer-CNN BIO Sequence Tagger (15 intents, 31 BIO tags) via TensorFlow Lite `2.17.0` using pre-allocated direct `ByteBuffer` inputs and overlapping sliding-window stitching (`max_seq_len=48, overlap=24`) for long commands. Supports Indonesian, English, slang, code-switching, zero-conjunction multi-step chains, all five robot modes (`Manual`, `Avoid`, `Follow`, `Spin`, `Patrol`), and voice Auto Dim commands, with anti-hallucination and parameter-only decoder guardrails alongside negation-guarded STT orphan pause recovery.
- **Hardware Controls and Auto Dim**: Provides mutually exclusive `Lampu` and `Auto Dim` proximity-blinking toggles (blinks when distance <= 35 cm, resets >= 42 cm), both controllable via UI taps as well as distinct voice commands (`LIGHT_ON`/`LIGHT_OFF` vs `AUTODIM_ON`/`AUTODIM_OFF`). Enabling `Lampu` automatically disables `Auto Dim`, and enabling `Auto Dim` automatically turns `Lampu` off across both firmware and UI state.
- **Synchronized Narration and Physical Calibration**: Speaks per-step execution cues via Android TTS and applies user-configurable calibration (`msPerMeter`, `msPerCm`, `turn90DegMs`, PWM speed presets, maximum action duration, and steering inversion).
- **Hybrid Wemos Transport**: Connects primarily over RFC 6455 WebSocket (`ws://<host>:81/`) with automatic HTTP REST fallback (`http://<host>:80/api/*`). Includes dual-end Wi-Fi RSSI and latency quality monitoring, out-of-range warnings, and hold-to-drive watchdog failsafes.
- **Persistent Operational Alerts**: Stores operational error alerts in a local SQLite outbox with WorkManager 30-second retry scheduling, Twilio WhatsApp delivery verification, and an in-app Outbox inspector.
- **Isolated Datadog Logging**: Streams structured `TRACE`, `DEBUG`, `INFO`, and `ERROR` logs over Datadog Logs HTTP Intake v2 using an isolated ring-buffer batch pipeline and four-UUID correlation (`session_id`, `trace_id`, `alert_id`, `event_id`).

## Architecture and Package Layout

```text
app/src/main/java/com/jonathangunawan/smartcar/
├── MainActivity.kt
├── SmartCarApplication.kt
├── di/
│   └── AppContainer.kt
├── domain/
│   ├── model/              # Core config, action, telemetry, alert, and log models
│   └── parser/             # TextNormalizer, BioSpanDecoder, ActionParameterExtractor, ClauseSplitter, WakeWordParser
├── data/
│   ├── local/              # TfliteIntentClassifier, OfflineCommandProcessor, SettingsRepository, AlertOutboxStore
│   ├── remote/             # WemosWebSocketClient, WemosApiClient, LlmRouterClient, TwilioWhatsAppClient, DatadogLogsClient
│   └── repository/         # CommandInterpreter, SmartCarRepository, AlertDeliveryCoordinator, DatadogLogPipeline
├── platform/               # NetworkSignalMonitor, VoiceRecognizerManager, VoiceFeedbackManager, AlertOutboxWorker
└── ui/
    ├── SmartCarScreen.kt
    ├── SmartCarViewModel.kt
    ├── components/         # Drive controls, mode selector, telemetry card, voice dock, settings sheet
    ├── state/              # SmartCarUiState
    └── theme/              # Color, typography, and Material 3 theme
```

## Tech Stack and Requirements

- **Android SDK**: `minSdk 33`, `compileSdk 37`, `targetSdk 37`
- **Language & Build**: Kotlin `2.2.10`, Android Gradle Plugin `9.5.3`, Java `11`
- **UI**: Jetpack Compose BOM `2026.02.01`, Material 3
- **Networking & Storage**: OkHttp `4.12.0`, DataStore Preferences `1.1.1`, SQLite, WorkManager `2.12.0`
- **Machine Learning**: TensorFlow Lite `2.17.0` (`noCompress += "tflite"`)
- **Testing**: JUnit `4.13.2`, `kotlinx-coroutines-test`, OkHttp MockWebServer `4.12.0`, `org.json` `20240303`

## Permissions

Declared in `app/src/main/AndroidManifest.xml`:

- `INTERNET` — communicate with the Wemos controller, LLM router, Twilio API, and Datadog intake.
- `ACCESS_NETWORK_STATE` and `ACCESS_WIFI_STATE` — monitor connectivity and measure Android-side Wi-Fi signal strength.
- `RECORD_AUDIO` — capture spoken commands through Android `SpeechRecognizer`.

## Getting Started and Configuration

No credentials or endpoints are hardcoded in the repository. Build and install the app, then open **Settings** in the UI to configure:

1. **Wemos Connection**: Target URL (default `http://smartcar.local` for STA/mDNS mode, or `http://192.168.4.1` for AP mode).
2. **LLM Router**: OpenAI-compatible base URL (for example, your 9router endpoint), API key, model name, wake-word options, and speech recognition language (`id-ID` or `en-US`).
3. **Physical Calibration**: Duration per meter/cm, 90-degree turn duration, PWM speed presets, max action duration, and steering inversion.
4. **Twilio WhatsApp Alerts**: Account SID, Auth Token, Sandbox sender, and recipient number.
5. **Datadog Logs**: Client/API key, intake site, service name, and environment tag.

## Updating the Offline ML Model

The bundled offline model lives in `app/src/main/assets/` and must stay synchronized as a complete set of five files exported by `smart-car-model`:

- `smartcar_intent.tflite`
- `vocab.json`
- `bio_labels.json`
- `labels.json`
- `model_config.json`

Whenever a new model is trained in `smart-car-model`, copy all five files from `smart-car-model/output/` into `app/src/main/assets/` and verify that `TextNormalizer.kt` and `BioSpanDecoder.kt` remain in parity with `smart-car-model/text_utils.py`.

## Build and Test Commands

Run from the repository root (`smart-car-android/`):

```powershell
# Run unit tests
.\gradlew.bat testDebugUnitTest

# Run Android Lint checks
.\gradlew.bat lintDebug

# Assemble the debug APK
.\gradlew.bat assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

## Related Repositories

- `smart-car` — Wemos D1 Mini (ESP8266) firmware providing the WebSocket server (port 81) and HTTP REST fallback API (port 80).
- `smart-car-model` — Python and TensorFlow pipeline for generating the bilingual BIO dataset, training the v2.5 model, running stress tests, and exporting TFLite artifacts.
