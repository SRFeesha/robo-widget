# Robo Widget: guide for coding agents

A personal Android home screen widget that starts Roborock routines and pauses, resumes or docks the vacuum. **A mistake here can physically start a robot in someone's home.** Read this before changing anything.

## Read what the task needs

| Task | Read |
|---|---|
| Any behavior | [docs/spec.md](docs/spec.md). It wins over every other document |
| Finding your way in the code | [docs/architecture.md](docs/architecture.md) |
| Network or protocol | [docs/roborock-api.md](docs/roborock-api.md) |
| Anything visual | [DESIGN.md](DESIGN.md), then "Look" in the spec |
| What the product is for | [PRODUCT.md](PRODUCT.md) |
| Picking up open work | [docs/next-steps.md](docs/next-steps.md). Claim a task there before starting |

## Never break these

1. **Nothing sends twice.** No retries at any layer: OkHttp, MQTT, WorkManager.
2. **Nothing sends late.** 20 seconds after the tap, the answer is no.
3. **Never claim success without a clear reply.** No reply, or one we can't read, is "Check vacuum".
4. **When in doubt, Play/Pause pauses.** It must never start a new clean.
5. **Pause and Dock stay available,** also when storage is damaged.
6. **No network except on log in, Refresh and a tap.** No polling.
7. **No secrets in logs, errors, tests or commits:** email, tokens, device ids, keys, raw server replies.

The exact rules and their exceptions are in the spec, "Sending rules".

## Build and test

JDK 17 and Android SDK 36; see the [README](README.md).

```sh
./gradlew testRealDebugUnitTest assembleRealDebug assembleDemoDebug assembleRealRelease lintRealDebug
```

Release builds remove unused code and resources, so keep `assembleRealRelease` in the check. It only proves that the app builds: after changing how taps or workers start, also tap the keys in a demo release build on an emulator. Android and Glance create some classes by name, and those need a rule in `app/proguard-rules.pro`.

- Try interface changes in the demo app on an emulator. It has no network access.
- Never run the real app's keys, or the scripts in `phase1/`, without the owner's permission: they move a real vacuum.
- Pass `-s SERIAL` to `adb`, so an install never lands on the wrong device.
- Known lint warnings: newer library versions exist, AES-ECB (the vacuum's protocol needs it), and a few KTX suggestions.

## This repo is public

Everything committed here can be read and copied by anyone, for good.

- `main` is the only long-lived branch. Work on a branch, and merge or push only with the owner's OK.
- Commit with a GitHub noreply address, never a personal or work email. Check with `git config user.email`. Leave signing off if the key carries a personal address.
- Before a push, scan with `gitleaks git .`. Four known hits are fake: two in `DemoBackend.kt`, one in `ProtocolTest.kt`, one in `mqtt_vectors.json`.
- gitleaks doesn't know private names. Also look for local paths, real room names, screenshots of a real account, and private package servers in lockfiles.

## Working here

- Behavior changed? Update the spec in the same commit, and add a test that fails without the change.
- Colors, type, sizes or key states changed? Update `DESIGN.md`, and the screenshots in `docs/screenshots/` if they no longer match.
- Decisions marked "(Ben)" in the spec, or "Chosen by Ben", are the owner's (Ben Marini). Ask before changing them.
- Match the existing style: small files, comments that say why, plain words in the interface.
- `docs/explorations/` holds earlier design directions. Only `app-icon.svg`, `widget-dynamic-color.html` (option 2, color), `widget-tiles.html`, `gen_tiles.py` and `key()` in `gen_buttons.py` describe the current widget.
