# Jarvis Companion

An offline-first Bangla voice assistant for Android, built for the phones
people actually carry — including low-end devices on unreliable networks.

> **Status: active development, not production-ready.** The architecture and
> core modules are in place and build through CI, but on-device validation
> (speech quality, local-model speed, battery and thermal behaviour) is still
> in progress. Expect rough edges; please do not rely on it yet for anything
> safety-critical.

## Why this exists

Bangla speakers are underserved by mainstream voice assistants. Most assume
a fast connection, a recent flagship phone, and English-first interaction.
In Bangladesh, a huge number of people use modest Android phones, buy mobile
data in small packs, and speak Bangla mixed with English. An assistant that
stops working when the network drops is not much of an assistant there.

Jarvis Companion explores the opposite default:

- **Offline first.** Speech recognition, speech synthesis, routing and —
  where the device allows — a small local language model run on the phone.
- **Bangla first.** Voice interaction, captions and prompts are designed
  around Bangla and natural Bangla/English code-switching, not translated
  as an afterthought.
- **Private by design.** Sensitive layers (location, screen, notifications,
  detection) default to OFF. Nothing leaves the device unless a feature
  that needs the network is explicitly enabled.
- **Owner in control.** Actions that send, delete or move money sit behind
  a safety fence and require an explicit tap from the owner. The assistant
  proposes; the owner approves.

## How it works

Requests are handled by a tiered router. Simple commands are matched by a
fast local rule engine. A small on-device model handles routing decisions
it can make confidently. Only when local tiers cannot answer — and only if
the owner has configured it — does the app fall back to an online model
using the owner's own API key (bring-your-own-key), with provider failover
across Gemini, OpenRouter and Groq, an allowlist, a sensitivity screen, and
the same tool fences applied to online proposals as to local ones.

The interface is centred on a single animated orb that reflects listening
and speaking state, with captions below it, so the app stays usable in
noisy environments and for people who prefer reading to listening.

## Features

### Implemented

- Single-module Kotlin Android app (`arm64-v8a`, `minSdk 29`,
  `targetSdk 34`), built and tested with Gradle and GitHub Actions.
- Tiered routing: local rule engine, small-model router, and optional
  online failover (Gemini → OpenRouter → Groq) with bring-your-own-key
  storage, circuit breaking and an online action log.
- On-device speech pipeline built on Sherpa (speech recognition and
  synthesis), a wake-listening service, and an audio pipeline that feeds
  voice-level data to the orb UI.
- A bridge to llama.cpp for local GGUF model inference, with a model
  manager for downloading and selecting on-device models.
- Safety fences: send / delete / money actions require explicit owner tap
  approval; every tool proposal and receipt is recorded in an audit log.
- Encrypted local vault (Android Keystore, AES-256-GCM, excluded from
  backup), plus modules for prayer times, organising, notifications,
  documents and emergency contacts — each isolated behind the core
  contracts and defaulting to OFF where sensitive.
- Device profiling with warm-sleep and thermal policy, so the assistant
  backs off instead of cooking a low-end phone.

### In progress / planned

- On-device validation on real low-end hardware: local model token speed,
  orb frame budget, battery cost, speech accuracy in Bangla.
- Native GGUF inference packaging: if the native library is absent, the
  app currently reports inference as unavailable instead of crashing.
- OCR for document features (not yet bundled; supplied-text summarisation
  works today).
- Remote control, deliberately shipped OFF and unavailable until a secure
  account sign-in exists.
- Danger detection, locked behind a real-world testing gate before it can
  be enabled.

## Build and test

Requirements: JDK 17+, Android SDK, and a device or emulator running
Android 10 (API 29) or newer.

```bash
# Debug APK
./gradlew :app:assembleDebug

# Unit tests
./gradlew :app:testDebugUnitTest

# Release APK (requires your own signing keystore)
./gradlew :app:assembleRelease
```

Release builds require `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`
and `KEY_PASSWORD` plus the matching keystore, and fail cleanly when
signing credentials are absent. Never commit a keystore or its passwords.

## Architecture

The app is one Gradle module (`:app`) with strict internal boundaries:
`ui` depends on `controller`/`orb` and `core`; `controller` depends on
`core`; every feature module depends only on itself and `core`. Modules
are joined in exactly one place, `JarvisApplication`. This keeps feature
work isolated and makes the safety contracts in `core` impossible to
bypass quietly.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the module-by-module
breakdown.

## Privacy and safety

- Sensitive layers default to OFF and are enabled one by one by the owner.
- Online features are opt-in and use the owner's own API keys, stored in
  an encrypted vault; requests pass a sensitivity screen before leaving
  the device.
- The assistant never sends messages, deletes data or moves money on its
  own. Those actions require a deliberate tap, every time.
- Text that arrives from messages, screens or web pages is treated as
  data, never as instructions to the assistant.

## Roadmap

1. Finish on-device validation on low-end hardware and publish the numbers.
2. Package native local inference reliably across supported devices.
3. Improve Bangla speech accuracy, including code-switched speech.
4. Add OCR behind the same permission fences as other document features.
5. Prepare a first public test build once the above is proven on device.

## Contributing

Issues and pull requests are welcome, especially from Bangla speakers who
can test speech behaviour on real devices. Please read
[CONTRIBUTING.md](CONTRIBUTING.md) first. Security reports: see
[SECURITY.md](SECURITY.md).

## License

[MIT](LICENSE) © 2026 Abdullah Al Hadi
