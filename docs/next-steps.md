# Next steps

Open work, for people and agents working at the same time. Last checked 2026-12-25.

**This repo is public.** Keep names, addresses, room setups, device ids and keys out of this file.

## How to share the work

1. Run `git fetch`, then `git branch -a`. A branch named `task/<id>` means someone has that task.
2. Claim a task by creating its branch, such as `task/hue-doc`, in its own worktree. One task per branch.
3. Check "Waits for" first. Don't start a task whose blocker is still open.
4. When it's done, tick it here in the same commit and add how it was checked. Add new work you find.
5. Ask the owner before any push to GitHub, and before changing the repo's name or the apps' scope.

One phone and one vacuum are shared. Before installing, check which build is on the phone and tell the other sessions. Only one agent may test on the vacuum at a time.

## Where things stand

- **Robo Widget is finished.** It was tested on the real vacuum, and the final build is on the owner's phone.
- **Hue Widget is being built** in the old private repo, on the branch `philips-hue-widget`, with a shared `widgetkit` module. Nothing from it is here yet.

## Can start now

- [ ] **`hue-build`: finish the Hue widget** (in the old private repo). *Already taken by the Philips Hue session.*
  - [ ] Build the home screen widget
  - [ ] Then tap every key in the Hue demo on an emulator, in light and dark, and save a screenshot of each widget state in `docs/screenshots/hue/`
  - [ ] Back up the Hue branches: on 2026-12-25 they were on one computer only. Push them to the private repo, with the owner's OK
  - [ ] Review the app screen and pairing (both built), then merge them into `philips-hue-widget`
  - [ ] Finish the before and after checks of the shared `widgetkit` module
  - [ ] Review by another model, and fix what is real
  - [x] Bridge timer test: passed on the owner's real Bridge, 2026-12-25. A timer turned the lights off, and a second one could be cancelled
  - [ ] With the owner: pair with the real Bridge and try every key on real lights
  - [ ] The owner removes the test key from the Hue account. The test script couldn't
  - [x] Merge in `6208511`, the final Robo Widget code (checked in git, 2026-12-25)
  - [ ] Give a ready commit, and say what was tested where
- [ ] **`hue-doc`: write a public page about the Hue widget**, `docs/hue.md`: what the keys do, the sending rules, the parts of the Hue API it uses. Write it from the private spec, without details of the owner's home. Recheck it against the ready commit.
- [ ] **`install-script`: one safe way to install on the shared phone**, such as `scripts/install-phone.sh`. Worktrees keep files apart, but every build has the same app id, so each install replaces the last one.
  - [ ] Takes the APK and the device serial, and refuses to guess between devices
  - [ ] Keeps a note on the phone for each app: the build's sha256, commit, branch and time. It holds no names or account details
  - [ ] Before installing, compares the app on the phone with that note and with the caller's last install. If someone else installed a build since, or there is no note, it stops and shows what is there. Only an explicit option replaces it
  - [ ] Checks again before every retry, so a dropped cable can't hide someone else's install
  - [ ] Installs with `install -r` so the login and settings stay, never uninstalls, and checks the sha256 afterwards
  - [ ] Works for both widgets. Tested with two different builds on an emulator, then named in `AGENTS.md` as the only way to install on the phone

## Waits for `hue-build`

- [ ] **`carry-over`: bring `hue/` and `widgetkit/` here**, with the move of `app/` to `robo/`, as one patch, `git diff 6208511 <ready commit>`, never with the old history. *Already taken by the session on the `hue-widget` branch, which also keeps this file up to date.*
  - [ ] Leave out `docs/superpowers/` and `hue-test/`
  - [ ] Read the whole diff as a stranger would. Run gitleaks, and search for personal and work details it can miss
  - [ ] Use screenshots from the demo only

## Waits for `carry-over`

These can run at the same time:

- [ ] **`two-widget-docs`:** README, AGENTS, PRODUCT, DESIGN and architecture cover both widgets and the new folders (`app/` becomes `robo/`)
- [ ] **`checks`:** all tests, debug and release builds and lint for every module, and both demos on an emulator. Never run the real Hue app's Bridge search on an emulator: it reaches the real network
- [ ] **`vacuum-test`:** run it once on the final build. The sending logic only moved, but `WidgetWork.kt` now uses helpers from `widgetkit`. See below
- [ ] **`double-tap-gap`:** if Android kills the app right after a double tap on Play/Pause, before the second job starts, the clean just paused could resume (`WidgetWork.kt`). Rare, and accepted for now. Starting earlier would clash with the move to `robo/`. Needs `vacuum-test` afterwards

## Waits for everything above

- [ ] **`review`:** adversarial review by a model that wrote none of the code. Fix what is real, and list what was rejected and why
- [ ] **`release`:** the owner approves, then push. Install the final builds on the phone
- [ ] **`old-repo`:** when nothing there is needed any more, the owner approves removing its leftover workspaces. The repo stays private

## The vacuum test

Needs the owner's permission. Start with the vacuum docked, watch its real status, and end with it docked. Read each key's position from the screen first: the widget can move.

| Tap | Expected | Then wait |
|---|---|---|
| A routine | It starts cleaning | until it cleans |
| Play/Pause | Paused | 20 s |
| Play/Pause | Resumed | 5 s |
| Play/Pause | Paused | 20 s |
| Dock | Heads home | 3 s |
| Play/Pause | Paused. Must not start cleaning | 20 s |
| Dock | Goes home and charges | |

Last passed on 2026-12-25.

## Decided, don't reopen

- The Hue key for lights that are on stays a fixed yellow in version one.
- Tapping the empty space under a routine's name at large text sizes does nothing.
- A routine named only with an emoji is read out twice by a screen reader.
