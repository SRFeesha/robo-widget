# Robo Widget: spec

Status: built, and in use on one phone. Decisions marked (Ben) were made by the owner, Ben Marini; ask before changing them. The rest are open to better ideas.
API calls, signatures, error codes and rate limits: [roborock-api.md](roborock-api.md). How the code is laid out: [architecture.md](architecture.md).

## Why
Start a Roborock routine, or pause, resume and dock the vacuum, with one tap from the home screen,
without opening the Roborock app. Made for personal use and tested with one vacuum (Qrevo Curv, model a135, protocol 1.0). Needs Android 12 or later.

**Anti-goals:** starting the vacuum when nobody meant to; claiming something worked when we don't know; draining battery.

## Decisions
- Routines plus Pause, Resume and Dock in version one (Ben). Pause and Resume share one Play/Pause key (Ben, 2026-12-24, replacing separate buttons): the widget doesn't poll, so the app reads the vacuum's status at the moment of the tap. Dock has its own key.
- Pause, Resume and Dock go through Roborock's cloud MQTT, not local Wi-Fi (Ben).
- Kotlin, Compose, Glance, WorkManager, DataStore, OkHttp, kotlinx.serialization. Single `app` module, package `design.youcancallmeben.robowidget`, minSdk 31, target/compile 36 (higher compile only if a library demands it).
- Eclipse Paho MQTT v5 client (the Python library speaks MQTT 5).
- Two product flavors: `real`, and `demo` (applicationIdSuffix `.demo`, label "Robo Demo") whose gateway is fake and never opens a network connection. Demo lets us test every state on an emulator.

### Approaches considered
| | For | Against |
|---|---|---|
| Native app talking to Roborock's cloud (picked) | works anywhere, no server | depends on an unofficial API |
| Home Assistant plus its widget | maintained by others | needs an always-on server |
| Local Wi-Fi control | faster | only at home, more code, routines need the cloud anyway |

## Sending rules (the important part)
One `Gateway` interface: `runRoutine(id)`, `playPause()`, `dock()`, plus login and refresh calls. Every send returns one of:

| Outcome | Meaning | Button text |
|---|---|---|
| Accepted | Routine: cloud replied `success == true` | Sent |
| Confirmed | Control: vacuum replied `ok` with our request id | Paused / Resumed / Docking |
| Refused(reason) | Clear refusal, or certainly never sent | Failed, or the reason if short: No internet / Log in / Nothing running |
| Unconfirmed | It may have arrived: timeout, connection lost after sending began, or a reply to a routine that we can't read | Check vacuum |

1. **Never send twice.** No automatic retry at any layer: OkHttp `retryOnConnectionFailure(false)`, no redirects followed for the execute call, MQTT QoS 0 and no auto-reconnect, worker never returns `Result.retry()`.
2. The worker commits an "attempted" marker for its work id to disk **before** any network call. If it starts and finds its own marker, the process died mid-send: report Unconfirmed, don't send.
3. **Never send late.** The tap time travels with the job. If the worker starts more than 20 s after the tap (Doze, reboot), don't send: Refused("Too late, tap again"). So no WorkManager network constraint: check connectivity at start and refuse with "No internet".
4. Jobs are expedited unique work (`RUN_AS_NON_EXPEDITED_WORK_REQUEST` fallback, policy KEEP).
   - All routines share one unique name, so a second routine tap while one is being sent is ignored. After Accepted, taps on that same routine are ignored for 10 s.
   - Play/Pause and Dock each have their own unique name. **Neither is ever blocked by anything except the same button already sending**, and for Play/Pause one more tap waits (see 6). No cooldown on them, apart from the double-tap rule in 6.
