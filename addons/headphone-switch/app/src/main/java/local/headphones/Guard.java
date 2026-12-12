// This file has been edited with the assistance of an AI tool.
package local.headphones;

/**
 * The drop guard's decisions, with no Android types so the JVM tests cover them: whether a disconnect is headphones
 * dropping (mute the speakers and say so) or something else (a switch, a disconnect asked for on Home, a pairing
 * attempt that never carried sound, the TV going to standby), and when to lift the guard's own mute.
 */
final class Guard {
    /** A link this short never carried sound: a connect attempt that failed, not headphones in use. */
    static final long SHORT_LINK_MS = 4_000;
    /** A disconnect asked for on Home (or the old pair dropped while switching) within this is not a drop. */
    static final long EXPECTED_MS = 20_000;
    /** The same drop reported twice (the ACL broadcast and the A2DP one) is handled once. */
    static final long REPEAT_MS = 5_000;

    enum Drop {
        /** Not a drop: do nothing. */
        IGNORE,
        /** Mute the speakers and show the toast. */
        MUTE,
        /** Already muted (by the owner or before): only the toast. */
        TOAST_ONLY,
        /** Sound goes through ARC or an amplifier with fixed volume: an app can't mute it, so say that. */
        CANT_MUTE,
    }

    private Guard() {
    }

    /**
     * @param audio           the device is headphones or a speaker, not a remote or a keyboard
     * @param fromA2dp        the A2DP profile reported it (connected before, disconnected now); false for an ACL report
     * @param a2dpReportsSeen this TV has delivered A2DP reports before, so an ACL report alone is left to them
     * @param linkMs          how long the link was up, or -1 when unknown (the add-on was installed while connected)
     * @param expected        Home asked to disconnect it, or to connect another pair, a moment ago
     * @param repeat          this device's drop was already handled a moment ago
     * @param screenOn        false while the TV is going to standby, which drops the headphones on purpose
     * @param otherConnected  other headphones are still connected for sound
     * @param muted           the speakers are muted already
     * @param volumeFixed     Android reports a fixed volume (HDMI ARC, an amplifier)
     */
    static Drop onDisconnect(boolean audio, boolean fromA2dp, boolean a2dpReportsSeen, long linkMs, boolean expected,
            boolean repeat, boolean screenOn, boolean otherConnected, boolean muted, boolean volumeFixed) {
        if (!audio || expected || repeat || !screenOn || otherConnected) return Drop.IGNORE;
        if (!fromA2dp) {
            if (a2dpReportsSeen) return Drop.IGNORE;   // the A2DP report decides
            if (linkMs >= 0 && linkMs < SHORT_LINK_MS) return Drop.IGNORE;
        }
        if (volumeFixed) return Drop.CANT_MUTE;
        return muted ? Drop.TOAST_ONLY : Drop.MUTE;
    }

    /** Headphones carry the sound again: undo only a mute the guard made, never one the owner set. */
    static boolean unmuteOnConnect(boolean audioConnected, boolean mutedByGuard) {
        return audioConnected && mutedByGuard;
    }

    /**
     * A device name fit for one line: control characters out, trimmed, at most 40 characters. AirPods add " - Find My"
     * to the name they give a non-Apple device (their Find My network); that part is left out.
     */
    static String clean(String name, String fallback) {
        if (name == null) return fallback;
        String n = name.replaceAll("\\p{C}", "").replaceAll("(?i)\\s*[-\u2013\u2014]\\s*Find My\\s*$", "").trim();
        if (n.isEmpty()) return fallback;
        return n.length() > 40 ? n.substring(0, 40).trim() + "…" : n;
    }

    /** "AirPods Max", "Sam's AirPods Max": Apple's over-ear headphones, which need a word about their case. */
    static boolean isAirPodsMax(String name) {
        return name != null && name.toLowerCase(java.util.Locale.ROOT).contains("airpods max");
    }
}
