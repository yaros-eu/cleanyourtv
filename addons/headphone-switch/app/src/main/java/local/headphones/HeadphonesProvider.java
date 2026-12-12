// This file has been edited with the assistance of an AI tool.
package local.headphones;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Home's headphones pill talks to this.
 *
 * <ul>
 * <li>{@code query content://local.headphones/devices}: one row per paired headphones or speaker, with
 *     address, name, connected, connecting, failed (0/1) and airpods_max (0/1).</li>
 * <li>{@code call("state")}: bluetooth_on, muted_by_guard, volume_fixed.</li>
 * <li>{@code call("connect", address)}: disconnects the pair in use first (this TV keeps one at a time), then
 *     connects this one; the rows say Connecting until it is, or Didn't connect.</li>
 * <li>{@code call("disconnect", address)}: disconnects it; the guard knows it was asked for and doesn't mute.</li>
 * <li>{@code call("unmute")}: lifts the guard's mute.</li>
 * </ul>
 *
 * Every change is announced on the devices URI. Only apps signed like this one (the launcher, built on the same
 * machine) and ADB's shell get answers: the calls switch the TV's sound, and the names are the owner's.
 */
@SuppressLint("ApplySharedPref")   // commit: the guard must see "expected" before the disconnect it marks
public class HeadphonesProvider extends ContentProvider {
    private static final String[] COLUMNS = {"address", "name", "connected", "connecting", "failed", "airpods_max"};
    private static final int SHELL_UID = 2000;
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();

    @Override
    public boolean onCreate() {
        return true;
    }

    private boolean trusted() {
        int uid = Binder.getCallingUid();
        if (uid == Process.myUid() || uid == SHELL_UID) return true;
        Context ctx = getContext();
        return ctx != null && ctx.getPackageManager().checkSignatures(uid, Process.myUid()) == PackageManager.SIGNATURE_MATCH;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        if (!trusted()) return null;
        Context ctx = getContext();
        MatrixCursor out = new MatrixCursor(COLUMNS);
        try {
            BluetoothA2dp a2dp = Bt.a2dp(ctx, 2000);
            Set<String> on = new HashSet<>();
            for (BluetoothDevice d : Bt.connected(a2dp)) on.add(d.getAddress());
            SharedPreferences p = Bt.prefs(ctx);
            long now = System.currentTimeMillis();
            for (BluetoothDevice d : Bt.pairedAudio(ctx)) {
                String address = d.getAddress();
                boolean connected = on.contains(address);
                boolean connecting = !connected && Bt.since(p, Bt.CONNECTING + address, now) < Bt.CONNECT_MS;
                boolean failed = !connected && !connecting && Bt.since(p, Bt.FAILED + address, now) < Bt.FAILED_MS;
                String name = Bt.name(d);
                out.addRow(new Object[] {address, name, connected ? 1 : 0, connecting ? 1 : 0, failed ? 1 : 0,
                        Guard.isAirPodsMax(name) ? 1 : 0});
            }
        } catch (SecurityException e) {
            Log.w(Bt.TAG, "no Bluetooth access: " + e);
        }
        out.setNotificationUri(ctx.getContentResolver(), Bt.DEVICES);
        return out;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!trusted()) return null;
        Context ctx = getContext();
        Bundle out = new Bundle();
        AudioManager am = ctx.getSystemService(AudioManager.class);
        SharedPreferences p = Bt.prefs(ctx);
        switch (method) {
            case "state": {
                BluetoothAdapter adapter = Bt.adapter(ctx);
                GuardReceiver.clearStaleMute(p, am);
                out.putBoolean("bluetooth_on", adapter != null && adapter.isEnabled());
                out.putBoolean("muted_by_guard", p.getBoolean(Bt.MUTED_BY_GUARD, false));
                out.putBoolean("volume_fixed", am.isVolumeFixed());
                return out;
            }
            case "unmute": {
                if (p.getBoolean(Bt.MUTED_BY_GUARD, false)) {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
                    p.edit().putBoolean(Bt.MUTED_BY_GUARD, false).apply();
                    Bt.changed(ctx);
                }
                out.putBoolean("ok", true);
                return out;
            }
            case "connect":
            case "disconnect": {
                boolean connect = method.equals("connect");
                if (arg == null || !BluetoothAdapter.checkBluetoothAddress(arg)) {
                    out.putBoolean("ok", false);
                    return out;
                }
                if (connect) {
                    p.edit().putLong(Bt.CONNECTING + arg, System.currentTimeMillis()).remove(Bt.FAILED + arg).apply();
                } else {
                    p.edit().putLong(Bt.EXPECT + arg, System.currentTimeMillis()).apply();
                }
                Bt.changed(ctx);
                WORK.execute(() -> {
                    try {
                        if (connect) connect(ctx, arg);
                        else disconnect(ctx, arg);
                    } catch (SecurityException e) {
                        Log.w(Bt.TAG, method + ": no Bluetooth access: " + e);
                        if (connect) failed(ctx, arg);
                    }
                });
                out.putBoolean("ok", true);
                return out;
            }
            default:
                return null;
        }
    }

    private static void disconnect(Context ctx, String address) {
        BluetoothA2dp a2dp = Bt.a2dp(ctx, 3000);
        BluetoothAdapter adapter = Bt.adapter(ctx);
        if (a2dp == null || adapter == null) return;
        Bt.link(a2dp, adapter.getRemoteDevice(address), false);
        Bt.changed(ctx);
    }

    /**
     * This TV keeps one pair connected for sound (MaxConnectedAudioDevices 1), so the pair in use goes first, marked as
     * expected so the guard doesn't mute. AirPods Max that were just taken out of their case, or are busy with an
     * iPhone, may refuse the first try: one more after two seconds. If it still doesn't connect, the pair that was in
     * use is connected again, so the sound doesn't stay on the speakers.
     */
    private static void connect(Context ctx, String address) {
        BluetoothA2dp a2dp = Bt.a2dp(ctx, 3000);
        BluetoothAdapter adapter = Bt.adapter(ctx);
        if (a2dp == null || adapter == null) {
            failed(ctx, address);
            return;
        }
        BluetoothDevice target = adapter.getRemoteDevice(address);
        SharedPreferences p = Bt.prefs(ctx);
        boolean dropped = false;
        BluetoothDevice previous = null;
        for (BluetoothDevice d : Bt.connected(a2dp)) {
            if (d.getAddress().equals(address)) {
                p.edit().remove(Bt.CONNECTING + address).apply();
                Bt.changed(ctx);
                return;   // already the one
            }
            p.edit().putLong(Bt.EXPECT + d.getAddress(), System.currentTimeMillis()).commit();
            if (Bt.link(a2dp, d, false)) {
                dropped = true;
                previous = d;
            }
        }
        if (dropped) waitFor(a2dp, null, 4000);
        for (int attempt = 0; attempt < 2; attempt++) {
            if (attempt > 0) SystemClock.sleep(2000);
            if (!Bt.link(a2dp, target, true)) continue;
            if (waitFor(a2dp, address, attempt == 0 ? 9000 : 6000)) {
                p.edit().remove(Bt.CONNECTING + address).apply();
                Bt.changed(ctx);
                return;
            }
        }
        failed(ctx, address);
        if (previous != null && Bt.connected(a2dp).isEmpty()) {
            Log.i(Bt.TAG, "switch failed: back to the pair in use");
            Bt.link(a2dp, previous, true);
        }
    }

    /** Waits until the address is connected, or with a null address until nothing is. */
    private static boolean waitFor(BluetoothA2dp a2dp, String address, long ms) {
        long until = SystemClock.elapsedRealtime() + ms;
        while (true) {
            List<BluetoothDevice> now = Bt.connected(a2dp);
            boolean done = address == null ? now.isEmpty() : contains(now, address);
            if (done) return true;
            if (SystemClock.elapsedRealtime() >= until) return false;
            SystemClock.sleep(250);
        }
    }

    private static boolean contains(List<BluetoothDevice> devices, String address) {
        for (BluetoothDevice d : devices) if (d.getAddress().equals(address)) return true;
        return false;
    }

    private static void failed(Context ctx, String address) {
        Bt.prefs(ctx).edit().remove(Bt.CONNECTING + address).putLong(Bt.FAILED + address, System.currentTimeMillis()).apply();
        Bt.changed(ctx);
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
