// This file has been edited with the assistance of an AI tool.
package local.headphones;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Shared by the provider and the guard: the paired headphones, the A2DP profile (kept for the process's life), its
 * connect and disconnect, and the small state both sides keep in one SharedPreferences file.
 *
 * MissingPermission: lint reads the Android 12 annotations; at target API 29 the manifest's BLUETOOTH covers these.
 */
@SuppressLint("MissingPermission")
final class Bt {
    static final String TAG = "Headphones";
    static final Uri DEVICES = Uri.parse("content://local.headphones/devices");

    static final String PREFS = "headphones";
    /** The guard muted the speakers and has not lifted it yet. */
    static final String MUTED_BY_GUARD = "muted_by_guard";
    /** This TV delivers the A2DP connection reports to the guard (then ACL reports alone are not acted on). */
    static final String A2DP_REPORTS = "a2dp_reports_seen";
    /** Per address, wall-clock ms: when its link came up, a disconnect Home asked for, a handled drop. */
    static final String UP = "up:", EXPECT = "expect:", DROPPED = "dropped:";
    /** Per address: Home asked to connect it at this time; it failed at this time. */
    static final String CONNECTING = "connecting:", FAILED = "failed:";

    /** How long "Connecting…" may last before the row says it did not connect. */
    static final long CONNECT_MS = 15_000;
    /** How long "Didn't connect" stays on the row. */
    static final long FAILED_MS = 12_000;

    private static final Object LOCK = new Object();
    private static volatile BluetoothA2dp a2dp;
    private static CountDownLatch ready;

    private Bt() {
    }

    static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static BluetoothAdapter adapter(Context ctx) {
        BluetoothManager m = ctx.getSystemService(BluetoothManager.class);
        return m == null ? null : m.getAdapter();
    }

    /**
     * The A2DP profile, asked for once per process. It arrives on the main thread, so a caller there gets null until
     * it has; other threads wait up to waitMs for it.
     */
    static BluetoothA2dp a2dp(Context ctx, long waitMs) {
        BluetoothA2dp have = a2dp;
        if (have != null) return have;
        CountDownLatch latch;
        synchronized (LOCK) {
            if (ready == null) {
                BluetoothAdapter adapter = adapter(ctx);
                if (adapter == null || !adapter.isEnabled()) return null;
                ready = new CountDownLatch(1);
                CountDownLatch mine = ready;
                boolean asked = adapter.getProfileProxy(ctx.getApplicationContext(), new BluetoothProfile.ServiceListener() {
                    @Override
                    public void onServiceConnected(int profile, BluetoothProfile proxy) {
                        a2dp = (BluetoothA2dp) proxy;
                        mine.countDown();
                    }

                    @Override
                    public void onServiceDisconnected(int profile) {
                        // Bluetooth went off: ask again next time.
                        a2dp = null;
                        synchronized (LOCK) {
                            ready = null;
                        }
                    }
                }, BluetoothProfile.A2DP);
                if (!asked) {
                    ready = null;
                    return null;
                }
            }
            latch = ready;
        }
        if (Looper.myLooper() == Looper.getMainLooper() || waitMs <= 0) return a2dp;
        try {
            latch.await(waitMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return a2dp;
    }

    /** Headphones, a headset or a speaker over classic Bluetooth: something the TV can send sound to. */
    static boolean isAudio(BluetoothDevice d) {
        if (d == null) return false;
        if (d.getType() == BluetoothDevice.DEVICE_TYPE_LE) return false;   // the remote, a BLE keyboard
        BluetoothClass c = d.getBluetoothClass();
        if (c == null) return false;
        return c.getMajorDeviceClass() == BluetoothClass.Device.Major.AUDIO_VIDEO
                || c.hasService(BluetoothClass.Service.AUDIO);
    }

    /** The paired audio devices, by name. */
    static List<BluetoothDevice> pairedAudio(Context ctx) {
        BluetoothAdapter adapter = adapter(ctx);
        if (adapter == null || !adapter.isEnabled()) return Collections.emptyList();
        List<BluetoothDevice> out = new ArrayList<>();
        for (BluetoothDevice d : adapter.getBondedDevices()) if (isAudio(d)) out.add(d);
        out.sort((a, b) -> name(a).compareToIgnoreCase(name(b)));
        return out;
    }

    static String name(BluetoothDevice d) {
        String n;
        try {
            n = d.getName();
        } catch (SecurityException e) {
            n = null;
        }
        return Guard.clean(n, d.getAddress());
    }

    static List<BluetoothDevice> connected(BluetoothA2dp profile) {
        if (profile == null) return Collections.emptyList();
        try {
            return profile.getConnectedDevices();
        } catch (SecurityException e) {
            return Collections.emptyList();
        }
    }

    /**
     * The A2DP profile's own connect or disconnect. Not in the public API; a plain app may call them with Nearby
     * devices (BLUETOOTH_ADMIN below Android 12), as addons/bluetooth-connect does. True when Android took the request.
     */
    static boolean link(BluetoothA2dp profile, BluetoothDevice d, boolean connect) {
        try {
            Object ok = BluetoothA2dp.class.getMethod(connect ? "connect" : "disconnect", BluetoothDevice.class)
                    .invoke(profile, d);
            return Boolean.TRUE.equals(ok);
        } catch (ReflectiveOperationException | SecurityException e) {
            Log.w(TAG, (connect ? "connect" : "disconnect") + " refused: " + e);
            return false;
        }
    }

    /** Sound goes to Bluetooth headphones now (Android has made them an output). */
    static boolean soundOnHeadphones(AudioManager am) {
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return true;
        }
        return false;
    }

    static long since(SharedPreferences p, String key, long now) {
        long t = p.getLong(key, -1);
        return t < 0 || t > now ? Long.MAX_VALUE : now - t;
    }

    static void changed(Context ctx) {
        ctx.getContentResolver().notifyChange(DEVICES, null);
    }
}
