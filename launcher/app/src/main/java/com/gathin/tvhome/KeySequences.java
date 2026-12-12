package com.gathin.tvhome;

import android.view.KeyEvent;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Local change: number-key sequences typed on Home (config.xml key_sequences) open a target, as
 * "0000:eu.yaros.privatetv/.MainActivity" for an app with no tile. Each digit must follow the previous one
 * within GAP_MS; a pause or any other key starts over. Targets take every app_keys form (RemoteKeys.launch).
 */
final class KeySequences {

    /** The longest pause between two digits of one sequence. */
    static final long GAP_MS = 800;

    private static final Pattern DIGITS = Pattern.compile("[0-9]{2,8}");
    private static final int MAX_DIGITS = 8;

    private final Map<String, String> targets;
    private final StringBuilder typed = new StringBuilder();
    private long lastPress;

    KeySequences(Iterable<String> entries) {
        targets = parse(entries);
    }

    /** digits -> target; entries that are not "<2 to 8 digits>:<target>" are skipped. */
    static Map<String, String> parse(Iterable<String> entries) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String entry : entries) {
            int colon = entry == null ? -1 : entry.indexOf(':');
            if (colon < 0) continue;
            String digits = entry.substring(0, colon).trim();
            String target = entry.substring(colon + 1).trim();
            if (DIGITS.matcher(digits).matches() && !target.isEmpty()) out.put(digits, target);
        }
        return Collections.unmodifiableMap(out);
    }

    /**
     * One key press (ACTION_DOWN, not a repeat) at {@code time} ms. Returns the target when the press completes a
     * sequence, else null.
     */
    String press(int keyCode, long time) {
        if (targets.isEmpty()) return null;
        if (keyCode < KeyEvent.KEYCODE_0 || keyCode > KeyEvent.KEYCODE_9) {
            typed.setLength(0);
            return null;
        }
        if (typed.length() > 0 && time - lastPress > GAP_MS) typed.setLength(0);
        lastPress = time;
        typed.append((char) ('0' + keyCode - KeyEvent.KEYCODE_0));
        if (typed.length() > MAX_DIGITS) typed.delete(0, typed.length() - MAX_DIGITS);
        String sofar = typed.toString();
        for (Map.Entry<String, String> sequence : targets.entrySet()) {
            if (sofar.endsWith(sequence.getKey())) {
                typed.setLength(0);
                return sequence.getValue();
            }
        }
        return null;
    }
}
