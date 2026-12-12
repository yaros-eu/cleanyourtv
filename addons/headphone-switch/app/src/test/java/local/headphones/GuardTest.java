// This file has been edited with the assistance of an AI tool.
package local.headphones;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GuardTest {
    /** A drop reported by the A2DP profile, everything else ordinary. */
    private static Guard.Drop a2dp(boolean expected, boolean repeat, boolean screenOn, boolean other, boolean muted,
            boolean fixed) {
        return Guard.onDisconnect(true, true, true, 60_000, expected, repeat, screenOn, other, muted, fixed);
    }

    @Test
    public void headphonesDroppingMuteTheSpeakers() {
        assertEquals(Guard.Drop.MUTE, a2dp(false, false, true, false, false, false));
    }

    @Test
    public void alreadyMutedOnlyToasts() {
        assertEquals(Guard.Drop.TOAST_ONLY, a2dp(false, false, true, false, true, false));
    }

    @Test
    public void fixedVolumeSaysItCannotMute() {
        assertEquals(Guard.Drop.CANT_MUTE, a2dp(false, false, true, false, false, true));
    }

    @Test
    public void notADrop() {
        assertEquals("asked for on Home", Guard.Drop.IGNORE, a2dp(true, false, true, false, false, false));
        assertEquals("handled already", Guard.Drop.IGNORE, a2dp(false, true, true, false, false, false));
        assertEquals("standby", Guard.Drop.IGNORE, a2dp(false, false, false, false, false, false));
        assertEquals("other pair still on", Guard.Drop.IGNORE, a2dp(false, false, true, true, false, false));
        assertEquals("a remote", Guard.Drop.IGNORE,
                Guard.onDisconnect(false, true, true, 60_000, false, false, true, false, false, false));
    }

    @Test
    public void aclReportsAreLeftToA2dpWhereThoseArrive() {
        assertEquals(Guard.Drop.IGNORE,
                Guard.onDisconnect(true, false, true, 60_000, false, false, true, false, false, false));
    }

    @Test
    public void aclReportsDecideWithoutA2dpButNotForAShortLink() {
        assertEquals(Guard.Drop.MUTE,
                Guard.onDisconnect(true, false, false, 60_000, false, false, true, false, false, false));
        assertEquals(Guard.Drop.MUTE,
                Guard.onDisconnect(true, false, false, -1, false, false, true, false, false, false));
        assertEquals(Guard.Drop.IGNORE,
                Guard.onDisconnect(true, false, false, 1_500, false, false, true, false, false, false));
    }

    @Test
    public void unmutesOnlyItsOwnMuteOnceHeadphonesCarryTheSound() {
        assertTrue(Guard.unmuteOnConnect(true, true));
        assertFalse(Guard.unmuteOnConnect(true, false));
        assertFalse(Guard.unmuteOnConnect(false, true));
    }

    @Test
    public void names() {
        assertEquals("AirPods Max", Guard.clean(" AirPods Max\u0000 ", "?"));
        assertEquals("?", Guard.clean("  ", "?"));
        assertEquals("AirPods Max", Guard.clean("AirPods Max - Find My", "?"));
        assertEquals("Sam's AirPods Max", Guard.clean("Sam's AirPods Max \u2013 find my", "?"));
        assertEquals("Find My", Guard.clean("Find My", "?"));
        assertEquals("?", Guard.clean(null, "?"));
        assertTrue(Guard.clean("x".repeat(60), "?").endsWith("…"));
        assertTrue(Guard.isAirPodsMax("Sam's AirPods Max"));
        assertFalse(Guard.isAirPodsMax("AirPods Pro"));
    }
}
