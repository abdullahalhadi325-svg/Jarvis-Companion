# Contributing to Jarvis Companion

Thanks for your interest. This is a small, actively developed project, and
the most valuable contributions right now are honest test reports from
real devices — especially low-end Android phones and Bangla speech.

## Before you start

- Read the status note in the [README](README.md): the project is in
  active development and not production-ready.
- Check existing issues before opening a new one.
- For anything large, open an issue first so we can agree on the approach
  before you write code.

## Reporting bugs

A useful report includes:

- Device model, Android version and RAM.
- What you said or tapped, what you expected, and what happened.
- Whether the relevant layer was enabled, and whether you were online.
- Logs or screenshots if you can share them safely. Never include API
  keys, passwords, or private messages.

## Speech and language feedback

If you speak Bangla, reports about recognition mistakes are gold: the
phrase you said (Bangla script or transliteration), what the app heard,
and your dialect/region if you are comfortable sharing it. Code-switched
Bangla/English examples are especially welcome.

## Code contributions

- Keep the dependency rules in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).
  Feature modules depend only on themselves and `core`.
- Never weaken the safety fences. Send/delete/money actions must keep
  requiring explicit owner approval, and sensitive layers must keep
  defaulting to OFF.
- No secrets in code or commits: no API keys, keystores or passwords.
- Run `./gradlew :app:testDebugUnitTest` before opening a pull request,
  and describe any on-device testing you did (device + Android version).
- Small, focused pull requests are reviewed faster than large ones.

## License

By contributing, you agree that your contributions are licensed under the
project's [MIT License](LICENSE).
