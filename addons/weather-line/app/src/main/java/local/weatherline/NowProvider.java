// This file has been edited with the assistance of an AI tool.
package local.weatherline;

import android.Manifest;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * The weather as one line of text for the Clean Your TV launcher's header: "3° · Partly cloudy".
 * Home queries content://local.weatherline/now when it comes on screen; the answer is the last reading, and a
 * reading older than 30 minutes starts one fetch in the background, after which Home is told the row changed.
 * Nothing runs unless Home asks.
 */
public final class NowProvider extends ContentProvider {
    static final Uri URI = Uri.parse("content://local.weatherline/now");
    private static final long REFRESH_MS = 30 * 60_000L;
    private static final long RETRY_MS = 5 * 60_000L;
    /** A reading this old is not shown: the TV was off and the fetch has not come back yet. */
    private static final long STALE_MS = 3 * 60 * 60_000L;
    private static final int TIMEOUT_MS = 8_000;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private volatile boolean fetching;
    private volatile long lastTry;

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        SharedPreferences prefs = prefs();
        String text = prefs.getString("line", "");
        long at = prefs.getLong("line_at", 0);
        long now = System.currentTimeMillis();
        boolean old = now - at >= REFRESH_MS || at > now;
        if (old && !fetching && now - lastTry >= RETRY_MS) {
            fetching = true;
            lastTry = now;
            io.execute(this::fetch);
        }
        MatrixCursor cursor = new MatrixCursor(new String[] {"text"});
        if (!text.isEmpty() && now - at < STALE_MS && at <= now) cursor.addRow(new Object[] {text});
        return cursor;
    }

    private SharedPreferences prefs() {
        return getContext().getSharedPreferences("now", Context.MODE_PRIVATE);
    }

    private void fetch() {
        try {
            SharedPreferences prefs = prefs();
            Location here = locate();
            double lat, lon;
            if (here != null) {
                lat = here.getLatitude();
                lon = here.getLongitude();
                prefs.edit().putFloat("lat", (float) lat).putFloat("lon", (float) lon).apply();
            } else if (prefs.contains("lat")) {
                lat = prefs.getFloat("lat", 0);
                lon = prefs.getFloat("lon", 0);
            } else {
                Log.w("WeatherLine", "no location");
                return;
            }
            String text = line(lat, lon);
            prefs.edit().putString("line", text).putLong("line_at", System.currentTimeMillis()).apply();
            getContext().getContentResolver().notifyChange(URI, null);
        } catch (Exception e) {
            Log.w("WeatherLine", "fetch failed", e);
            // Offline or a bad reply: the last line stays until it is stale, and the next query tries again.
        } finally {
            fetching = false;
        }
    }

    /** The newest location the TV knows, or one fresh network fix; null without permission or location. */
    private Location locate() {
        Context ctx = getContext();
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        LocationManager lm = ctx.getSystemService(LocationManager.class);
        if (lm == null) return null;
        try {
            Location best = null;
            for (String provider : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(provider);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
            if (best != null || Build.VERSION.SDK_INT < 30
                    || !lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                return best;
            }
            CountDownLatch done = new CountDownLatch(1);
            Location[] fix = new Location[1];
            lm.getCurrentLocation(LocationManager.NETWORK_PROVIDER, null, Runnable::run, l -> {
                fix[0] = l;
                done.countDown();
            });
            done.await(10, TimeUnit.SECONDS);
            return fix[0];
        } catch (SecurityException | IllegalArgumentException | InterruptedException e) {
            return null;
        }
    }

    /** Blocking: Open-Meteo for the place, as the header line: the temperature now and the conditions. */
    static String line(double lat, double lon) throws IOException, org.json.JSONException {
        // Two decimals is about 1 km: enough for the weather, no more of where the TV is than that.
        String url = String.format(Locale.ROOT, "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f"
                + "&current=temperature_2m,weather_code,is_day", lat, lon);
        JSONObject json = get(url);
        JSONObject current = json.getJSONObject("current");
        int temp = (int) Math.round(current.getDouble("temperature_2m"));
        String words = words(current.getInt("weather_code"), current.optInt("is_day", 1) == 1);
        return temp + "° · " + words;
    }

    /** Plain words for a WMO weather code. */
    static String words(int code, boolean day) {
        switch (code) {
            case 0: return day ? "Sunny" : "Clear";
            case 1: return day ? "Mostly sunny" : "Mostly clear";
            case 2: return "Partly cloudy";
            case 3: return "Overcast";
            case 45: case 48: return "Fog";
            case 51: return "Light drizzle";
            case 53: return "Drizzle";
            case 55: return "Heavy drizzle";
            case 56: case 57: return "Freezing drizzle";
            case 61: return "Light rain";
            case 63: return "Rain";
            case 65: return "Heavy rain";
            case 66: case 67: return "Freezing rain";
            case 71: return "Light snow";
            case 73: return "Snow";
            case 75: return "Heavy snow";
            case 77: return "Snow grains";
            case 80: return "Light showers";
            case 81: return "Showers";
            case 82: return "Heavy showers";
            case 85: return "Light snow showers";
            case 86: return "Snow showers";
            case 95: return "Thunderstorm";
            case 96: case 99: return "Thunderstorm, hail";
            default: return "Cloudy";
        }
    }

    private static JSONObject get(String url) throws IOException, org.json.JSONException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(TIMEOUT_MS);
        connection.setReadTimeout(TIMEOUT_MS);
        try (InputStream in = connection.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) != -1; ) {
                out.write(buffer, 0, n);
                if (out.size() > 64 * 1024) throw new IOException("reply too large");
            }
            return new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
        } finally {
            connection.disconnect();
        }
    }

    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] args) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
}
