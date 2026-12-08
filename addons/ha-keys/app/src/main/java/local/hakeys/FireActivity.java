// This file has been edited with the assistance of an AI tool.
package local.hakeys;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * One remote button, one Home Assistant webhook. The launcher opens an alias such as ".Red" or ".RedHold"; the
 * alias name gives the button ("red", "red_hold"), the webhook id is ha.properties' prefix plus that, and the body is
 * {"button": "red", "hold": false, "source": "tv"}. No window: it finishes at once and the call runs on a thread.
 * The press plays the system click (the OK sound, when the TV's system sounds are on), and the answer shows a small
 * pill with a dot in the button's colour and its name.
 */
public class FireActivity extends Activity {
    private static final int TIMEOUT_MS = 4_000;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ComponentName opened = getIntent().getComponent();
        String alias = opened == null ? "" : opened.getClassName();
        alias = alias.substring(alias.lastIndexOf('.') + 1);
        boolean hold = alias.endsWith("Hold");
        String colour = (hold ? alias.substring(0, alias.length() - 4) : alias).toLowerCase(Locale.ROOT);
        Context app = getApplicationContext();
        finish();
        if (colour.isEmpty() || colour.equals("fireactivity")) return;
        AudioManager audio = getSystemService(AudioManager.class);
        if (audio != null) audio.playSoundEffect(AudioManager.FX_KEY_CLICK);
        String url = getString(R.string.ha_url).replaceAll("/+$", "");
        String id = getString(R.string.ha_prefix) + colour + (hold ? "_hold" : "");
        String toast = getString(R.string.ha_toast);
        String label = colour.substring(0, 1).toUpperCase(Locale.ROOT) + colour.substring(1) + (hold ? " · hold" : "");
        int dot = dotColour(colour);
        if (url.isEmpty()) {
            show(app, "Home Assistant: no address in ha.properties", GREY, !toast.equals("none"));
            return;
        }
        new Thread(() -> {
            boolean sent;
            try {
                sent = post(url + "/api/webhook/" + id, colour, hold);
            } catch (IOException | RuntimeException e) {
                sent = false;
            }
            if (sent) show(app, label, dot, toast.equals("all"));
            else show(app, "Home Assistant not reachable", GREY, !toast.equals("none"));
        }, "ha-webhook").start();
    }

    private static boolean post(String url, String colour, boolean hold) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(TIMEOUT_MS);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        try {
            JSONObject body = new JSONObject();
            body.put("button", colour);
            body.put("hold", hold);
            body.put("source", "tv");
            try (OutputStream out = c.getOutputStream()) {
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = c.getResponseCode();
            return code >= 200 && code < 300;
        } catch (org.json.JSONException e) {
            return false;
        } finally {
            c.disconnect();
        }
    }

    private static final int GREY = 0xFF9AA0A6;

    /** Google's colours, as on the launcher's banners. */
    private static int dotColour(String colour) {
        switch (colour) {
            case "red": return 0xFFEA4335;
            case "green": return 0xFF34A853;
            case "yellow": return 0xFFFBBC04;
            case "blue": return 0xFF4285F4;
            default: return GREY;
        }
    }

    /** A dark pill: a dot in the button's colour, then the text in Inter. */
    @SuppressWarnings("deprecation")   // Toast.setView: allowed from the background below target API 30
    private static void show(Context app, String text, int dot, boolean on) {
        if (!on) return;
        new Handler(Looper.getMainLooper()).post(() -> {
            float dp = app.getResources().getDisplayMetrics().density;
            LinearLayout pill = new LinearLayout(app);
            pill.setOrientation(LinearLayout.HORIZONTAL);
            pill.setGravity(Gravity.CENTER_VERTICAL);
            pill.setPadding(Math.round(18 * dp), Math.round(11 * dp), Math.round(22 * dp), Math.round(11 * dp));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xE6202124);
            bg.setCornerRadius(24 * dp);
            bg.setStroke(Math.max(1, Math.round(dp)), 0x33FFFFFF);
            pill.setBackground(bg);

            View circle = new View(app);
            GradientDrawable fill = new GradientDrawable();
            fill.setShape(GradientDrawable.OVAL);
            fill.setColor(dot);
            fill.setStroke(Math.max(1, Math.round(dp)), 0x40FFFFFF);
            circle.setBackground(fill);
            int size = Math.round(16 * dp);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMarginEnd(Math.round(12 * dp));
            pill.addView(circle, lp);

            TextView label = new TextView(app);
            label.setText(text);
            label.setTextColor(Color.WHITE);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            try {
                label.setTypeface(app.getResources().getFont(R.font.inter_regular));
            } catch (RuntimeException ignored) {
                // the TV's own font
            }
            pill.addView(label);

            Toast t = new Toast(app);
            t.setView(pill);
            t.setDuration(Toast.LENGTH_SHORT);
            t.show();
        });
    }
}
