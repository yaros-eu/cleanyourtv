<!-- This file has been edited with the assistance of an AI tool. -->
# Headphone switch (local)

The Bluetooth side of Home's headphones pill (`headphones_pill` in the launcher's `config.xml`). Package
`local.headphones`, label "Headphones", no activity of its own.

- **Provider** `content://local.headphones/devices`: the paired headphones and speakers (classic Bluetooth, A2DP),
  each with connected, connecting and failed. `call("connect", address)` disconnects the pair in use first (this TV
  keeps one at a time), connects the new one, tries once more after 2 s, and goes back to the old pair if the new
  one doesn't come. `call("disconnect", address)`, `call("unmute")`, `call("state")`. Only apps signed with the same
  key (the launcher, built on this machine) and ADB's shell get answers.
- **Drop guard** (`GuardReceiver`, manifest receiver for the ACL and A2DP broadcasts): when headphones drop while the
  screen is on, the TV's music stream is muted and a toast says so. Not a drop: a disconnect picked on Home, the old
  pair while switching, a link that lasted under 4 s (a failed attempt), the TV going to standby, another pair still
  connected. When headphones carry the sound again it lifts its own mute (never one set by hand) and says so.
- Connect and disconnect use the A2DP profile's own `connect`/`disconnect` through reflection, as
  `addons/bluetooth-connect` does. Target API 29 on purpose: Bluetooth access comes with the install-time
  `BLUETOOTH` permission, and the toast may have an icon while the app is in the background.

## Build and install

```sh
cd addons/headphone-switch && ./gradlew assembleRelease     # JVM tests: ./gradlew testReleaseUnitTest
cd ../.. && MSYS_NO_PATHCONV=1 tools/venv/Scripts/python.exe tools/tv.py --push \
  addons/headphone-switch/app/build/outputs/apk/release/app-release.apk /data/local/tmp/hp.apk
tools/venv/Scripts/python.exe tools/tv.py 'pm install -r /data/local/tmp/hp.apk; rm /data/local/tmp/hp.apk; appops set local.headphones AUTO_START allow'
```

`AUTO_START`: TCL drops broadcasts to apps it hasn't allowed to start themselves, and the guard runs from one.

Check from ADB: `content query --uri content://local.headphones/devices`,
`content call --uri content://local.headphones --method state`, `logcat -s Headphones`.

Remove: `pm uninstall local.headphones`; the pill disappears on the next Home.
