# Changelog

All notable changes to Jarvis Companion will be documented here. The
project has not made a public release yet, so there are no versioned
entries — development notes live under Unreleased until the first tagged
build.

## Unreleased

### Added

- Tiered routing: local rule engine, small-model router, and opt-in online
  failover (Gemini, OpenRouter, Groq) with bring-your-own-key storage.
- On-device speech pipeline (Sherpa) with wake listening and an
  orb-centred UI with captions.
- Safety fences requiring explicit owner tap approval for send, delete
  and money actions, with a full audit log.
- Encrypted local vault (Android Keystore, AES-256-GCM, backup-excluded).
- Feature modules for prayer times, organising, notifications, documents
  and emergency contacts, each isolated behind core contracts and
  defaulting to OFF where sensitive.
- Device profiling with thermal and warm-sleep policy for low-end phones.
- MIT license and public documentation (README, architecture,
  contributing and security guides).

### Known limitations

- On-device validation on low-end hardware is still in progress; speech
  accuracy, local-model speed and battery figures are not yet published.
- Native GGUF inference reports unavailable when the native library is
  absent, instead of crashing.
- No OCR yet; document features work on supplied text.
- Remote control and danger detection are intentionally gated off.
