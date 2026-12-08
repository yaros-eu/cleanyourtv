package com.gathin.photodream;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.WindowManager;

/**
 * The module card on cleanyourtv's Home: the same scene as the screensaver, right away. Local change: Back, OK and
 * the arrows go to Home (also when it was opened over another app, as on power-on). Holding OK or pressing Menu
 * opens the settings. (i) shows the next picture. The screen stays on while it shows.
 */
public class SlideshowActivity extends Activity {

    private Scene scene;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /** Local change: opened again while it shows (the launcher's (i) button, singleTop): the next picture. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (scene != null) scene.next();
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Built again on every start, so options changed in the settings show at once.
        scene = new Scene(this);
        setContentView(scene.root);
        scene.start();
    }

    @Override
    protected void onStop() {
        if (scene != null) scene.stop();
        scene = null;
        super.onStop();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SETTINGS) {
            openSettings();
            return true;
        }
        if (isOk(keyCode)) {
            // Not every remote has a Menu key that reaches apps, so holding OK opens the settings too.
            event.startTracking();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_INFO) return true;
        if (leavesToHome(keyCode)) return true;   // on the key's release, so Home does not get a stray release
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyLongPress(int keyCode, KeyEvent event) {
        if (isOk(keyCode)) {
            openSettings();
            return true;
        }
        return super.onKeyLongPress(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (isOk(keyCode)) {
            // A short press goes Home; a hold already opened the settings (the release is then marked so).
            if (!event.isCanceled() && (event.getFlags() & KeyEvent.FLAG_CANCELED_LONG_PRESS) == 0) goHome();
            return true;
        }
        // (i) when no helper takes it first: the next picture, as the launcher's mapping does.
        if (keyCode == KeyEvent.KEYCODE_INFO) {
            if (!event.isCanceled() && scene != null) scene.next();
            return true;
        }
        if (leavesToHome(keyCode)) {
            if (!event.isCanceled()) goHome();
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    private static boolean isOk(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    private static boolean leavesToHome(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_DPAD_UP
                || keyCode == KeyEvent.KEYCODE_DPAD_DOWN || keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    /** The TV's Home, not whatever was behind the slideshow. */
    private void goHome() {
        startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }

    private void openSettings() {
        startActivity(new Intent(this, SettingsActivity.class));
    }
}
