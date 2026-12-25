# Architecture

Jarvis Companion is a single Gradle module (`:app`, package
`com.hadi.jarvis.companion`) targeting `arm64-v8a`, `minSdk 29`,
`targetSdk 34`. The interesting part is not the module count — it is the
dependency discipline inside the module.

## Dependency rules

- `ui -> controller/orb -> core`
- `controller -> core`
- `tools -> tools/core/phone`
- Every other feature module -> `{itself, core}` only
- `core -> core`

Modules are joined in exactly one place: `JarvisApplication`. A feature
cannot reach sideways into another feature; it talks through the immutable
contracts in `core`. That keeps the safety model enforceable: there is no
quiet path around the fences.

## Core contracts

`core` defines the shared vocabulary as immutable types: `JarvisEvent`,
`ToolProposal`, `ActionReceipt`, `FenceLevel`, `LayerId`, `LayerState`,
`LayerGate`, `AuditKind`, `AuditEntry` and `AuditLog`. It also holds the
`SensitivityScreen` (which inspects content before anything leaves the
device), a `SentenceChunker` for streaming speech, and a small pure-Kotlin
`SimpleJson` so the core has no external dependencies.

### Safety fences

`FenceLevel.RED` marks actions that send, delete or move money. A RED
proposal can only execute after explicit owner approval
(`ConfirmationMethod.TAP`). Every proposal and its outcome are written to
the audit log, so the owner can always answer "what did the assistant do,
and did I approve it?"

Sensitive layers — detection, location, screen, notifications — are
separate `LayerId`s, each defaulting to OFF, each enabled deliberately by
the owner through the permission wizard.

## Conversation flow

`controller` hosts `JarvisEventBus`, `InMemoryJourneyLog` and
`ConversationController`, exposing state as `StateFlow<JarvisState>` to
the UI. Partial speech results can start routing early, but no action
executes on partial understanding alone.

## Routing tiers

`router` contains `L0RuleEngine` (fast deterministic command matching),
`SlmRouter` (small local model routing), `LocalLlmEngine` and
`TierRoutingPolicy`, which decides which tier may answer a given request
based on confidence, device state and owner settings.

`models` hosts `BrainModelManager` (download, storage and selection of
on-device models) and `RealLlamaEngineBridge` (llama.cpp / GGUF). When the
native library is absent, inference reports `InferenceEngine.State.Error`
and the app degrades gracefully instead of crashing.

`profiler` provides `DeviceProfiler` and `WarmSleepAndThermalPolicy`, so
routing decisions account for battery and heat on low-end hardware.

## Speech and audio

`speech` wraps Sherpa for on-device recognition and synthesis
(`SherpaSpeechEngine`, with an optional PCM RMS callback for voice level)
and provides `WakeListeningService`.

`audio` hosts `AudioPipeline`, `PcmRingBuffer` and
`AndroidAudioFrameSource`. The pipeline publishes a latest-only voice
level at roughly 50 Hz so the orb can react to speech without flooding
the UI thread.

## Orb UI

`orb` renders the central orb with a custom shader (`OrbShader.kt`) and a
warm gold accent (`#F2B544`). `OrbEnvelope` shapes how the orb responds
to voice level (attack, release, scale and glow), keeping motion smooth
and cheap on modest GPUs. Captions render below the orb.

`ui` hosts the orb-centred `HomeScreen`, `ModelsScreen`,
`OnlineBrainSettingsScreen`, `DiagnosticsHubScreen` (including an
offline-brain diagnostic screen), `SettingsHubScreen`, `LayersScreen`,
`PermissionWizardScreen`, `ActivityLogScreen` and `Mp3LayerConsoleScreen`.

## Online tier (opt-in)

`online` contains `OnlineKeyVault`, `OnlinePreferencesStore`,
`OnlineCircuitBreaker`, `OnlineActionLogStore`, `OnlineSseParser` and
`OnlineBrainDriverImpl`. Online access is bring-your-own-key with
failover across Gemini, OpenRouter and Groq, restricted by an allowlist,
screened by the sensitivity screen, and subject to the same tool fences
as local proposals. A circuit breaker stops repeated failing calls from
draining battery or quota.

## Phone tools

`phone` and `tools` implement Android system adapters behind a fenced
`ToolExecutor`. App launching uses `<queries>` `MAIN`/`LAUNCHER`
visibility rather than `QUERY_ALL_PACKAGES`, and reports results as
unverified when Android cannot confirm them.

## Feature modules

Each of these depends only on itself and `core`: `wizard` (setup),
`vault` (Keystore AES-256-GCM, excluded from backup via XML rules),
`prayer`, `organizer`, `notify`, `screen`, `ledger`, `context`,
`proactive`, `doctor`, `document` (no OCR dependency yet; supplied-text
summarisation only) and `emergency` (backup contact, theft/danger
scoring behind a real-world testing gate, remote control gate).

Remote control ships default OFF and unavailable until secure account
sign-in exists. Danger detection stays locked until its on-device testing
gate is passed. These are deliberate "not yet" states, surfaced honestly
in the UI rather than hidden.
