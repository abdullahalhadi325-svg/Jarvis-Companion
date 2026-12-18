# Jarvis Companion

Packet ID: `P0-01`

## Build & Test

- Debug APK: `./gradlew :app:assembleDebug`
- Release APK: `./gradlew :app:assembleRelease` (requires `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` plus the release keystore; release builds fail if signing credentials are absent)
- Unit tests: `./gradlew :app:testDebugUnitTest`

## Architecture Summary (10 Lines)

1. Single Gradle module (`:app`) targeting `com.hadi.jarvis.companion` on `arm64-v8a` (`minSdk 29`, `targetSdk 34`).
2. `core` defines immutable contracts: `JarvisEvent`, `ToolProposal`, `ToolResult`, `BrainTier`, and `FenceLevel`.
3. `FenceLevel.RED` marks send, delete, and money actions that require explicit owner finger approval.
4. `controller` hosts `ConversationController`, consuming `JarvisEvent` and exposing `StateFlow<JarvisState>`.
5. `JarvisState` models `Idle`, `Listening`, `Thinking`, `Speaking`, `Working`, and `Error(message)`.
6. Fourteen isolated domain packages (`audio`, `speech`, `orb`, `router`, `tools`, `context`, `profiler`, `models`, `online`, `ledger`, `proactive`, `document`, `diagnostics`, `sync`) declare clear responsibilities.
7. Allowed internal imports follow `ui -> controller -> core`, every other module -> `core` only, and `core` -> nothing internal.
8. `ui` renders Material 3 Compose screens (`HomeScreen`, `ModelsScreen`) driven by `JarvisCompanionTheme` tokens (`#0A0A0B` background, `#A3E635` accent).
9. `PackageBoundaryTest` enforces the `ui -> controller -> core` and `module -> core` allowlist on every test run.
10. No permissions, background services, backup, networking, databases, or ML runtimes are included in `P0-01`.
