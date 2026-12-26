# Security

## Reporting a problem

Please do not open a public issue for a security problem. Use **Security > Report a vulnerability** on the
repository page: it is not public. Say which phone, Android version and earbuds you use, and how to
repeat the problem. The connection log in the app helps. [PRIVACY.md](PRIVACY.md) lists what it holds. The app
writes no names in it and masks Bluetooth addresses, but read it before you share it.

## What the app can and cannot do

- It has no internet permission, so it cannot open a network connection. It reads no contacts, messages, location or audio.
- It talks only to a connected device that announces Apple's accessory service.
- Every message it can send is built in [`Aap.java`](src/app/budlio/Aap.java), and every value is
  checked or limited to its range first. There is no message for firmware, reset or rename.
- Other apps can reach only what Android needs to reach: the screen, the quick settings tile and the Bluetooth events.

## Known trade-off

Android's public way to open a connection does not accept the kind that the earbuds use: the source code of Android 16 and
17 refuses it. The app tries it first, in case a phone or a future version accepts it, and otherwise calls Android's own
hidden method for it. [`L2cap.java`](src/app/budlio/L2cap.java) unlocks the hidden methods of `BluetoothDevice`
alone. To do so the app reads and changes the memory of its own process, which lifts a block that Android puts there on
purpose. It touches no other app and needs no root. A future Android update may close this path, and the app would stop
connecting.

The first attempt asks Android for an authenticated and encrypted connection. If it fails, the next one does not require
it, and the attempts then alternate, because which of the two is accepted depends on the phone. Once a protected connection has worked,
the retries that follow a drop require protection too. A new start begins again from the first attempt.

## Is this APK the original?

The APKs published by the author are signed with the certificate that has this SHA-256 fingerprint:

```
23f07b92ae0c994884e860d61e0861507d20dfe0d603fdf2cb00a052cf261f5f
```

`apksigner verify --print-certs Budlio-0.9.12.apk` prints the fingerprint of the file you have. An APK that you build
yourself is signed with your key and shows another one.

## Your signing key

`build.py` creates a key the first time. Keep it outside this folder, make a copy, and never publish it: whoever has it
can sign an app that your phone accepts as an update of yours.
