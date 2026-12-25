# Dynamic color exploration

Ben chose option 2, card and keys, on 2026-12-25 (see "Widget color" in `docs/spec.md`, which also records how it was built). Open `../widget-dynamic-color.html` (no server needed). Keys: 0 to 3 show one option on all wallpapers, A compares them.

On a phone, or anywhere scripts are blocked, open `../widget-dynamic-color-phone.html` (`npm run build:phone`).

`npm install`, then `npm run build` writes the page and `npm run check` compares the drawing with `gen_tiles.py` and measures contrast for the five wallpapers and 360 hues.

Colors come from Google's Material color library (Tonal Spot, Android's default style), using Android's `system_accent` steps at about today's lightness. A real phone may differ slightly. The wallpapers are drawn in code.

## What happens when the wallpaper changes
Tested on 2026-12-25 on an Android 16 emulator (Pixel launcher), before the widget was changed, with a patched copy of the demo app and the system colors changed through settings. The finished widget was later checked on a real phone with Android 15, where it also followed a color change.

| | Color drawn into the bitmap (how the card worked then) | White shape, tinted by the launcher |
| --- | --- | --- |
| App running | Stayed old, even after opening the app | Changed by itself |
| App not running | Stayed old until the app was opened | Changed by itself |

The widget now uses the second way; see "Widget color" in `docs/spec.md`. The notes below describe the code before that.

- Why it stayed old while running: `RoboApp.onConfigurationChanged` compares only dark mode, font size and density, and `KeyWidget` keeps its drawing until one of those changes.
- What would work: draw the tinted parts as white shapes and give each one `ColorFilter.tint(ColorProvider(android.R.color.system_accent…))`. The launcher fills in the color, so it needs no periodic updates and no running app.
- Card only: the card and the thin outline around the keys become tinted layers under today's bitmap.
- Card and keys, or full: the key rim, face, pressed face, failed face, icons and text also become layers. More bitmaps per update, so check the size limit on the wide widget.
- Three colors here (the pressed key, the outline, option 3's key top) sit between two Android steps. They need a half-transparent layer or the nearest step.
