# Product

<!-- impeccable:product-schema 1 -->

> Confirmed by Ben on 2026-12-25. Where this differs from `docs/spec.md`, the spec wins.

## Platform

android

## Users

The owner, Ben Marini, on one Android phone with one vacuum (Roborock Qrevo Curv). The code is public so others can build it for a similar vacuum, but it is a personal project and not on the Play Store.

## Product Purpose

Start a Roborock routine, or pause, resume and dock the vacuum, with one tap from the home screen, without opening the Roborock app.

Success means the tap does what was meant, and the widget is honest about what happened. It must never start the vacuum when nobody meant to, claim something worked when that is unknown, or drain the battery.

## Positioning

The routines and the Pause, Resume and Dock controls sit on the home screen itself, and every tap is guarded: one tap never starts a routine or resumes a clean twice, and nothing is sent more than 20 seconds after the tap.

## Operating Context

The home screen widget is the main surface. The app is for logging in, adding the widget, and choosing, naming and ordering routines and their emoji; it does not start routines itself.

## Capabilities and Constraints

- Routines plus Pause, Resume and Dock. Pause and Resume share one Play/Pause key; Dock has its own. The widget does not poll, so the app reads the vacuum's status at the tap. When in doubt, it pauses.
- The widget shows the first four visible routines. In its narrowest size it shows only the logo, Play/Pause and Dock.
- Relies on Roborock's unofficial cloud API, so it can change without notice. Supports protocol 1.0.
- Network calls happen only on log in, Refresh and a button tap. No polling.
- "Sent" means Roborock's cloud accepted a routine, not that the vacuum moved. "Paused", "Resumed" or "Docking" with the orange dot means the vacuum itself confirmed it. An unclear result reads "Check vacuum".
- Login secrets are encrypted on the phone and nothing sensitive is logged.
- Out of scope: vacuum status, battery, maps, several vacuums at once, Play Store.

## Brand Commitments

- The app is "Robo Widget"; the fake-data build is "Robo Demo".
- The widget design Ben chose is a grid of big light keys: logo, double-width Play/Pause and Dock on top, routines with emoji below. See `docs/spec.md`, "Look".
- The logo key uses Roborock's mark on their red and opens the Roborock app. Our own app icon is our own drawing: a white Play/Pause key on stone, with an orange dot.
- App and widget share the Inter typeface and one orange accent, in light and dark. The app uses off-white and stone neutrals.
- The widget's card and keys take soft tints from the wallpaper (Material You). The orange, the red logo key and the app stay fixed.

## Evidence on Hand

- Screenshots in `docs/screenshots/`.
- The chosen widget mock and its geometry in `docs/explorations/widget-tiles.html` and `docs/explorations/gen_tiles.py`.
- A demo build with fake data and no network access.

## Product Principles

1. Never start the vacuum by accident.
2. Never claim success without a clear reply.
3. Pause and Dock stay available.
4. Do nothing in the background that the user did not ask for.

## Accessibility & Inclusion

From the spec: keys are drawn about 47x72dp in the default size, and their tap zones also cover the gaps between them; drawn controls carry content descriptions with the full name and state, text on keys grows with the system setting up to 1.15x, and the orange status colour always comes with a word.
