# Privacy

**Budlio collects no data.** The app sends nothing to its author or to anyone else: no account, no ads, no analytics,
no crash reports. It has no internet permission, so it cannot open a network connection.

## What stays on your phone

| What | Where | Until |
|---|---|---|
| Your choices in the app, such as the palette or what holding a stem does | the app's private storage | you clear the app's data or uninstall it |
| The last settings read from the earbuds, the last case level and its time | the app's private storage | the same |
| The music volume to go back to after a temporary change, and which parts have already had a low battery notice | the app's private storage | the same; the volume is removed once it is restored |
| The connection log, up to 200 lines: times, connection steps, battery levels, modes, settings, presses, playback and volume changes, the sleep timer, the ringing of the earbuds, when the assistant is opened, whether you wear the earbuds, speak or fall asleep, codes of other messages from the earbuds, Android's error messages | memory only | Android closes the app |

If you change the language in the app, Android keeps that choice in its own settings for the app.

The app is excluded from Android's cloud backup. When you change phone, the maker's own transfer tool may copy the
private storage from the old phone to the new one.

Some settings are also stored in the earbuds, because that is where they work.

**The log leaves the app only if you copy it.** *Copy the log* puts it on the phone's clipboard; where you paste it is
your choice. The app writes no names in it and masks Bluetooth addresses.

**Other services have their own rules.** If you open the voice assistant from the earbuds, the assistant follows its own
privacy policy. If you download the app or open an issue on GitHub, GitHub's applies.

## The four permissions

| Permission | Why |
|---|---|
| `BLUETOOTH_CONNECT` (*Nearby devices*) | to talk to the earbuds |
| `POST_NOTIFICATIONS` | to show the controls and the low battery notice |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | to keep the connection open while you use other apps |

## Check it yourself

Each check proves one thing. Together they cover the statements above.

1. **On the phone:** open the page of the app in the Android settings, then *Permissions*. No location, contacts,
   microphone or files.
2. **On the APK:** with Google's build tools, run `aapt2 dump permissions Budlio-0.9.12.apk`. The four permissions above
   are the whole list, and `android.permission.INTERNET` is not among them.
3. **In the code:** search `src/` for `java.net`, `android.net` and `WebView`: there is no result. A search for `http` finds
   only links to CAPod in the credits, inside comments. The app has no external library: all its code is in this
   repository.
4. **From code to app:** [build the APK yourself](README.md#build-it-yourself). What you install is then the code you read.

## Changes and questions

If a future version changes any of this, this page will say so. For questions, open an issue; for a security problem, see
[SECURITY.md](SECURITY.md).

Last updated: 26 December 2026, version 0.9.12.
