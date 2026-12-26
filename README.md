<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/logo_dark.png">
    <img src="docs/images/logo.png" alt="Budlio" width="300">
  </picture>
</p>

<h3 align="center">AirPods controls for Android,<br>in the notification shade, on the home screen and on the earbuds themselves.</h3>

<p align="center">
  <a href="LICENSE"><img alt="Licence: GPL-3.0-only" src="https://img.shields.io/badge/licence-GPL--3.0--only-2f5da8"></a>
  <a href="#will-it-work-on-my-phone"><img alt="Android 17, some Android 16 phones" src="https://img.shields.io/badge/android-17%20%C2%B7%20some%2016-555f71"></a>
  <img alt="No internet permission" src="https://img.shields.io/badge/internet%20permission-none-6e5676">
</p>

<p align="center">
  <a href="#why-budlio">Why</a> ·
  <a href="#will-it-work-on-my-phone">Compatibility</a> ·
  <a href="#requirements">Requirements</a> ·
  <a href="#install">Install</a> ·
  <a href="#what-you-get">Functions</a> ·
  <a href="#limits-and-consequences">Limits</a> ·
  <a href="#compared-with-the-alternatives">Comparison</a> ·
  <a href="#troubleshooting">Troubleshooting</a> ·
  <a href="#build-it-yourself">Build</a> ·
  <a href="#cite-and-reuse">Cite and reuse</a>
</p>

Paired with an Android phone, AirPods play music and take calls, but most of their settings live in Apple's own devices.
Budlio changes them from Android. It speaks to the earbuds directly over Bluetooth, without root, ads, an account or
internet access.

<p align="center">
  <img src="docs/images/app.png" alt="The app in light and dark theme: batteries, listening modes, settings and equalizer." width="100%"><br>
  <sub>The app in light and dark theme, with the green palette.</sub>
</p>

## Why Budlio

Budlio started from a simple need: to use every possible function of a pair of AirPods with an Android phone, without
giving up privacy to do it. The apps its author found on the Play Store asked for many permissions or showed
advertising, and gave no simple way to check what they did with that access. The open-source projects showed that the
earbuds can be controlled from Android, but none brought together everything the author was looking for:

