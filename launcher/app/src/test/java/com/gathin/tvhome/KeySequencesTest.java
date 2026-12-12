package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.view.KeyEvent;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

public class KeySequencesTest {

    private static final String APP = "eu.yaros.privatetv/.MainActivity";

    private static KeySequences zeros() {
        return new KeySequences(Collections.singletonList("0000:" + APP));
    }

    /** Presses KEYCODE_0 at each of the given times; returns what the last press returned. */
    private static String zerosAt(KeySequences keys, long... times) {
        String result = null;
        for (long t : times) result = keys.press(KeyEvent.KEYCODE_0, t);
        return result;
    }

    @Test
    public void fourQuickZerosOpenTheTarget() {
        KeySequences keys = zeros();
        assertNull(zerosAt(keys, 0, 300, 600));
        assertEquals(APP, keys.press(KeyEvent.KEYCODE_0, 900));
    }

    @Test
    public void aPauseStartsOver() {
        KeySequences keys = zeros();
        assertNull(zerosAt(keys, 0, 300, 600 + KeySequences.GAP_MS + 1, 1500));
        assertEquals(APP, zerosAt(keys, 1800, 2100));
    }

    @Test
    public void anotherKeyStartsOver() {
        KeySequences keys = zeros();
        zerosAt(keys, 0, 100, 200);
        assertNull(keys.press(KeyEvent.KEYCODE_DPAD_DOWN, 300));
        assertNull(zerosAt(keys, 400));
        assertEquals(APP, zerosAt(keys, 500, 600, 700));
    }

    @Test
    public void anotherDigitBreaksTheSequence() {
        KeySequences keys = zeros();
        assertNull(zerosAt(keys, 0, 100));
        assertNull(keys.press(KeyEvent.KEYCODE_5, 200));
        assertNull(zerosAt(keys, 300, 400, 500));
        assertEquals(APP, zerosAt(keys, 600));
    }

    @Test
    public void startsOverAfterOpening() {
        KeySequences keys = zeros();
        assertEquals(APP, zerosAt(keys, 0, 100, 200, 300));
        assertNull(zerosAt(keys, 400, 500, 600));
    }

    @Test
    public void nothingConfiguredNeverMatches() {
        KeySequences keys = new KeySequences(Collections.emptyList());
        assertNull(zerosAt(keys, 0, 100, 200, 300));
    }

    @Test
    public void badEntriesAreSkipped() {
        Map<String, String> parsed = KeySequences.parse(Arrays.asList(
                "0000:" + APP, "0:too.short", "123456789:too.long", "12a4:not.digits", "1234:", "no colon", null,
                " 1234 : some.app "));
        assertEquals(2, parsed.size());
        assertEquals(APP, parsed.get("0000"));
        assertEquals("some.app", parsed.get("1234"));
    }
}
