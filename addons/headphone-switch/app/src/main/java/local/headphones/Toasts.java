// This file has been edited with the assistance of an AI tool.
package local.headphones;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * The guard's toast: a dark pill like the ha-keys one, with the headphones icon in a coloured circle, the headphones'
 * name and what happened to the sound under it. Shown from the background, which Android allows for a toast with
 * its own view only below target API 30 (see build.gradle).
 */
final class Toasts {
    static final int RED = 0xFFEA4335;
    static final int GREEN = 0xFF34A853;
    static final int GREY = 0xFF9AA0A6;

    private Toasts() {
    }

    @SuppressWarnings("deprecation")   // Toast.setView: allowed from the background below target API 30
    static void show(Context ctx, String title, String detail, int colour) {
        Context app = ctx.getApplicationContext();
        new Handler(Looper.getMainLooper()).post(() -> {
            float dp = app.getResources().getDisplayMetrics().density;
            LinearLayout pill = new LinearLayout(app);
            pill.setOrientation(LinearLayout.HORIZONTAL);
            pill.setGravity(Gravity.CENTER_VERTICAL);
            pill.setPadding(Math.round(14 * dp), Math.round(12 * dp), Math.round(26 * dp), Math.round(12 * dp));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xEB202124);
            bg.setCornerRadius(32 * dp);
            bg.setStroke(Math.max(1, Math.round(dp)), 0x33FFFFFF);
            pill.setBackground(bg);

            ImageView icon = new ImageView(app);
            icon.setImageResource(R.drawable.ic_headphones);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(colour);
            icon.setBackground(circle);
            int pad = Math.round(8 * dp);
            icon.setPadding(pad, pad, pad, pad);
            int size = Math.round(40 * dp);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMarginEnd(Math.round(14 * dp));
            pill.addView(icon, lp);

            Typeface inter = null;
            try {
                inter = app.getResources().getFont(R.font.inter_regular);
            } catch (RuntimeException ignored) {
                // the TV's own font
            }
            LinearLayout lines = new LinearLayout(app);
            lines.setOrientation(LinearLayout.VERTICAL);
            TextView top = new TextView(app);
            top.setText(title);
            top.setTextColor(Color.WHITE);
            top.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            top.setSingleLine(true);
            if (inter != null) top.setTypeface(inter);
            lines.addView(top);
            if (detail != null && !detail.isEmpty()) {
                TextView bottom = new TextView(app);
                bottom.setText(detail);
                bottom.setTextColor(0xB3FFFFFF);
                bottom.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                bottom.setSingleLine(true);
                if (inter != null) bottom.setTypeface(inter);
                lines.addView(bottom);
            }
            pill.addView(lines);

            Toast t = new Toast(app);
            t.setView(pill);
            t.setDuration(Toast.LENGTH_LONG);
            t.show();
        });
    }
}