- **Few permissions:** four, each one [explained](#how-it-works). No location, no contacts, no internet.
- **Open and verifiable:** all the code is here, short enough to read in full, and you can [build the app](#build-it-yourself)
  yourself.
- **Nothing to pay or to sign up for:** no ads, no account, no paid version.
- **Careful with the earbuds:** the app sends only messages whose meaning is known, and none for firmware or reset.
- **Yours to adapt:** you choose what holding each stem does, how much the music goes down when you speak, the size of the
  widget and the colours.

It builds on the work of [CAPod](https://github.com/d4rken-org/capod), an open-source app with a wider scope; the
[comparison](#compared-with-the-alternatives) helps you choose between the two.

## Will it work on my phone?

The controls need a correction that Google made to Android's Bluetooth in 2026. Without it the phone cannot open the
connection, and no setting of this app can change that.

To find your version, open the phone's *Settings > About phone* (on Samsung, then *Software information*) and read
*Android version*.

| Android version | Controls |
|---|---|
| **17** | Yes. Reported on Pixel, GrapheneOS, Samsung One UI 9, Motorola, Nothing and vivo phones |
| **16** | Only if the manufacturer added the correction. Reported working on some Pixel and OnePlus phones; reported **not** working on GrapheneOS, Samsung One UI 8.5, Fairphone, iQOO, RedMagic and two Xiaomi phones (a third worked after Xiaomi's own Bluetooth add-on was disabled). Reports conflict for Pixel and Motorola |
| **15 and older** | Budlio does not install |

<sub>Source: the [compatibility tracker of CAPod](https://github.com/d4rken-org/capod/issues/538), another app that uses
the same connection, as updated on 10 December 2026. It collects the reports of its users.</sub>

**Earbuds.** Budlio is designed around AirPods 5 with the wireless charging case. AirPods and Beats models that use the
same connection show the settings that they report, so the list changes with the model.

## Requirements

**To use the app**

| | |
|---|---|
| Phone | Android 17, or an Android 16 phone with the correction described above |
| Earbuds | AirPods, or Beats that use the same connection, paired with the phone |
| Space | about 200 KB |
| Other apps, account, root, internet | none. The internet is needed only to download the APK |

**To build it**

| | |
|---|---|
| Computer | 64-bit Windows |
| [Python](https://www.python.org/downloads/) | 3.10 or later, standard library only: there is nothing to install with `pip` |
| [JDK](https://adoptium.net/temurin/releases/?version=17) | 17, with its `bin` folder on the `PATH` |
| Android platform | 37.0, revision 2, downloaded by [`tools/fetch_android_tools.py`](tools/fetch_android_tools.py) |
| Android build tools | 37 (`aapt2`, `d8`, `zipalign`, `apksigner`), downloaded by the same script |

**Libraries.** The app has no external library: it uses only the classes of Java and Android. The code adapted from other
projects is in the source files and is listed in [NOTICE](NOTICE).

## Install

### The simple way

You need no technical knowledge and no computer. It takes a few minutes.

1. **Remove other apps that control AirPods.** Only one app at a time can hold the connection.
2. **Pair the AirPods**, if you have not yet: put them in the case, open the lid and hold the button on the back
   until the light flashes white. AirPods 4, 5 and Pro 3 have no button: double-tap the front of the case. Then
   choose them in the phone's Bluetooth settings.
3. On the phone, open the [**Releases** page](../../releases) and, under **Assets**, download the file that ends in **`.apk`**. An APK is
   the file that contains an Android app.
4. **Open the file.** Android warns that the app does not come from a store and asks you to allow the browser, or the file
   manager, to install apps. Allow it, go back and press **Install**. You can withdraw that permission afterwards.
5. **On a Samsung phone**, Auto Blocker may stop the installation. Turn it off in *Settings > Security and privacy >
   Auto Blocker*, install, then turn it on again.
6. **Open Budlio** and allow the two requests: *Nearby devices* is the connection to the earbuds, *Notifications* is the
   panel in the shade.
7. **Put the earbuds in your ears.** The batteries appear. To add the widget, hold a finger on an empty part of
   the home screen and choose *Widgets*.

Take the APK only from this repository: a copy from elsewhere may have been changed.

### The expert way

With [Android's platform tools](https://developer.android.com/tools/releases/platform-tools) and USB debugging on:

```bash
adb install -r Budlio-0.9.12.apk
```

`-r` updates an existing copy and keeps its settings. An APK signed with another key does not install over it: uninstall
first.

<details>
<summary><b>Google's developer verification, from 2027</b></summary>

Google is introducing a check on the identity of app developers. As read on 26 December 2026, its
[FAQ](https://developer.android.com/developer-verification/guides/faq) says that the requirement does not yet apply to
apps installed directly, and its [timeline](https://developer.android.com/developer-verification) extends the check to
all apps worldwide in 2027. After that, an app from an unregistered developer needs either `adb` or Android's *advanced
flow*, which includes a one-day wait. This applies to Budlio too.

</details>

### Update and uninstall

- **Update:** install the new APK over the old one, then open the app once.
- **Uninstall:** as any other app. Its data on the phone is removed. Settings stored **in the earbuds** stay as you left
  them, so restore the ones you want first. If the stem does not respond afterwards, put both earbuds in the case, close it for
  a few seconds and reconnect.

## What you get

- **Listening modes:** transparency, adaptive, noise cancellation and off, from the app, the widget, the notification or
  a quick settings tile.
- **Battery** of each earbud and of the case, with a notice when one is low. The case reports its level only for
  a few seconds, when an earbud is put in or taken out; Budlio remembers the last value and its time.
- **The stem:** press to play, pause or change track; swipe for the volume; hold for the phone's assistant, for a pause
  with transparency, for the volume, to change mode, or for nothing.
- **Calls:** which press mutes and which ends the call, and the side of the microphone.
- **Talk and listen:** if you turn it on, the music goes down when you speak, by the amount you choose, and comes
  back when you stop.
- **Automatic pause:** the music pauses when you take an earbud out and resumes if you put it back within 10 minutes. You
  can turn this off. If *Pause the music if I fall asleep* is on, the music
  also pauses when the earbuds detect that you are asleep. That option is stored in the earbuds, so another device may
  already have turned it on.
- **Sound:** three-band equalizer on the earbuds, volume of their tones, volume limit on connect, sleep timer.
- **Find them:** makes the earbuds ring while they are connected. The app refuses while one is worn, and asks first if
  they do not say.

- **Appearance:** three palettes for the app, the widget and the notification: green, plum, or the colours of your
  wallpaper. Light and dark follow the phone.

After the first connection, a setting stored in the earbuds appears only if **your** earbuds report it. While they are away its last value stays
visible, in grey. The app is in English and Italian.

<p align="center">
  <img src="docs/images/palettes.png" alt="The top of the app in the three palettes: green, plum and phone colours." width="100%"><br>
  <sub>The three palettes. The third takes its colours from your wallpaper: this is one example.</sub>
</p>

<p align="center">
  <img src="docs/images/widgets.png" alt="The widget at eight sizes, from one cell to four by three, on a light and a dark wallpaper." width="78%"><br>
  <sub>One widget with a transparent background: resize it and it picks one of seven layouts. The 3 x 2 and 4 x 2 sizes share one.</sub>
</p>

<p align="center">
  <img src="docs/images/notification.png" alt="The notification, closed and open." width="48%"><br>
  <sub>The notification, closed and open.</sub>
</p>

<sub>The images are drawn on a computer from the app's own layout files, with sample values. They are not phone screenshots:
switches and spacing can differ slightly.</sub>

## Limits and consequences

**What it does not do**

- Spatial audio with head tracking, head gestures, automatic switching between devices and Find My are not there.
- Hearing aid functions are not there.
- Personalized Volume is not there.
- Firmware updates still need an Apple device.

**What changes when you use it**

- **On the earbuds:** some settings are written to the earbuds and stay there, also when you use them with another device.
  The app has no message for firmware, reset or rename.
- **On the phone:** a silent notification is shown while Budlio is connected to the earbuds or is trying to connect, because
  Android requires it of an app that works in the background. You can swipe it away; opening Budlio brings it back.
- **On your privacy:** the app collects no data and cannot open a network connection. [PRIVACY.md](PRIVACY.md) says what
  stays on the phone and how to check it yourself.
- **On other apps:** only one app at a time can hold the connection to the earbuds.

**The risks**

- Apple does not document this protocol. A firmware or Android update can break the app without notice.
- Android's public way to open a connection does not accept the kind that the earbuds use. The app then uses a hidden
  Android method, explained in
  [SECURITY.md](SECURITY.md).
- There is no warranty: you use it at your own risk.

## Compared with the alternatives

| | Android alone | Budlio | [CAPod](https://github.com/d4rken-org/capod) |
|---|---|---|---|
| Music and calls | yes | yes | yes |
| Listening modes and earbud settings from the phone | no on most phones; some OnePlus, Oppo and realme phones have a few | yes, all free | yes, some in the paid version |
| Price | | free | free, with an in-app purchase for more functions |
| Ads | | none | none |
| Permissions declared | | **4** | 17, for more functions; the location ones are used only on Android 11 and older |
| Internet permission | | none | none in its main manifest |
| Oldest Android | | 16 | 8, with fewer functions on phones without the correction |
| Models | | the settings that the earbuds report; designed around AirPods 5 | many AirPods and Beats |
| Languages | | 2 | many |
| Where to get it | | this repository | Google Play, F-Droid, GitHub |

**Choose Budlio** if you want few permissions, a small app (about 200 KB) and code short enough to read in full.
**Choose CAPod** if your phone has an older Android, if you have other earbuds than AirPods 5, or if you want updates from
a store. Budlio exists thanks to its work: see [Licence and credits](#licence-and-credits).

<sub>CAPod's column comes from its own repository at commit `1c2bb94` (20 December 2026).</sub>

## Troubleshooting

| Problem | What to do |
|---|---|
| **The notification is missing** | It is shown while Budlio is connected to the earbuds or is trying to connect. Open Budlio: if you swiped the notification away, this brings it back. If it stays away, open *Tools and battery*: when the last line says *Notification turned off*, tap it and allow the notifications |
| **The notification is in the way** | *Tools and battery > Hide the icon at the top* opens its Android settings. Choose *Minimise* where available. Do not turn it off, or the controls disappear from the shade |
| **"The connection for the controls did not open"** | Remove other apps that control the earbuds, put the earbuds in the case, take them out and press *Connect*. If it still fails, check [your Android version](#will-it-work-on-my-phone) |
| **The case shows no battery** | With Budlio connected, put one earbud in the case and leave the lid open for a few seconds. The case does not report its level at other times |
| **A setting is missing or grey** | Grey: connect the earbuds to change it. Missing: your earbuds do not report it, or it depends on another one. *Volume reduction* appears when *Lower the music when I speak* is on, and the equalizer bands when *Sound adjustment* is *Custom* |
| **The assistant does not answer** | Choose a default assistant in the Android settings. What it can do on a locked screen is decided by the assistant, not by Budlio |
| **The volume is high after the earbuds rang** | Before you wear the earbuds, open Budlio with them connected and press *Connect* if you see it: it restores the volume you had before. This can be needed if Android closed the app while they were ringing |
| **After an update nothing happens** | Open the app and press *Connect* if you see it, or reconnect the earbuds |
| **Something else** | *Connection log*, at the bottom of the app, can be copied into a report. Read it before you share it |

## How it works

AirPods take commands over a Bluetooth Classic connection (L2CAP, PSM 0x1001). Budlio opens it when the earbuds
connect to the phone, sends a short greeting and then listens: battery, ear detection, presses and settings arrive as
small messages.

```mermaid
flowchart LR
  E[Earbuds] <-->|Bluetooth L2CAP| L[L2cap]
  L <--> P[PodsService]
  P <-->|builds and reads messages| A[Aap]
  P --> S[Sound: playback and volume]
  P --> U[Surfaces: notification and widget]
  M[App, widget, tile] -->|commands| P
```

<details>
<summary><b>The parts of the app and the repository layout</b></summary>

| file in `src/app/budlio/` | role |
|---|---|
| `Aap.java` | the messages: builds every one the app can send, reads the ones that arrive. No Android code, so it is tested on a computer |
| `L2cap.java` | opens the Bluetooth connection |
| `PodsService.java` | keeps the connection, carries out what the screen or the earbuds ask |
| `Sound.java` | playback and volume of the phone |
| `Surfaces.java` | draws the notification, the widget and the panel |
| `MainActivity.java` | the screen |
| `Palette.java` | the three palettes |
| `ModeWidget.java`, `ModeTile.java`, `LinkReceiver.java` | entry points: widget, quick settings tile, earbuds connected |

```text
Budlio/
├── src/app/budlio/       Java code
├── res/                  layouts, colours, fonts, texts (values/ English, values-it/ Italian)
├── test/                 test of the messages, runs on a computer
├── tools/                downloads Google's build tools
├── docs/images/          images of this page
├── LICENSES/             Apache 2.0 and font licences
├── AndroidManifest.xml   permissions and entry points
├── CITATION.cff          how to cite the app
└── build.py              tests, builds and signs the app
```

The four permissions: `BLUETOOTH_CONNECT` for the earbuds, `POST_NOTIFICATIONS` for the panel, `FOREGROUND_SERVICE` and
`FOREGROUND_SERVICE_CONNECTED_DEVICE` to keep the connection while the app is closed.

</details>

## Build it yourself

Install Python and a JDK 17 first (see [Requirements](#requirements)), then check that `keytool -help` answers: if it does
not, the `bin` folder of the JDK is missing from the `PATH`. Android Studio and Gradle are not needed.

**1. Get the code and the build tools.** The script downloads two packages from Google (about 130 MB), checks
each one and keeps only the files it needs (about 70 MB). It stops if the drive would drop below 300 MB free:

```powershell
git clone https://github.com/TommasoAiello13/Budlio.git budlio
cd budlio
mkdir android-tools
python tools\fetch_android_tools.py android-tools
```

**2. Test, build and sign.** The second folder holds your signing key, created the first time. Keep it outside the
repository and make a copy: without it you cannot update your own installation.

```powershell
python build.py android-tools ..\budlio-key
```

The build stops if a test of the messages fails or the compiler gives a warning. The result is
`build\Budlio-0.9.12.apk`: [install it](#the-expert-way), or copy it to the phone and open it.

**Your own colours.** Copy the four colours of a palette, for example `accent_plum`, `right_plum`, `box_plum` and
`active_plum`, into a `values/colors.xml`, and a `values-night/colors.xml` for the dark theme, in a folder of yours.
Add that folder at the end of the build command. They replace the colours of the same name,
and the app is saved as `Budlio-0.9.12-private.apk`. If you give that APK to others, give them your colour files too: the
licence asks for the complete source.

To propose a change, read [CONTRIBUTING.md](CONTRIBUTING.md). For a security problem, read [SECURITY.md](SECURITY.md).

## Cite and reuse

**In a text** (article, thesis, web page), cite the version you used:

> TommasoAiello13 (2026). *Budlio: AirPods controls for Android* (Version 0.9.12) [Computer software].
> https://github.com/TommasoAiello13/Budlio

```bibtex
@software{budlio_2026,
  author  = {{TommasoAiello13}},
  title   = {{Budlio}: {AirPods} controls for {Android}},
  year    = {2026},
  version = {0.9.12},
  url     = {https://github.com/TommasoAiello13/Budlio},
  license = {GPL-3.0-only}
}
```

GitHub offers a reference under **Cite this repository**, from [CITATION.cff](CITATION.cff).

**In an app or in other code**, a citation is not enough: the licence applies. If you distribute the result, keep the
copyright notices and the [NOTICE](NOTICE) file, show the credit below, mark your changes, license the whole app under the
GPL-3.0 and give its users the source code.

```text
Based on Budlio, Copyright (C) 2026 TommasoAiello13, GPL-3.0-only
https://github.com/TommasoAiello13/Budlio
```

If you reuse the parts adapted from CAPod or AndroidHiddenApiBypass, keep their credits too: [NOTICE](NOTICE) says which
files they are.

## Licence and credits

Budlio is free software under the **GNU General Public License, version 3 only** ([LICENSE](LICENSE)), with the additional
terms in [NOTICE](NOTICE). In short (the licence text prevails):

- You may use, study, change and share Budlio.
- If you distribute it, or an app that includes its code, free or paid, you must license the whole app under the GPL-3.0,
  give its users the complete source code and keep the notices.
- You may **not** distribute Budlio code inside a closed-source app.
- Selling copies is allowed, but only on these same terms: every buyer gets the full source and may pass it on for free.
- The licence gives no trademark rights in the name "Budlio" or its icon. Modified versions must be clearly marked as
  different and keep the credit "Based on Budlio".

Copyright (C) 2026 [TommasoAiello13](https://github.com/TommasoAiello13).
Budlio contains code translated and adapted from [CAPod](https://github.com/d4rken-org/capod) (GPL-3.0), which in part
builds on [AndroidHiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass) (Apache-2.0).
Font: Plus Jakarta Sans (SIL OFL 1.1).

<sub>Budlio is an independent project. It has not been authorized, sponsored, or otherwise approved by Apple Inc. or Google
LLC, and is not affiliated with them. AirPods and Siri are trademarks of Apple Inc., registered in the U.S. and other
countries and regions. Android, Google and Gemini are trademarks of Google LLC.</sub>
