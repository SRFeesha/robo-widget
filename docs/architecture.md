# Architecture

How the code is laid out and what happens on a tap. What the app must do, and why, is in [spec.md](spec.md).

One Gradle module, `app`. Kotlin, Compose for the app screen, Glance for the widget, WorkManager for sends, DataStore for settings.

## Source sets

| Folder under `app/src/` | What it holds |
|---|---|
| `main/…/core/` | The rules and the protocol: no screens, no storage, easy to unit test |
| `main/…/` | Widget, app screen, storage, the send job |
| `real/` | Backend that talks to Roborock. The only flavor with network permission |
| `demo/` | Fake backend, "Robo Demo", for trying every state on an emulator |
| `realDebug/` | A receiver that takes a login over USB, for tests. Not in release or demo builds |
| `testReal/`, `testRealDebug/` | Unit tests, on the JVM with Robolectric |
| `test/resources/` | MQTT test vectors |

`FlavorModule` exists once per flavor and creates that flavor's `FlavorBackend`. `Graph` wires everything by hand, once per process.

## A tap, step by step

```
key on the widget
  → TapWidgetAction → tapWidget        records the tap, queues one job
  → SendWorker                         drops reruns and cooldowns, shows "Sending"
  → AppRepo.send → SendPlanner         marker on disk, 20 s limit, connection check
  → Gateway                            real or demo
      routine      → RoborockCloud     HTTP, signed with Hawk
      Play/Pause,
      Dock         → MqttTransport     one TLS session: at most a status read and one command
  → PublishGuard                       last check, right before the command leaves
  → Outcome                            Accepted, Confirmed, Refused or Unconfirmed
  → WidgetState → repaint              result on the key, then a clean-up repaint
```

The tap is noted in memory before anything waits, so a command that is just leaving can still see it. The guards run at the last moment for the same reason: checking only at the start would leave a gap.

## Where to look

| To change | Start in |
|---|---|
| When something may be sent | `core/SendPlanner.kt`, `WidgetWork.kt`, the guards in `DataStoreSettings.kt` |
| What Play/Pause decides | `core/PlayPause.kt` |
| Login, devices, routines | `core/RoborockCloud.kt`, `AppRepo.kt` |
| MQTT messages | `core/MqttTransport.kt`, `core/MqttFrames.kt`, `core/RpcCodec.kt` |
| Where keys sit and what is tappable | `WidgetGrid.kt` |
| How keys are drawn | `KeyArtwork.kt` |
| What a key says and does | `widgetKeys` in `RoboWidget.kt` |
| How long a state shows | `core/ButtonSnapshot.kt` |
| Default names and emoji | `core/Labels.kt` |
| App screen | `MainActivity.kt`, colors in `RobotTheme.kt` |

## Storage

| What | Where |
|---|---|
| Login secrets | `SecretsBox`: one AES-GCM file in `noBackupFilesDir`, key in Android Keystore |
| Routines, key states, rate limits, last action | DataStore `settings` |
| Attempt markers | DataStore `send_attempts` |
| Recent taps and sends | DataStore `send_taps` |

The three DataStores are separate so that a damaged one doesn't take the others with it. A damaged file is replaced with an empty one, or it would block every send for good.

## Rules the tests protect

| Rule | Tests |
|---|---|
| One request per tap, no retries, no redirects | `CloudTest`, `MqttExchangeTest` |
| Nothing sent late, or by a rerun that shouldn't | `SendSafetyTest`, `WidgetWorkerTest` |
| Play/Pause resumes only when certain | `PlayPauseTest` |
| Signatures and frames match the Python library | `ProtocolTest` |
| MQTT over a real TLS socket | `PahoLoopbackTest` |
| Login and refresh keep the user's choices | `LoginRefreshTest`, `RoutinesTest` |
| Failing storage doesn't block Pause or Dock | `WidgetWorkerTest` |
| Damaged storage files recover | `ReliabilityTest` |
| Key positions, tap zones, wording | `WidgetGridTest`, `NamingTest` |
