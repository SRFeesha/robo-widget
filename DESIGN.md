---
name: Robo Widget
description: A home screen panel of big light keys for a robot vacuum
colors:
  key-top: "#F1F0EE"
  key-bottom: "#FFFFFF"
  key-pressed: "#DAD8D3"
  key-edge: "#CCCAC5"
  key-ring: "#BCBAB5"
  key-ring-dark: "#0F0D0C"
  card: "#E9E7E4"
  card-dark: "#1C1917"
  ink: "#292524"
  on-ink: "#FAF9F7"
  just-happened: "#F26A2A"
  burnt-orange: "#9A3A0C"
  soft-orange: "#FDA574"
  roborock-red: "#E90027"
  roborock-red-deep: "#C90022"
  page: "#FAF9F7"
  page-dark: "#1C1917"
  row: "#F0EDE9"
  row-dark: "#282320"
  muted-ink: "#57534E"
  muted-ink-dark: "#CFC5BB"
  error: "#9A2E1A"
  error-dark: "#FFB49D"
typography:
  headline:
    fontFamily: "Inter"
    fontSize: "28sp"
    fontWeight: 400
    lineHeight: "36sp"
  title:
    fontFamily: "Inter"
    fontSize: "16sp"
    fontWeight: 500
    lineHeight: "24sp"
  body:
    fontFamily: "Inter"
    fontSize: "16sp"
    fontWeight: 400
    lineHeight: "24sp"
  key-label:
    fontFamily: "Inter"
    fontSize: "10dp"
    fontWeight: 500
  key-label-wide:
    fontFamily: "Inter"
    fontSize: "12.5dp"
    fontWeight: 500
rounded:
  key: "14dp"
  key-wide: "18dp"
  row: "20dp"
  card: "28dp"
spacing:
  key-gap: "5dp"
  key-gap-wide: "8dp"
  row-gap: "9dp"
  row-gap-wide: "13dp"
  card-margin: "11dp"
  card-margin-wide: "14dp"
  screen-margin: "24dp"
  screen-gap: "14dp"
components:
  key:
    backgroundColor: "{colors.key-bottom}"
    textColor: "{colors.ink}"
    typography: "{typography.key-label}"
    rounded: "{rounded.key}"
  key-sending:
    backgroundColor: "{colors.key-pressed}"
    textColor: "{colors.ink}"
  key-success:
    backgroundColor: "{colors.key-bottom}"
    textColor: "{colors.burnt-orange}"
  key-failure:
    backgroundColor: "{colors.ink}"
    textColor: "{colors.on-ink}"
  key-roborock:
    backgroundColor: "{colors.roborock-red}"
    textColor: "{colors.key-bottom}"
  routine-row:
    backgroundColor: "{colors.row}"
    textColor: "{colors.ink}"
    rounded: "{rounded.row}"
---

# Design System: Robo Widget

Taken from the code on 2026-12-25. The values live in `KeyArtwork.kt`, `WidgetGrid.kt`, `RobotTheme.kt` and `res/color*/widget_*.xml`. The key and card colors in the list above are the original neutrals, which the wallpaper tints now stand in for: exact steps are under "Widget color" in the spec; the behavior behind each state is in [docs/spec.md](docs/spec.md).

## Overview

**Creative North Star: "A small panel of real keys"**

The widget looks like something you press: big light keys on a softly tinted card, each with a thin edge and a short soft shadow. It sits on a home screen among other things, so it stays calm until something happens. Then the key you pressed tells you, on the key itself.

The app is the quiet back room: one screen, the same materials, standard Material components.

**Key Characteristics:**
- Big keys, few of them, one job each
- A widget tinted by the wallpaper, an app in stone neutrals, and one orange accent in both
- Every result is a word, never only a color
- The same keys in light and dark; only the card changes

## Colors

The widget's card and keys follow the wallpaper; the app uses fixed warm neutrals. Both work in black and white, plus one orange.

