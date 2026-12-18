# Jarvis Companion

Packet ID: `P1-A`

> **Limits**: The transparent orb overlay requires `SYSTEM_ALERT_WINDOW` permission; the manual Orb Spike overlay lives only while the app process is alive and is removed when the Activity is destroyed. Wake listening runs only while explicitly started by the user from the foreground app (with a persistent microphone foreground-service notification); there is no wake-from-killed-app behavior. Packet P1-A covers the input path only (Talk -> Listening -> audio frames/level -> transcript -> L0 proposal); tool execution arrives in P1-B.

## Build & Test

- Debug APK: `./gradlew :app:assembleDebug`
- Release APK: `./gradlew :app:assembleRelease` (requires `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` plus the release keystore; release builds fail if signing credentials are absent)
- Unit tests: `./gradlew :app:testDebugUnitTest`

## Architecture Summary

1. Single Gradle module (`:app`) targeting `com.hadi.jarvis.companion` on `arm64-v8a` (`minSdk 29`, `targetSdk 34`).
2. `core` defines immutable contracts: `JarvisEvent`, `ToolProposal`, `ActionReceipt`, `BusEnvelope`, `EventBus`, `JourneyEntry`, `JourneyLogSink`, `ToolResult`, `BrainTier`, and `FenceLevel`.
3. `FenceLevel.RED` marks send, delete, and money actions that require explicit owner finger approval.
4. `controller` hosts `JarvisEventBus`, `InMemoryJourneyLog` (500-entry RAM ring), and `ConversationController`, exposing `StateFlow<JarvisState>`.
5. `JarvisState` models `Idle`, `Listening`, `Thinking`, `Working`, `Confirming`, `Speaking`, and `Error(message)`.
6. `audio` hosts `AudioPipeline`, `PcmRingBuffer` (2s RAM ring with 0.5s pre-roll), and `AndroidAudioFrameSource` (single recorder, 16kHz mono PCM16, 20ms frames, 50-frame per-consumer queues, RMS voice level).
7. `router` hosts `L0RuleEngine` (deterministic Bengali/Banglish/English matching to the 9 frozen tools and 6 app keys), `L0BusAdapter`, and `TierRoutingPolicy`.
8. Fourteen isolated domain packages (`audio`, `speech`, `orb`, `router`, `tools`, `context`, `profiler`, `models`, `online`, `ledger`, `proactive`, `document`, `diagnostics`, `sync`) declare clear responsibilities.
9. Allowed internal imports follow `ui -> controller/orb -> core`, `controller -> core`, every other module -> `core` only, and `core` -> nothing internal. Modules are joined only in `JarvisApplication`.
10. `orb` ports the approved GLSL ES 1.00 particle orb shader to `GLSurfaceView` ES 2.0 (FULL/LIGHT tiers, notch entrance animation, `WindowManager` transparent overlay, frame-budget collector).
11. `speech` hosts `SherpaSpeechEngine` and `WakeListeningService` (user-started microphone FGS for wake measurement, mutually exclusive with Speech Spike).
12. `diagnostics` persists append-only `JourneyLog` JSONL records (no audio, no transcripts) and computes `WakeStats`.
