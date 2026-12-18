# Jarvis Companion

Packet ID: `Mega Packet 2 + Mega Packet 3 (L3.0–L3.9)`

> **Limits**: `:llama-lib` native C++ sources are not present in this workspace, so native GGUF inference safely reports unavailable (`InferenceEngine.State.Error`) without crashing. No OCR dependency is installed in Mega Packet 3 (`paper_read` honestly reports `"OCR engine not installed yet"`; supplied-text summarization remains available). Remote control ships default OFF and unavailable (`"Remote control needs secure account sign-in, not available yet"`). Danger detection is locked behind the 10-session phone jogging-test gate (`"Off: jogging test not passed"`). All sensitive/detection/location/screen/notify layers default OFF. Open-app launch uses `<queries>` `MAIN`/`LAUNCHER` visibility without `QUERY_ALL_PACKAGES` and reports `UNVERIFIED`. Phone-gate measurements (real-key online tests, local LLM token speed, P30 orb beat & frame budget, prayer week accuracy, step accuracy, battery cost, jogging test, per-app reply/screen trials) are pending on the owner's physical device.

## Build & Test

- Debug APK: `./gradlew :app:assembleDebug`
- Release APK: `./gradlew :app:assembleRelease` (requires `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` plus the release keystore; release builds fail if signing credentials are absent)
- Unit tests: `./gradlew :app:testDebugUnitTest`

## Architecture Summary

1. Single Gradle module (`:app`) targeting `com.hadi.jarvis.companion` on `arm64-v8a` (`minSdk 29`, `targetSdk 34`).
2. `core` defines immutable contracts (`JarvisEvent`, `ToolProposal`, `ActionReceipt`, `FenceLevel`, `LayerId`, `LayerState`, `LayerGate`, `AuditKind`, `AuditEntry`, `AuditLog`), `SensitivityScreen`, `SentenceChunker`, and pure-Kotlin `SimpleJson`.
3. `FenceLevel.RED` marks send, delete, and money actions that require explicit owner finger approval (`ConfirmationMethod.TAP`).
4. `controller` hosts `JarvisEventBus`, `InMemoryJourneyLog`, and `ConversationController`, exposing `StateFlow<JarvisState>`.
5. `audio` hosts `AudioPipeline` (incl. latest-only `highRateVoiceLevel` ~50 Hz for the orb), `PcmRingBuffer`, and `AndroidAudioFrameSource`.
6. `orb` preserves `OrbShader.kt` byte-identical with warm gold `#F2B544` UI accent and `OrbEnvelope` (0.55 attack / 0.14 release / `pow(0.65f)` / `1.07x` max scale / `+45%` glow boost / immediate stop zeroing).
7. `speech` hosts `SherpaSpeechEngine` (with optional `onTtsLevel` PCM RMS callback) and `WakeListeningService`.
8. `router` hosts `L0RuleEngine`, `SlmRouter`, `LocalLlmEngine`, and `TierRoutingPolicy`; `models` hosts `BrainModelManager` and `RealLlamaEngineBridge`; `profiler` hosts `DeviceProfiler` and `WarmSleepAndThermalPolicy`.
9. `online` hosts `OnlineKeyVault`, `OnlinePreferencesStore`, `OnlineCircuitBreaker`, `OnlineActionLogStore`, `OnlineSseParser`, and `OnlineBrainDriverImpl` (BYOK Gemini, OpenRouter, Groq with failover, allowlist, sensitivity screen, and tool fences).
10. `phone` and `tools` implement Android system adapters and fenced `ToolExecutor`.
11. Mega Packet 3 modules (all isolated to `{itself, core}`): `wizard`, `vault` (Keystore AES-256-GCM, excluded from backup via XML rules), `prayer`, `organizer`, `notify`, `screen`, `ledger` (extended), `context` (extended), `proactive` (extended), `doctor`, `document` (extended, no OCR dep), and `emergency` (backup contact, theft/danger scoring, jogging-test gate, remote-control gate).
12. `ui` hosts the orb-centred `HomeScreen`, `ModelsScreen`, `OnlineBrainSettingsScreen`, `DiagnosticsHubScreen` (5 screens incl. `OfflineBrainDiagnosticScreen`), and MP3 `SettingsHubScreen`, `LayersScreen`, `PermissionWizardScreen`, `ActivityLogScreen`, and `Mp3LayerConsoleScreen`.
13. Allowed internal imports follow `ui -> controller/orb -> core`, `controller -> core`, `tools -> tools/core/phone`, every other module -> `{itself, core}`, and `core -> core`. Modules are joined only in `JarvisApplication`.

