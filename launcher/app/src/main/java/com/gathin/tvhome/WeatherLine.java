// This file has been edited with the assistance of an AI tool.
package com.gathin.tvhome;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * Local change: weather_line (config.xml), one line of weather text under the clock from a local add-on that does
 * the fetching (addons/weather-line). The launcher only reads content://&lt;package&gt;/now, while Home is on screen,
 * and stays offline. Like GameDay, the provider must be the named package's own.
 */
final class WeatherLine {
    /** While Home stays on screen, ask again this often; the add-on decides whether a fetch is due. */
    private static final long REREAD_MS = 10 * 60_000L;

    private final Context ctx;
    private final Uri uri;
    private final Handler main;
    private final Consumer<String> show;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ContentObserver observer;
    private final Runnable reread = this::reread;
    private boolean watching;

    private WeatherLine(Context ctx, Uri uri, Handler main, Consumer<String> show) {
        this.ctx = ctx;
        this.uri = uri;
        this.main = main;
        this.show = show;
        observer = new ContentObserver(main) {
            @Override
            public void onChange(boolean selfChange) {
                read();
            }
        };
    }

    /** Null when the key is empty or the package has no provider of its own under its package name. */
    static WeatherLine create(Context ctx, String pkg, Handler main, Consumer<String> show) {
        if (pkg == null || pkg.trim().isEmpty()) return null;
        String authority = pkg.trim();
        ProviderInfo provider = ctx.getPackageManager().resolveContentProvider(authority, 0);
        if (provider == null || !authority.equals(provider.packageName)) return null;
        Uri uri = new Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(authority).appendPath("now").build();
        return new WeatherLine(ctx, uri, main, show);
    }

    /** Home is on screen: read now, watch for the add-on's change, and re-read now and then. */
    void start() {
        if (!watching) {
            try {
                ctx.getContentResolver().registerContentObserver(uri, false, observer);
                watching = true;
            } catch (SecurityException e) {
                // The add-on went away; the line keeps what it had.
            }
        }
        reread();
    }

    /** Home is off screen: nothing runs until it is back. */
    void stop() {
        main.removeCallbacks(reread);
        if (watching) ctx.getContentResolver().unregisterContentObserver(observer);
        watching = false;
    }

    void shutdown() {
        stop();
        io.shutdownNow();
    }

    private void reread() {
        main.removeCallbacks(reread);
        read();
        main.postDelayed(reread, REREAD_MS);
    }

    /** One query off the main thread (the provider lives in the add-on's process); an empty answer hides the line. */
    void read() {
        try {
            io.execute(() -> {
                String text = "";
                try (Cursor c = ctx.getContentResolver().query(uri, new String[] {"text"}, null, null, null)) {
                    if (c != null && c.moveToFirst()) text = c.getString(0);
                } catch (RuntimeException gone) {
                    return;   // uninstalled or crashed mid-query: keep what is on screen
                }
                String line = text == null ? "" : text;
                main.post(() -> show.accept(line));
            });
        } catch (RejectedExecutionException shutDown) {
            // Home is being destroyed.
        }
    }
}
