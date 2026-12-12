// This file has been edited with the assistance of an AI tool.
package local.headphones;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

/**
 * The drop guard. Headphones that drop (flat battery, out of range, AirPods Max put in their case) mute the TV's
 * speakers and show a toast, so the sound doesn't jump into the room. When headphones carry the sound again the
 * guard lifts its own mute, never one the owner set. A disconnect asked for on Home, and the old pair while
 * switching, are not drops. Android wakes this for the broadcasts; nothing runs in between.
 */
@SuppressLint("ApplySharedPref")   // commit: the other report's thread reads these right after
public class GuardReceiver extends BroadcastReceiver {
    /** How long to wait for Android to make reconnected headphones the output before unmuting. */
    private static final long ROUTE_WAIT_MS = 8_000;
    /** The ACL and A2DP reports of one change arrive together, each on its own thread: decide one at a time. */
    private static final Object LOCK = new Object();

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        if (action == null || device == null) return;
        Context app = context.getApplicationContext();
        PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                handle(app, action, intent, device);
            } catch (SecurityException e) {
                Log.w(Bt.TAG, "no Bluetooth access: " + e);
            } finally {
                pending.finish();
            }
        }, "headphones-guard").start();
    }

    private static void handle(Context ctx, String action, Intent intent, BluetoothDevice device) {
        if (!Bt.isAudio(device)) return;
        SharedPreferences p = Bt.prefs(ctx);
        String address = device.getAddress();
        long now = System.currentTimeMillis();
        AudioManager am = ctx.getSystemService(AudioManager.class);
        clearStaleMute(p, am);

        if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
            p.edit().putLong(Bt.UP + address, now).apply();
            Bt.changed(ctx);
            unmuteWhenRouted(ctx, p, am, device);
        } else if (BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(action)) {
            int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
            int before = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1);
            p.edit().putBoolean(Bt.A2DP_REPORTS, true).apply();
            if (state == BluetoothProfile.STATE_CONNECTED) {
                p.edit().remove(Bt.CONNECTING + address).remove(Bt.FAILED + address).apply();
                Bt.changed(ctx);
                unmuteWhenRouted(ctx, p, am, device);
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                Bt.changed(ctx);
                boolean wasUp = before == BluetoothProfile.STATE_CONNECTED || before == BluetoothProfile.STATE_DISCONNECTING;
                if (wasUp) onDrop(ctx, p, am, device, true, now);
            } else {
                Bt.changed(ctx);
            }
        } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) {
            Bt.changed(ctx);
            onDrop(ctx, p, am, device, false, now);
        }
    }

    private static void onDrop(Context ctx, SharedPreferences p, AudioManager am, BluetoothDevice device,
            boolean fromA2dp, long now) {
        synchronized (LOCK) {
            decideDrop(ctx, p, am, device, fromA2dp, now);
        }
    }

    private static void decideDrop(Context ctx, SharedPreferences p, AudioManager am, BluetoothDevice device,
            boolean fromA2dp, long now) {
        String address = device.getAddress();
        long up = p.getLong(Bt.UP + address, -1);
        long linkMs = up < 0 || up > now ? -1 : now - up;
        boolean expected = Bt.since(p, Bt.EXPECT + address, now) < Guard.EXPECTED_MS;
        boolean repeat = Bt.since(p, Bt.DROPPED + address, now) < Guard.REPEAT_MS;
        PowerManager pm = ctx.getSystemService(PowerManager.class);
        boolean screenOn = pm == null || pm.isInteractive();
        boolean other = false;
        for (BluetoothDevice d : Bt.connected(Bt.a2dp(ctx, 1500))) {
            if (!d.getAddress().equals(address)) other = true;
        }
        boolean muted = am.isStreamMute(AudioManager.STREAM_MUSIC);
        Guard.Drop drop = Guard.onDisconnect(true, fromA2dp, p.getBoolean(Bt.A2DP_REPORTS, false), linkMs, expected,
                repeat, screenOn, other, muted, am.isVolumeFixed());
        Log.i(Bt.TAG, "disconnect (" + (fromA2dp ? "a2dp" : "acl") + ", link " + linkMs + " ms): " + drop);
        if (drop == Guard.Drop.IGNORE) return;
        p.edit().putLong(Bt.DROPPED + address, now).remove(Bt.UP + address).commit();
        String name = Bt.name(device);
        switch (drop) {
            case MUTE:
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
                p.edit().putBoolean(Bt.MUTED_BY_GUARD, true).commit();
                Bt.changed(ctx);
                Toasts.show(ctx, name + " disconnected", "TV sound muted · Volume up to unmute", Toasts.RED);
                break;
            case TOAST_ONLY:
                Toasts.show(ctx, name + " disconnected", "The TV stays muted", Toasts.RED);
                break;
            case CANT_MUTE:
                Toasts.show(ctx, name + " disconnected", "Sound is back on the TV's audio output", Toasts.RED);
                break;
            default:
                break;
        }
    }

    /**
     * Headphones are back: once Android has made them the output, lift the guard's mute. Unmuting before that would
     * let the speakers play for a moment.
     */
    private static void unmuteWhenRouted(Context ctx, SharedPreferences p, AudioManager am, BluetoothDevice device) {
        if (!p.getBoolean(Bt.MUTED_BY_GUARD, false)) return;
        long until = SystemClock.elapsedRealtime() + ROUTE_WAIT_MS;
        while (!Bt.soundOnHeadphones(am) && SystemClock.elapsedRealtime() < until) SystemClock.sleep(250);
        SystemClock.sleep(300);   // let the route settle
        synchronized (LOCK) {
            if (!Guard.unmuteOnConnect(Bt.soundOnHeadphones(am), p.getBoolean(Bt.MUTED_BY_GUARD, false))) return;
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
            p.edit().putBoolean(Bt.MUTED_BY_GUARD, false).commit();
        }
        Bt.changed(ctx);
        Log.i(Bt.TAG, "headphones back: unmuted");
        Toasts.show(ctx, Bt.name(device) + " connected", "TV sound unmuted", Toasts.GREEN);
    }

    /** The owner unmuted by hand since: the guard no longer owns a mute, and must not lift a later one of theirs. */
    static void clearStaleMute(SharedPreferences p, AudioManager am) {
        if (p.getBoolean(Bt.MUTED_BY_GUARD, false) && !am.isStreamMute(AudioManager.STREAM_MUSIC)) {
            p.edit().putBoolean(Bt.MUTED_BY_GUARD, false).apply();
        }
    }
}
