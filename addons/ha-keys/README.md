# HA keys

The remote's colour buttons trigger Home Assistant automations. Each press calls a webhook on your Home Assistant;
an automation with a webhook trigger does the rest. A tap and a hold (half a second) are different webhooks, so the
four buttons give eight triggers. It works in any app, because the Clean Your TV launcher's remote-key helper takes
the buttons (`HOME_KEY_SERVICE=1`) and opens this add-on, which has no window: it sends the call and is gone. The
launcher stays offline. A community add-on, not made by or affiliated with the Home Assistant project.

| Button | Keycode | Tap webhook | Hold webhook |
|---|---|---|---|
| Red | 183 `KEYCODE_PROG_RED` | `<prefix>red` | `<prefix>red_hold` |
| Green | 184 `KEYCODE_PROG_GREEN` | `<prefix>green` | `<prefix>green_hold` |
| Yellow | 185 `KEYCODE_PROG_YELLOW` | `<prefix>yellow` | `<prefix>yellow_hold` |
| Blue | 186 `KEYCODE_PROG_BLUE` | `<prefix>blue` | `<prefix>blue_hold` |

The call is `POST <url>/api/webhook/<id>` with `{"button": "red", "hold": false, "source": "tv"}`. A webhook needs no
access token, so nothing secret is stored on the TV; the random prefix keeps the ids hard to guess, and
`local_only: true` in Home Assistant refuses calls from outside the home network. The press plays the system click
(the OK sound, when the TV's system sounds are on), and a small dark pill shows a dot in the button's colour and its
name ("Blue", "Blue · hold"), or "Home Assistant not reachable" with a grey dot when the call fails. Android shows
such a toast from the background only for apps that target API 29 or lower, so this add-on targets 29 (it is
sideloaded, never on Google Play; lint's ExpiredTargetSdkVersion is off). Inter: FONT-LICENSE-INTER-OFL.txt.

## Setup

1. Create `addons/ha-keys/ha.properties` (git-ignored, so the address and prefix stay out of the repo):

   ```properties
   url=http://192.168.1.10:8123
   # Any random string; the webhook ids are <prefix><button>.
   prefix=tv_k3j9x0p2qa_
   # Toast on the TV: all, errors or none.
   toast=all
   ```

2. Build and install (JDK 17 and Android SDK platform 34 with build-tools 34.0.0, as for the launcher):

   ```bash
   cd addons/ha-keys && ./gradlew assembleRelease
   TV_HOST=<tv ip> ../../tools/venv/bin/python -I ../../tools/tv.py --push app/build/outputs/apk/release/app-release.apk /data/local/tmp/addon.apk
   TV_HOST=<tv ip> ../../tools/venv/bin/python -I ../../tools/tv.py 'pm install -r /data/local/tmp/addon.apk; rm -f /data/local/tmp/addon.apk'
   ```

   The address and prefix are built in: after changing `ha.properties`, build and install again.

3. In the launcher's `config.xml`, map the buttons in `app_keys` (and add `<package android:name="local.hakeys" />`
   to the launcher manifest's `<queries>`), then rebuild the launcher with `HOME_KEY_SERVICE=1`:

   ```xml
   <item>183:local.hakeys/.Red</item>
   <item>hold:183:local.hakeys/.RedHold</item>
   ```

   and the same for 184 Green, 185 Yellow and 186 Blue. Check the codes on your remote with
   `tools/tv.py 'getevent -lt'` (KEY_RED and so on) or `logcat | grep keyCode=`.

4. In Home Assistant, one automation per button (Settings > Automations > Create > Edit in YAML):

   ```yaml
   alias: TV red button
   triggers:
     - trigger: webhook
       webhook_id: tv_k3j9x0p2qa_red
       local_only: true
       allowed_methods: [POST]
   actions:
     - action: light.toggle
       target:
         entity_id: light.living_room
   ```

   `trigger.json.button` and `trigger.json.hold` are there too, for one automation that handles several buttons.

## Permissions

| Permission | Why |
|---|---|
| `INTERNET` | The webhook call to your Home Assistant, and nothing else. Cleartext is allowed for a plain `http://` address on the home network. |

## Tested on

TCL Android TV, Android 14, MediaTek, remote BT_RC833A: the four colour buttons arrive as 183 to 186.
