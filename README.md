# Islando

**Music, calls and timers around your camera.** An Android app that is free, open source and private.

<p>
  <img src="docs/images/welcome.png" width="30%" alt="The first screen: a song plays on the island around the camera">
  <img src="docs/images/player.png" width="30%" alt="Holding the island opens the player">
  <img src="docs/images/call.png" width="30%" alt="A ringing call with buttons to answer and decline">
</p>

## What it does

- Shows the running player, calls, timers, navigation, recordings and downloads around the camera.
- Shows messages of the apps you choose, and lets you answer them.
- Shows headphones, charging and sound modes for a moment.
- **Tap** opens the app, **hold** opens a card. **Swipe left** on the circle for the next one, on the pill to remove it. **Swipe right** brings it back.
- No ads, no tracking, no internet access. See [PRIVACY.md](PRIVACY.md).

## Phones

Islando needs **Android 14 or newer** and a **camera hole in the middle** at the top of the screen. It is made and tested on a Samsung Galaxy S24. Other phones should work, and position and size can be adjusted in the app, but they have not been tested yet. [Tell me how it looks on yours](https://github.com/PanayiotisDev/Islando/issues/new).

## Install

1. Open the [newest release](https://github.com/PanayiotisDev/Islando/releases/latest) on your phone and download the file that ends in `.apk`.
2. Open it. Android asks whether your browser may install apps; allow it.
3. Open Islando. It shows the gestures first, then the two permissions it needs.

**A switch is greyed out?** Android limits apps that are installed from a file. Open App info, then the menu at the top right, and choose *Allow restricted settings*.

Updates are published here. Install the new file over the old one, and your settings stay. Get it only from this page: a copy from elsewhere may be changed.

### Blocked by Play Protect?

Your phone may say *App blocked to protect your device* and offer only OK. Islando asks for notification access and offers an accessibility service (full touch). In many countries Google blocks any app with one of these when it comes from a browser, a messaging app or a file manager. It does not mean that something harmful was found.

**Install it from a computer.** Google's description of the block does not mention this way, but it has not been tested with Islando yet.

1. On the computer, download the `.apk` file from the [newest release](https://github.com/PanayiotisDev/Islando/releases/latest) and Google's [platform tools](https://developer.android.com/tools/releases/platform-tools). Unpack the tools.
2. On the phone, tap *Build number* seven times (on Samsung: Settings > About phone > Software information). Then turn on *USB debugging* in Developer options.
3. Connect the phone by cable and allow the computer.
4. Open PowerShell (Windows) or Terminal (Mac, Linux) in the folder of the tools, type `./adb install ` with a space at the end, drag the `.apk` file into the window and press Enter.
5. Turn *USB debugging* off again.

**On a Samsung phone** the cause can also be *Auto Blocker* (Settings > Security and privacy). It stops apps from outside the stores and commands over the cable. If you turn it off to install Islando, turn it back on afterwards.

**Only as a last resort:** Play Protect can be turned off for a moment in the Play Store (your picture > Play Protect > Settings). It protects you from harmful apps. Do this only for the file from the release page above, and turn it back on right after.

You can check Islando yourself: here are the [source code](https://github.com/PanayiotisDev/Islando) and [what happens with your data](PRIVACY.md).

## Support

If Islando makes your day a little easier, you can [support it](https://github.com/sponsors/PanayiotisDev). It stays free for everyone either way.

## Build it yourself

`./gradlew testDebugUnitTest lintDebug assembleDebug` with JDK 21 and the Android SDK 36. How it works inside: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md). How it should look: [DESIGN.md](DESIGN.md).

## License

[GPL 3.0](LICENSE). You may use, share and change Islando, as long as your version stays open under the same license. The font Commissioner is under the [SIL Open Font License](app/src/main/assets/licenses/Commissioner-OFL.txt); Jetpack Compose, AndroidX and Kotlin are under the [Apache License 2.0](app/src/main/assets/licenses/Apache-2.0.txt).

Islando is an independent project. It is not connected with or endorsed by Samsung, Google or any other company named here.