### Primary
- **Just-happened orange** (#F26A2A): the dot on a key after a success. Marks only what just happened.
- **Burnt orange** (#9A3A0C): success words on a key, and the app's buttons and switches in light mode.
- **Soft orange** (#FDA574): the app's buttons and switches in dark mode.

### Neutral
- **Key** (`system_accent2_50` to `_10`, top to bottom): every idle key, light in both modes.
- **Card** (`_100`, dark `_900`): behind the keys.
- **Ink** (`_900`): icons and text on keys. A failed key is `_800` with `_50` text.
- **Warm ink** (#292524): text in the app.
- **Page** (#FAF9F7, dark #1C1917) and **row** (#F0EDE9, dark #282320): the app screen.

### Not ours
- **Roborock red** (#E90027 to #C90022): only the logo key, which opens Roborock's app.

### App icon
One white key with Play/Pause and the orange dot, on stone (#E9E7E4). Fixed colors, except when the phone uses themed icons. The one place where the dot doesn't mean something just happened.

### Named Rules
**The Just Happened Rule.** Orange on the widget means "this just happened". It never decorates, and always comes with a word.

**The Wallpaper Rule.** The launcher tints the card and keys, so they change with the wallpaper even when the app isn't running. Never draw a system color into a bitmap. The orange, the success words and the red logo key never change.

## Typography

**One family:** Inter, regular and medium. Emoji use the system emoji font.

The app uses Material 3's type scale with Inter, so it follows the system text size.

Text on keys is drawn, not laid out: 10dp medium, 12.5dp in the wide size. It grows with the system setting up to 1.15x, then stops, because a key can't grow. Text that doesn't fit shrinks to 80%, then ends in "…". The full name and state are always in the content description.

## Layout

The widget is always landscape: a card at its own size, centred in the space it gets, scaled down to fit and never up. Around it, nothing is drawn or tappable.

| Space | Card | Shows |
|---|---|---|
| Under 200dp wide | 146x176dp | Play/Pause on top; logo and Dock below |
| 200 to 299dp | 226x176dp | Logo, Play/Pause (two columns), Dock; routines below. Icons and emoji only |
| 300dp and up | 356x222dp | The same, with names |

One to four routines share the bottom row evenly. Tap zones split the gaps between keys, so there is no dead space between two keys.

The app is one scrolling column with 24dp margins and 14dp between items, at most 600dp wide on large screens.

## Elevation & Depth

Depth is small and physical, on keys only: a short soft shadow (1 to 1.5dp down, 2dp blur), a thin ring, an edge, then the surface. Pressing moves the surface 1.5dp down. The app itself is flat and separates rows by tone.

## Shapes

Everything is a rounded rectangle, rounder as it gets bigger: keys 14dp (18dp wide), app rows 20dp, card 28dp. Icons are rounded line drawings, with a 2 to 2.5 stroke on a 20 unit grid.

## Components

### Keys
The signature component. A widget can't show a finger pressing, so the pressed look means "sending".

| State | Look | Lasts |
|---|---|---|
| Idle | Light, icon or emoji | |
| Sending | Darker, 1.5dp lower, "Sending" or the action under the icon | Until the answer |
| Success | Orange dot top right, word in burnt orange | About 4 s |
| Failure | Inverted: dark key with light text and the reason, up to two lines | About 60 s |

- **Logo key:** white mark on Roborock red, always there, never changes state.
- **Wide key:** "Log in" or "Choose routines" takes the place of the routines and opens the app.

### Routine rows, in the app
Emoji and name (tap to edit), move up, move down, and a switch for showing it on the widget. Every target is at least 48dp high. From 1.5x text size the controls move to their own line, so names don't break mid-word.

### Buttons, fields and dialogs
Material 3 as it comes, with the colors above. One filled button per screen; the rest are text buttons.

### Notices
Plain text right under the buttons that caused it, in the error color when something failed. Screen readers announce it.

## Do's and Don'ts

### Do:
- **Do** put the result on the key that was pressed.
- **Do** say what happened in a word or two: "Paused", "Check vacuum", "No internet".
- **Do** check every change in light, dark, on a few wallpaper colors and at the largest text size.
- **Do** keep all keys the same size within a row, except Play/Pause.

### Don't:
- **Don't** use color alone to say something.
- **Don't** use Roborock red for anything but the logo key.
- **Don't** make keys dark in dark mode; a dark key means a failure.
- **Don't** add glow, glass or heavy shadows.
- **Don't** show status the app doesn't know, such as battery or "cleaning".
