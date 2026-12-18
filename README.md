# Jarvis Companion

Packet ID: `P1-A`

> **Limits**: P1-A implements the input path only (`Talk -> Listening -> audio frames/level -> final transcript -> L0 proposal`), without tool execution, real STT wiring into the bus, or home-screen redesign. The transparent orb overlay requires `SYSTEM_ALERT_WINDOW` permission; the manual Orb Spike overlay lives only while the app process is alive and is removed when the Activity is destroyed. Wake listening runs only while explicitly started by the user from the foreground app (with a persistent microphone foreground-service notification); there is no wake-from-killed-app behavior.

## Build & Test

- Debug APK: `./gradlew :app:assembleDebug`
- Release APK: `./gradlew :app:assembleRelease` (requires `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` plus the release keystore; release builds fail if signing credentials are absent)
- Unit tests: `./gradlew :app:testDebugUnitTest`

## Architecture Summary

1. Single Gradle module (`:app`) targeting `com.hadi.jarvis.companion` on `arm64-v8a` (`minSdk 29`, `targetSdk 34`).
2. `core` defines immutable contracts: `JarvisEvent`, `ToolProposal`, `ActionReceipt`, `ToolResult`, `BrainTier`, `FenceLevel`, `BusEnvelope`, `EventBus`, `JourneyEntry`, and `JourneyLogSink`.
3. `FenceLevel.RED` marks send, delete, and money actions that require explicit owner finger approval.
4. `controller` hosts `AppEventBus`, `InMemoryJourneyLog` (500-entry RAM ring), and `ConversationController` exposing `StateFlow<JarvisState>`.
5. `JarvisState` models `Idle`, `Listening`, `Thinking`, `Speaking`, `Working`, `Confirming`, and `Error(message)`.
6. Fourteen isolated domain packages (`audio`, `speech`, `orb`, `router`, `tools`, `context`, `profiler`, `models`, `online`, `ledger`, `proactive`, `document`, `diagnostics`, `sync`) declare clear responsibilities.
7. Allowed internal imports follow `ui -> controller/orb -> core`, `controller -> core`, every other module -> `core` only, and `core` -> nothing internal. Modules are joined only in `JarvisApplication`.
8. `audio` owns the Phase 1-A capture pipeline (`AudioPipeline`, `AndroidAudioFrameSource`, `AudioFrameRingBuffer`) with 16 kHz mono PCM16 20 ms frames, 2 s RAM ring buffer (0.5 s pre-roll), 50-frame per-consumer queues, and RMS voice-level metering.
9. `router` hosts `L0RuleEngine` (Bengali/Banglish/English matching across the 9 frozen SAFE tools + stop) and `L0RouterBusAdapter` alongside `TierRoutingPolicy`.
10. `orb`, `speech`, and `diagnostics` remain intact for Orb Spike, Speech Spike, and Wake Measure.
