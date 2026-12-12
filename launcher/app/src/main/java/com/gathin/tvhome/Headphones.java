// This file has been edited with the assistance of an AI tool.
package com.gathin.tvhome;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.ContentObserver;
import android.database.Cursor;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * Local change: headphones_pill (config.xml), the headphones pill on Home and its dropdown. The Bluetooth work is
 * the add-on's (addons/headphone-switch): it lists the paired headphones, connects and disconnects them, and mutes
 * the TV when they drop. The launcher asks for no Bluetooth permission; it reads content://&lt;package&gt;/devices and
 * calls the provider's connect, disconnect and unmute, off the main thread. Like WeatherLine, the provider must be
 * the named package's own. It watches the add-on's change notices and Android's audio outputs while Home is on screen.
 */
final class Headphones {
    static final class Device {
        final String address;
        final String name;
        final boolean connected;
        final boolean connecting;
        final boolean failed;
        final boolean airPodsMax;

        Device(String address, String name, boolean connected, boolean connecting, boolean failed, boolean airPodsMax) {
            this.address = address;
            this.name = name;
            this.connected = connected;
            this.connecting = connecting;
            this.failed = failed;
            this.airPodsMax = airPodsMax;
        }
    }

    static final class State {
        static final State NONE = new State(Collections.emptyList(), true, false);

        final List<Device> devices;
        final boolean bluetoothOn;
        /** The add-on muted the speakers when headphones dropped, and the mute is still on. */
        final boolean mutedByGuard;

        State(List<Device> devices, boolean bluetoothOn, boolean mutedByGuard) {
            this.devices = devices;
            this.bluetoothOn = bluetoothOn;
            this.mutedByGuard = mutedByGuard;
        }

        Device connected() {
            for (Device d : devices) if (d.connected) return d;
            return null;
        }

        Device connecting() {
            for (Device d : devices) if (d.connecting) return d;
            return null;
        }

        Device find(String address) {
            for (Device d : devices) if (d.address.equals(address)) return d;
            return null;
        }
    }

    private final Context ctx;
    private final Uri devicesUri;
    private final Handler main;
    private final Consumer<State> show;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ContentObserver observer;
    private final AudioDeviceCallback outputs;
    private final Runnable read = this::read;
    private boolean watching;

    private Headphones(Context ctx, String authority, Handler main, Consumer<State> show) {
        this.ctx = ctx.getApplicationContext();
        this.devicesUri = new Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(authority)
                .appendPath("devices").build();
        this.main = main;
        this.show = show;
        observer = new ContentObserver(main) {
            @Override
            public void onChange(boolean selfChange) {
                soon();
            }
        };
        // Headphones becoming (or no longer being) an output: the pill follows at once, even before the add-on says so.
        outputs = new AudioDeviceCallback() {
            @Override
            public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
                if (hasBluetooth(added)) soon();
            }

            @Override
            public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
                if (hasBluetooth(removed)) soon();
            }
        };
    }

    /** Null when the key is empty or the package has no provider of its own under its package name. */
    static Headphones create(Context ctx, String pkg, Handler main, Consumer<State> show) {
        return available(ctx, pkg) ? new Headphones(ctx, pkg.trim(), main, show) : null;
    }

    /** The key names a package that is installed and has its provider under its own name. */
    static boolean available(Context ctx, String pkg) {
        if (pkg == null || pkg.trim().isEmpty()) return false;
        String authority = pkg.trim();
        ProviderInfo provider = ctx.getPackageManager().resolveContentProvider(authority, 0);
        return provider != null && authority.equals(provider.packageName);
    }

    private static boolean hasBluetooth(AudioDeviceInfo[] devices) {
        for (AudioDeviceInfo d : devices) {
            if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return true;
        }
        return false;
    }

    /** Home is on screen: read now and follow every change. */
    void start() {
        if (!watching) {
            try {
                ctx.getContentResolver().registerContentObserver(devicesUri, false, observer);
            } catch (SecurityException e) {
                // The add-on went away; the pill keeps what it had.
            }
            AudioManager am = ctx.getSystemService(AudioManager.class);
            if (am != null) am.registerAudioDeviceCallback(outputs, main);
            watching = true;
        }
        read();
    }

    /** Home is off screen: the add-on's guard still works, the pill waits. */
    void stop() {
        main.removeCallbacks(read);
        if (watching) {
            ctx.getContentResolver().unregisterContentObserver(observer);
            AudioManager am = ctx.getSystemService(AudioManager.class);
            if (am != null) am.unregisterAudioDeviceCallback(outputs);
        }
        watching = false;
    }

    void shutdown() {
        stop();
        io.shutdownNow();
    }

    /** Several notices come in a burst (ACL, A2DP, the audio route): one read after them. */
    private void soon() {
        main.removeCallbacks(read);
        main.postDelayed(read, 150);
    }

    void read() {
        run(() -> {
            State state = query();
            if (state != null) main.post(() -> show.accept(state));
        });
    }

    void connect(String address) {
        run(() -> call("connect", address));
    }

    void disconnect(String address) {
        run(() -> call("disconnect", address));
    }

    void unmute() {
        run(() -> call("unmute", null));
    }

    private void run(Runnable job) {
        try {
            io.execute(job);
        } catch (RejectedExecutionException shutDown) {
            // Home is being destroyed.
        }
    }

    private Bundle call(String method, String arg) {
        try {
            return ctx.getContentResolver().call(devicesUri, method, arg, null);
        } catch (RuntimeException gone) {
            return null;   // uninstalled or crashed mid-call
        }
    }

    /** Null when the add-on doesn't answer: keep what is on screen. */
    private State query() {
        List<Device> devices = new ArrayList<>();
        try (Cursor c = ctx.getContentResolver().query(devicesUri, null, null, null, null)) {
            if (c == null) return null;
            int address = c.getColumnIndexOrThrow("address"), name = c.getColumnIndexOrThrow("name");
            int connected = c.getColumnIndexOrThrow("connected"), connecting = c.getColumnIndexOrThrow("connecting");
            int failed = c.getColumnIndexOrThrow("failed"), airPodsMax = c.getColumnIndexOrThrow("airpods_max");
            while (c.moveToNext()) {
                devices.add(new Device(c.getString(address), c.getString(name), c.getInt(connected) == 1,
                        c.getInt(connecting) == 1, c.getInt(failed) == 1, c.getInt(airPodsMax) == 1));
            }
        } catch (RuntimeException gone) {
            return null;
        }
        Bundle state = call("state", null);
        boolean on = state == null || state.getBoolean("bluetooth_on", true);
        boolean muted = state != null && state.getBoolean("muted_by_guard", false);
        // The connected pair first, so it is the first row and the one OK lands on.
        devices.sort((a, b) -> Boolean.compare(b.connected, a.connected));
        return new State(devices, on, muted);
    }
}
