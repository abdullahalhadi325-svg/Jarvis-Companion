# Security Policy

Jarvis Companion handles voice, personal data and — only with explicit
owner approval — actions like sending messages. Security reports are
taken seriously even though the project is still in active development.

## Reporting a vulnerability

Please do not open a public issue for a security problem. Instead, email
**contact@futurebuildersvs.indevs.in** with:

- A description of the issue and where it lives in the code.
- Steps to reproduce, ideally on a named device and Android version.
- The impact you believe it has (data exposure, fence bypass, key leak…).

You should receive an acknowledgement within a few days. Please give a
reasonable window to fix the issue before disclosing it publicly.

## Scope notes

Things that are especially in scope:

- Any way to execute a send/delete/money action without owner tap approval.
- Any path where sensitive data leaves the device without the relevant
  layer being enabled, or bypasses the sensitivity screen.
- Weaknesses in the encrypted vault or API-key storage.
- Prompt-injection paths where message/screen/web text is treated as
  instructions instead of data.

Known deliberate limitations (not vulnerabilities): remote control is
unavailable by design, danger detection is gated off pending real-world
testing, and online features require the owner's own API keys.
