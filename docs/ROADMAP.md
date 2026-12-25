# Roadmap

Jarvis Companion is in active development and not production-ready yet.
This roadmap tracks the work that matters most for Bangla voice
assistance on low-end Android phones with unreliable networks.

## Now

- [ ] On-device validation on low-end hardware (speech quality,
      local model routing, battery and memory use)
- [ ] First public release with a signed APK and release notes
- [ ] Screenshots and a short demo in the README
- [ ] Online web-search route for current information, with a
      clearly named default provider and user-visible source links

## Next

- [ ] Bangla text-to-speech quality pass with real user feedback
- [ ] Issue templates and good-first-issue labels for contributors
- [ ] Documented BYOK setup for each online failover provider
- [ ] Accessibility pass: larger touch targets, caption-first UI

## Later

- [ ] Plugin/tool interface documented for third-party skills
- [ ] F-Droid friendly build variant without proprietary services
- [ ] Community testing group for Bangla speakers on modest devices

## Principles

- Offline first: core voice tasks must work without a network.
- Privacy by default: keys stay on the device, actions that send,
  delete, or spend require explicit tap approval.
- Honest status: implemented, in-progress, and planned work are
  labelled as such in the README.
