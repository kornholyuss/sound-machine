# Sound Machine

White noise and nature sounds for Android. Everything is generated on the device in real time, so there are no audio files and nothing loops.

<p>
  <img src="docs/app.png" width="260" alt="Main screen">
  <img src="docs/widget.png" width="420" alt="Home screen widget">
</p>

## Features

- White, pink and brown noise, fan, rain, thunder, ocean, stream, wind, crickets, heartbeat and shush
- Keeps playing with the screen off
- Sleep timer from 30 minutes to 12 hours, with a fade-out
- Home screen widget and lock screen controls
- No ads, accounts or internet access

## Install

Requires Android 13 or later.

1. Download [SoundMachine.apk](https://github.com/kornholyuss/sound-machine/releases/latest/download/SoundMachine.apk) on your phone and open it.
2. When the app asks to run in the background, tap **Allow**. Otherwise Android may stop it during the night.

If a Samsung phone blocks the install, turn off **Settings > Security and privacy > Auto Blocker** while installing.

## Building

Open the project in Android Studio, or use the command line with JDK 17 or later:

```
./gradlew assembleDebug
```

To sign release builds, add a `keystore.properties` file to the project root:

```
storeFile=release.jks
storePassword=
keyAlias=
keyPassword=
```

## Credits

The app uses the [Nunito](https://github.com/googlefonts/nunito) font, licensed under the [SIL Open Font License](app/src/main/assets/nunito-OFL.txt).
