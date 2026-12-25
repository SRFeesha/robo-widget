# Robo Widget

<img src="docs/screenshots/widget-wide.png" alt="The widget in its different states: sending, sent, paused, failed and check vacuum" width="600">

An Android home-screen widget for starting Roborock routines and pausing, resuming, or docking a protocol 1.0 vacuum. Use the app to sign in, choose routines, and change their names, emoji and order. The app uses stone neutrals and an orange accent in light and dark mode; the widget’s card and keys follow the wallpaper.

“Sent” means Roborock’s cloud accepted a routine. Check the vacuum before trying again if a button says “Check vacuum.”

> **This can start a real vacuum.** A tap sends a real command. The app never retries and never sends late, but Roborock's API is unofficial and nothing here is guaranteed. Use it at your own risk, and try the demo first.

## Build and install

There is no ready-made download: you build it yourself. The phone needs Android 12 or later.

Use JDK 17 and Android SDK Platform 36 with Build Tools 36.0.0. Set `ANDROID_HOME` to your SDK directory or set `sdk.dir` in your local, untracked `local.properties`. The checked-in wrapper downloads Gradle 9.9.4 and verifies its checksum.

```sh
./gradlew testRealDebugUnitTest assembleRealDebug assembleDemoDebug assembleRealRelease lintRealDebug
```

Select your target explicitly when installing. Substitute its serial for `SERIAL`.

```sh
adb -s SERIAL install -r app/build/outputs/apk/real/debug/app-real-debug.apk
```

Open **Robo Widget**, sign in using the code Roborock emails you, then choose **Add widget**. The launcher may also offer the widget in its widget picker.

## Demo

Start an emulator such as `Pixel_7a` and install the separate demo app.

```sh
adb -s EMULATOR_SERIAL install -r app/build/outputs/apk/demo/debug/app-demo-debug.apk
```

Open **Robo Demo**, enter dummy text in the email field and any digits for the code, then pin the widget. Corridor succeeds, Upstairs fails, Bathroom returns “Check vacuum,” and Kitchen takes six seconds before succeeding. The fake vacuum starts out cleaning, so Play/Pause alternates between Paused and Resumed (a second tap within 3 s of Paused stays Paused, and a tap within 10 s of Resumed pauses); after Dock it says “Nothing running.” The demo gateway uses fake data and has no network access.

## Documentation

- [Spec](docs/spec.md): what it does and why, including the rules that keep it from starting the vacuum by accident
- [Architecture](docs/architecture.md): how the code is laid out and what happens on a tap
- [Roborock's API](docs/roborock-api.md): the calls it makes, and what to check if Roborock changes them
- [Design system](DESIGN.md) and [product summary](PRODUCT.md)
- [Guide for coding agents](AGENTS.md)

## License

[Apache License 2.0](LICENSE). It does not cover Roborock's name or logo. Libraries, fonts and adapted code keep their own licenses; the adapted code and the font are listed under Credits.

## Not affiliated with Roborock

This is a personal project. It is not made, endorsed or supported by Roborock, whose name and logo belong to them. It uses their unofficial cloud API, which can change or stop working at any time. It only supports vacuums that speak protocol 1.0, and has only been used with a Qrevo Curv.

## Credits

The HTTP login, home, scene and Hawk code and protocol 1.0 MQTT framing, topics and RPC handling were adapted from [python-roborock 7.41.0](https://github.com/python-roborock/python-roborock) under the [Apache License 2.0](third_party/python-roborock/LICENSE). The MQTT client is [Eclipse Paho Java 1.2.5](https://github.com/eclipse-paho/paho.mqtt.java), available under the Eclipse Public License 2.0 or Eclipse Distribution License 1.0.

The app and widget use [Inter](https://rsms.me/inter/) under the [SIL Open Font License 1.1](third_party/inter/OFL.txt).
