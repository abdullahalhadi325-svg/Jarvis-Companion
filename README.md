# Jarvis Companion

Packet ID: `P1-B`

> **Limits**: No AI model, no speech engine wiring on the main path yet, and no message/call/delete/money tools exist in this packet (RED tools are always refused). Open-app launch uses `<queries>` `MAIN`/`LAUNCHER` visibility without `QUERY_ALL_PACKAGES` and reports `UNVERIFIED` because foreground presence is not verifiable without extra permissions. The transparent orb overlay requires `SYSTEM_ALERT_WINDOW` permission; the manual Orb Spike overlay lives only while the app process is alive and is removed when the Activity is destroyed. Wake listening runs only while explicitly started by the user from the Diagnostics hub / Wake Measure screen (with a persistent microphone foreground-service notification); there is no wake-from-killed-app behavior.

## Build & Test

- Debug APK: `./gradlew :app:assembleDebug`
- Release APK: `./gradlew :app:assembleRelease` (requires `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` plus the release keystore; release builds fail if signing credentials are absent)
- Unit tests: `./gradlew :app:testDebugUnitTest`

## Architecture Summary

1. Single Gradle module (`:app`) targeting `com.hadi.jarvis.companion` on `arm64-v8a` (`minSdk 29`, `targetSdk 34`).
2. `core` defines immutable contracts: `JarvisEvent`, `ToolProposal`, `ActionReceipt`, `BusEnvelope`, `EventBus`, `JourneyEntry`, `JourneyLogSink`, `ToolResult`, `BrainTier`, and `FenceLevel`.
3. `FenceLevel.RED` marks send, delete, and money actions that require explicit owner finger approval (always refused in P1-B).
4. `controller` hosts `JarvisEventBus`, `InMemoryJourneyLog` (500-entry RAM ring), and `ConversationController`, exposing `StateFlow<JarvisState>`.
5. `JarvisState` models `Idle`, `Listening`, `Thinking`, `Working`, `Confirming`, `Speaking`, and `Error(message)`.
6. `audio` hosts `AudioPipeline`, `PcmRingBuffer` (2s RAM ring with 0.5s pre-roll), and `AndroidAudioFrameSource` (single recorder, 16kHz mono PCM16, 20ms frames, 50-frame per-consumer queues, RMS voice level).
7. `router` hosts `L0RuleEngine` (deterministic Bengali/Banglish/English matching to the 9 frozen tools and 6 app keys), `L0BusAdapter`, and `TierRoutingPolicy`.
8. `phone` hosts `PhoneServiceAdapter`, `LauncherAppMatcher`, and `AndroidPhoneServiceAdapter` — the sole location for tool-related system APIs (clock, battery, torch + `TorchCallback`, media volume, lock state + `ACTION_USER_PRESENT` unlock listener, launcher resolution, and launch).
9. `tools` hosts `ToolValidator`, `ToolParamRedactor`, `ToolFenceGate`, `BengaliFormatters`, `PhoneToolRunner`, and `ToolExecutor` (bus-driven validation, registry-owned fences, 30s confirmation expiry, 60s FIFO max-3 held-while-locked queue, honest verified/unverified/failed receipts, and capability reporting).
10. `ui` hosts the orb-centred `HomeScreen` (with Talk, Stop, typed command input, confirmation/receipt cards, permission & storage footer), the manifest-backed `ModelsScreen`, and `DiagnosticsHubScreen` (housing the existing Speech Spike, Orb Spike, Wake Measure, and Phase 1 Diagnostic screens).
11. Fifteen isolated domain packages (`audio`, `speech`, `orb`, `router`, `tools`, `phone`, `context`, `profiler`, `models`, `online`, `ledger`, `proactive`, `document`, `diagnostics`, `sync`) declare clear boundaries.
12. Allowed internal imports follow `ui -> controller/orb -> core`, `controller -> core`, `tools -> tools/core/phone`, every other module -> `core` only, and `core` -> nothing internal. Modules are joined only in `JarvisApplication`.
13. `orb` ports the approved GLSL ES 1.00 particle orb shader to `GLSurfaceView` ES 2.0 (FULL/LIGHT tiers, notch entrance animation, `WindowManager` transparent overlay, frame-budget collector).
14. `speech` hosts `SherpaSpeechEngine` and `WakeListeningService` (user-started microphone FGS for wake measurement, mutually exclusive with Speech Spike and Talk).
15. `diagnostics` persists append-only `JourneyLog` JSONL records (no audio, no transcripts) and computes `WakeStats`.