5. Overall limit 20 s per job (HTTP call timeout 15 s; MQTT connect 10 s, reply 10 s).
6. **Play/Pause** asks `get_status` once (up to 3 s), then sends at most one command. **When in doubt, it pauses.**
   - **Resume** only when a paused job is certain: `state` is 2, 3 or 10 (off the dock, idle, paused), and `in_returning == 1` → `app_charge`, else `in_cleaning` 1 → `app_start`, 2 → `resume_zoned_clean`, 3 → `resume_segment_clean`. It must never start a new clean.
   - **Nothing running**, and nothing sent, only when that is certain: `state` is 2, 3, 8, 10 or 100 and both `in_cleaning` and `in_returning` are 0.
   - **Pause** (`app_pause`) in every other case: cleaning, returning, unknown states or values, missing fields, an unreadable reply, or no status reply in time.
   - **Double tap:** for 3 s after a confirmed Pause, a tap may not resume; it shows "Paused" again. A tap right after a Resume pauses at once.
   - **Just sent:** the vacuum's status may lag behind whatever we just sent, so for a short while it can't be trusted to allow a resume. "Just sent" means from the moment a command leaves until 10 s after its answer or timeout. It covers anything sent or possibly sent; a clear refusal doesn't count. If the app dies while a command is open, that command counts for 30 s from when it left.
     - After a **routine or resume**: a tap only pauses, never resumes, never says "Nothing running".
     - After a **Dock**: a tap never resumes. It pauses, or says "Nothing running" when that is certain.
     - After a **routine**, `ok` to the pause only counts as "Paused" if the status just read showed the vacuum cleaning (`in_cleaning` 1 to 3 and `state` not 2, 3, 8, 10 or 100). Otherwise the routine may still begin: show "Check vacuum", and the routine still counts as just sent.
     - A Pause that counts as "Paused", or a confirmed Dock, ends an earlier start, but not a routine whose answer is still open.
   - **Tap while a Play/Pause is still being sent:** never lost. One such tap waits (further ones are ignored), runs when the first ends, only ever pauses, and keeps its own 20 s limit.
   - A job that Android runs again after it was cut off never resumes and never starts a routine. While it waits for that rerun it doesn't count as sending: a new tap on the same key (Dock too) replaces it. A Play/Pause tap that does so only pauses.
   - The resume branch keeps all of Resume's guards: a later Dock, Play/Pause or routine tap cancels it, checked at the last moment before sending. The pause branch keeps Pause's: only the 20 s limit applies.
   - Failing to write the tap or the attempt marker: the pause branch still sends, the resume branch doesn't.
   - A routine still waiting to be sent is cancelled by a later Play/Pause or Dock tap, as before.
   - (Tested on the real vacuum 2026-12-24: a paused room clean later reports state 2, not 10, and still resumes. Docking ends the job, so it can't be resumed.)
7. After `ok`, don't re-read status.

### Button states on the widget
Idle → Sending → result. Success shows for about 4 s, failures for about 60 s, then idle. State is stored with a timestamp and `Sending` older than 30 s renders as "Check vacuum", so a killed process can't leave it stuck. Before sending, enqueue one delayed clean-up job (about 35 s) that re-renders; one more after a failure. No periodic work, `updatePeriodMillis=0`.
Also re-render on app open and boot (Glance does this through `onUpdate`).

## Data
- **Secrets** (login token, rriot, device id `duid`, `local_key`, email, server URL): one JSON blob, AES-256-GCM, key in Android Keystore, fresh IV each write, file in `noBackupFilesDir`. Can't decrypt → delete and ask to log in again, never crash.
- **Settings** (routines: id, original name, label, icon, visible, order; button states; attempt markers; rate-limit timestamps): DataStore. Refresh keeps the user's names, emoji, order and visibility by routine id, appends new routines as visible, removes missing ones.
- `allowBackup=false`, plus data extraction rules excluding everything.
- No logging of replies, headers, URLs with query, email, ids or tokens. No HTTP logging interceptor. Exceptions shown to the user are mapped to our own text, never raw server messages.
- Follow the rate limits in roborock-api.md, stored on disk: login code and device list.
- Network calls only on: log in, Refresh, a button tap.

## Login and refresh
Port `auth.py` / `_base.py` / `homes.py` / `scenes.py` (v4 flow plus the v1 fallback when country is missing, and next region on 3030). `header_clientid`'s device identifier is generated once per install and stored with the secrets.
The API host comes from `rriot.r.a`, the MQTT host from `rriot.r.m`; require https and TLS, refuse otherwise.
After login: home id → devices (`/v3/user/homes/{id}`, own devices then received ones) → choose the vacuum with `pv == "1.0"` (if several, let the user pick) → its routines.
Mapped messages: the error codes in roborock-api.md. Unknown code: "Roborock refused this (code N)". A routine the cloud clearly refuses: "Failed. Refresh routines or log in again." A reply we can't read says neither yes nor no, so it is Unconfirmed: "Check vacuum" (Ben, 2026-12-25, replacing "Failed").

## Look
### Widget
Everything is a big light key. Top row: Roborock's logo, Play/Pause (two columns wide), Dock, with icons. Bottom row: the routines, with emoji. Chosen by Ben on 2026-12-24, replacing the round control and the key pad. The picture is `docs/explorations/widget-tiles.html`; exact geometry is in `gen_tiles.py` (and `key()` in `gen_buttons.py`). Match them.

- **Always landscape:** the card never fills a tall cell area. It is drawn at its own size, centred in the space the launcher gives, fully transparent and not tappable around it. On the phone it was designed on, one cell is about 75x140dp.
- **Default, three cells wide and two tall** (space 200 to 299dp wide): card 226x176dp, scaled down evenly to fit. Icons and emoji only, about 47x72dp per key, 9dp between the rows.
- **Wide** (300dp and up): card 356x222dp, scaled down evenly to fit, with a name under every icon and emoji. A name that doesn't fit gets smaller, then "…".
- **Narrow** (under 200dp): controls only, card 146x176dp: Play/Pause across the top, logo and Dock below.
- **All sizes:** card radius 28. Keys stay light in dark mode.
- **Color:** the card and keys follow the wallpaper; see "Widget color" below.
- **Logo key:** white mark on red (`#E90027` to `#C90022`), always first. It opens `com.roborock.smart`; if it isn't installed, it opens ours. Needs a `<queries>` entry. Content description "Open the Roborock app". It works in every state and never sends anything. Our own app opens from the launcher and from the "Log in" and "Choose routines" keys.
- **Routines:** the first four visible ones, in the user's order, sharing the row evenly when there are fewer. With more than four visible, the app says that the widget shows the first four.
- **Text:** text on keys stops growing at 1.15x. The full name and state are always in the content description.
- **Rendering:** the card is drawn as stacked bitmaps (see "Widget color") in Inter (emoji in the system emoji font) with transparent tap zones and content descriptions on top. Zones never overlap and split the gaps between keys. A widget can't show finger-down, so the pressed look means "sending".

| State | Every key, routine or control |
| --- | --- |
| Sending | Pressed: darker face, 1.5dp lower, with "Sending" under the icon; Play/Pause switches to "Pausing" or "Resuming" once it knows which, Dock says "Docking" |
| Success | Orange dot in the top right corner, and "Sent" / "Paused" / "Resumed" / "Docking" in `#9A3A0C` |
| Failure | Inverted: dark face with light text and the reason, on up to two lines |

The state text takes the place of the name in the wide size, and appears under the icon in the others.

- Reasons: "Check vacuum" (unconfirmed), "No internet", "Log in again", "Nothing running" (Play/Pause only).
- How long each state shows: see "Button states on the widget". An old "Paused" would be false once the vacuum moves.
- Orange `#F26A2A` only marks what just happened, and always comes with a word.
- Logged out: one wide "Log in" key in place of the routines, opens the app. No visible routines: one wide "Choose routines" key, opens the app; the controls still work.

### Widget color
The card and keys take soft tints from the wallpaper (Material You). The orange status and the red Roborock key never change. Chosen by Ben on 2026-12-25 over fixed neutrals, tinting only the card, and full Material You (which also recolored the status). The picture is `docs/explorations/widget-dynamic-color.html`, option 2; test notes are in `docs/explorations/dynamic-color/README.md`.

| Part | Light | Dark |
| --- | --- | --- |
| Card | `system_accent2_100` | `system_accent2_900` |
| Outline around keys | halfway between `_200` and `_300` | `_900` halfway to black |
| Key rim | `_200` | same |
| Key face, top to bottom | `_50` to `_10` | same |
| Pressed face | halfway between `_100` and `_200` | same |
| Icons and text | `_900` | same |
| Failed face / text | `_800` / `_50` | same |

All are `system_accent2`.

- **Colors must change with the wallpaper even when the app isn't running**, without periodic updates. So no system color is drawn into a bitmap (tested by changing the system colors on an Android 16 emulator; on a real phone, with Android 15, only that the tints show).
- **Layers** (`CardPart` in `KeyArtwork.kt`), bottom to top, each the size of the whole card: card, shadow, outline, rim, face, pressed face, failed face, light, ink, fixed. All but the last are alpha-only shapes (one byte per pixel) that the launcher tints with a color resource (`res/color/widget_*.xml`, `res/color-night/` for card, shadow and outline), so light and dark switch in the launcher too. "Light" is the fade from `_50` over an idle face and the text on a failed key. "Fixed" is full color: the red key, emoji, the orange dot and the words after a success. A layer with nothing on it is left out. Ten is the most a Glance box holds.
- **The halfway colors:** light outline and pressed face are `_200` at `lStar` 75 and 85; the dark outline is `_900` at half opacity, which over the shape's own black is exactly halfway to black. The shadow is one mask, black in dark mode and tinted `_500` in light mode to look like the weaker shadow.
- **Size:** measured with `dumpsys appwidget` on a 1080x2400, 420dpi emulator, the busiest wide update seen was 9.7 MB, under Android's limit of 15.5 MB for that screen (six bytes per screen pixel). Each layer is capped at 560,000 pixels, so denser screens draw slightly below their own sharpness. An update holds one card per size the launcher asks for (two on a phone); with more, as on foldables, `maxCardPixels` draws them softer so the update still fits.

### App
One screen, edge to edge, same materials as the widget: off-white, stone neutrals, Inter, rounded icons, one orange accent; light and dark. No dynamic color in the app; only the widget follows the wallpaper.
- Logged out: email → "Send code" → code → "Log in". Numeric keyboard, inline errors, busy state on the button, a way back to change the email. The code step survives leaving the app to read the mail.
- Logged in: vacuum name; an "Add widget" button (`requestPinAppWidget`); the routine list with, per row, emoji, name, visibility switch, move up / move down; tapping a row edits the name and the emoji (one emoji, typed on the keyboard). "Refresh routines" with its result. Last action with full sentence and time (e.g. "Kitchen: not confirmed. Check the vacuum before trying again."). Log out in the overflow menu, with confirmation.
- One line of help: "Sent means Roborock's cloud accepted it, not that the vacuum moved."
- The app does not start routines itself.

### App icon
Our own drawing: one white key from the widget, with Play/Pause and the orange dot, on stone `#E9E7E4`. Chosen by Ben on 2026-12-25, replacing Roborock's mark in neon on black, so that the app doesn't use their logo as its own. The picture is `docs/explorations/app-icon.svg`, drawn on the 108dp adaptive icon canvas; the options it was picked from are in `app-icon-options.html`. Its colors are fixed. Only when themed icons are on does Android color it to match the wallpaper, using a monochrome layer: the key with its symbol cut out. The red logo key on the widget stays: it opens Roborock's app, this icon opens ours.

### Default labels
Every routine has a name and an emoji, both editable in the app, and a refresh never overwrites an edited one.
- **Emoji:** the first emoji in the Roborock name, exactly as written (whole grapheme, skin tone kept). Without one: 🚪 for "corridor", otherwise 🧹.
- **Name:** drop a leading "VM", then the emoji. If nothing is left, 🚽 becomes Bathroom and 🧑‍🍳 Kitchen, ignoring skin tone. Any other emoji on its own: the emoji is the name. Capitalise the first letter. Two routines never silently share a default name: fall back to the full Roborock name. A saved name that the rules no longer give (an older version named a lone ⬆️) is kept until the routine is renamed in Roborock.
- If an edited name contains the routine's own emoji, the widget leaves it out of the label, because it is already on the key.

## Tests that must exist
Hawk vectors and `header_clientid` (roborock-api.md); MQTT credentials, request frames byte for byte, response decoding and bad checksum (`app/src/test/resources/mqtt_vectors.json`); the resume table, including never sending when not paused; outcome mapping for HTTP (200 with `success:false`, non-JSON, 5xx, timeout after send, connect failure) with MockWebServer, asserting exactly one request; worker rules 2, 3 and 4; label parsing with names as Roborock sends them, stray spaces included ("VM corridor ", "VM ⬆️ upstairs", "VM 🚽 ", "VM 🧑‍🍳      "); refresh merging; expiry of button states.

## Out of scope
Vacuum status display, battery, maps, several vacuums at once, Play Store, polling.
