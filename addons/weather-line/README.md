# Weather line

The weather as one line of text under the clock on the Clean Your TV launcher's Home: "9° · Sunny". The launcher
stays offline: it reads the line from this add-on's read-only provider (`content://local.weatherline/now`), and
this add-on does the fetching. It is a local add-on for one TV, paired with a local launcher change
(`WeatherLine.java` and the `weather_line` key in `config.xml`); it is not a module card.

- **When it fetches:** only when Home asks. The answer is the last reading; a reading over 30 minutes old starts one
  fetch in the background, and Home is told when the new line is ready. Home asks again every 10 minutes while it
  stays on screen. A reading over 3 hours old is not shown. No activity, no service, nothing runs on its own.
- **Data:** [Open-Meteo](https://open-meteo.com/), no account or key: the temperature now and the WMO weather code,
  in words.
- **Where:** the TV's own coarse location (Wi-Fi based location must be on), rounded to about 1 km before it is
  sent. The last place is kept for when the TV has no fix.

## Permissions

| Permission | Why |
|---|---|
| `INTERNET` | Open-Meteo. |
| `ACCESS_COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION` | The TV's location; Home asks while the add-on is in the background. Granted over ADB. |

## Build and install

JDK 17 and Android SDK platform 34 with build-tools 34.0.0, as for the launcher:

```bash
cd addons/weather-line && ./gradlew assembleRelease
TV_HOST=<tv ip> ../../tools/venv/bin/python -I ../../tools/tv.py --push app/build/outputs/apk/release/app-release.apk /data/local/tmp/addon.apk
TV_HOST=<tv ip> ../../tools/venv/bin/python -I ../../tools/tv.py 'pm install -r /data/local/tmp/addon.apk; rm -f /data/local/tmp/addon.apk'
TV_HOST=<tv ip> ../../tools/venv/bin/python -I ../../tools/tv.py 'pm grant local.weatherline android.permission.ACCESS_COARSE_LOCATION; pm grant local.weatherline android.permission.ACCESS_BACKGROUND_LOCATION; appops set local.weatherline AUTO_START allow'
```

`AUTO_START` is for TCL firmware, whose TclAppBoot refuses to start an app for a provider query without it;
elsewhere the op does not exist and the command only reports that.

Then set `weather_line` to `local.weatherline` in the launcher's `config.xml` and rebuild the launcher. Remove: empty
`weather_line`, rebuild, `pm uninstall local.weatherline`.

## Tested on

TCL Android TV, Android 14, MediaTek.
