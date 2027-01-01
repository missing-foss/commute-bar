// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import me.jxl.kiosk.plugins.PluginHost;

/**
 * What the bar tells the rest of the kiosk: a text sensor per commute with its
 * line, a "leave now" binary sensor, the leaveNow trigger when it turns on,
 * and a status tile for Remote Admin. With ESPHome on, the sensors reach Home
 * Assistant, so an automation there can announce or flash a light. The plugin
 * itself never makes a sound.
 *
 * Each is published only when it changes: the host limits how often tiles
 * change, and every publication is a message to Home Assistant.
 */
final class Outputs {
    static final String LEAVE_NOW = "leave_now", TRIGGER = "leaveNow", TILE = "commute_bar";
    /**
     * How long leave_now must have been off for the trigger to fire again. The data can change its mind
     * for a moment, and nobody should be told twice to leave for the same train. The next departure's
     * minute to leave comes later than this.
     */
    static final long SETTLED_MS = 30_000L;

    /** What each text sensor last said, name and value: a rename reaches Home Assistant even when the value doesn't change. */
    private final Map<String, String> texts = new HashMap<>();
    private Boolean leaving;
    /** When leave_now last turned off, or null when it hasn't been on yet. */
    private Long offSince;
    private String tile;
    private boolean entities = true, tiles = true, triggers = true;

    /** The sensor key for a commute: next_1 to next_3, by its place in the list. */
    static String key(Commute c) { return "next_" + (c.index + 1); }

    /** What a commute's text sensor says: its line as one string, or why there is none. */
    static String text(Line l) {
        StringBuilder out = new StringBuilder();
        for (String part : new String[] {l.time, l.delay, l.in, l.hint, l.platform, l.then}) {
            if (part.isEmpty()) continue;
            if (out.length() > 0) out.append(" · ");
            out.append(part);
        }
        return out.toString();
    }

    /**
     * open holds the lines of the commutes that are on now (in their window,
     * condition met), whether or not the bar is drawn. Commutes not open read
     * as empty, and leave_now is on while any open line says "leave now".
     */
    void publish(PluginHost host, List<Commute> commutes, List<Line> open, String tileLevel, String tileText, long at) {
        Map<Integer, Line> byIndex = new HashMap<>();
        boolean now = false;
        for (Line l : open) {
            byIndex.put(l.commute.index, l);
            // A stale line has no hint, so it never says "leave now".
            if (l.hintTone == Line.Tone.ALERT) now = true;
        }
        if (entities) {
            try {
                Set<String> keys = new HashSet<>();
                for (Commute c : commutes) {
                    String key = key(c);
                    keys.add(key);
                    Line l = byIndex.get(c.index);
                    String value = l == null ? "" : text(l);
                    String said = c.name + "\n" + value;
                    if (!said.equals(texts.get(key))) {
                        host.publishTextSensor(key, c.name, value);
                        texts.put(key, said);
                    }
                }
                for (String gone : new HashSet<>(texts.keySet())) {
                    if (keys.contains(gone)) continue;
                    host.removeTextSensor(gone);
                    texts.remove(gone);
                }
                if (leaving == null || leaving != now) host.publishBinarySensor(LEAVE_NOW, "Leave now", "", now);
            } catch (UnsupportedOperationException olderHost) {
                entities = false;
            }
        }
        // The trigger fires as the sensor turns on, not while it stays on, and not when the plugin
        // starts in a "leave now" minute: a restart isn't a reason to tell anyone to leave.
        if (now && Boolean.FALSE.equals(leaving) && triggers && settled(at)) {
            try { host.fireTrigger(TRIGGER); } catch (UnsupportedOperationException olderHost) { triggers = false; }
        }
        if (!now && Boolean.TRUE.equals(leaving)) offSince = at;
        leaving = now;
        String verdict = tileLevel + "|" + tileText;
        if (tiles && !verdict.equals(tile)) {
            try {
                host.publishStatusTile(TILE, "Commute Bar", tileLevel, tileText);
                tile = verdict;
            } catch (UnsupportedOperationException olderHost) {
                tiles = false;
            } catch (IllegalStateException rateLimited) {
                // Left as it was; the next redraw tries again.
            }
        }
    }

    /** Whether leave_now has been off long enough to fire again. A clock set back doesn't hold the trigger up. */
    private boolean settled(long at) {
        return offSince == null || at < offSince || at - offSince >= SETTLED_MS;
    }

    /**
     * The tile's verdict. Green while every open commute has fresh data,
     * amber when one is stale or still waiting, grey when none is open. idle says
     * that one is open but not asked for, since neither the bar nor a card shows.
     */
    static String[] tile(List<Commute> commutes, List<Line> open, boolean idle) {
        Words words = Words.now();
        if (commutes.isEmpty()) return new String[] {"", words.noCommutes};
        if (open.isEmpty()) return new String[] {"", idle ? words.nothingShown : words.waitingWindow};
        for (Line l : open) {
            // Stale, or no answer yet. "No departure in reach" is an answer.
            if (l.stale || l.waiting) return new String[] {"warn", cut(l.commute.name + ": " + l.hint)};
        }
        return new String[] {"on", open.size() == 1 ? words.oneUpToDate : Words.fill(words.upToDate, open.size())};
    }

    /** A tile's text is at most 80 characters. */
    private static String cut(String text) { return text.length() > 80 ? text.substring(0, 79) + "…" : text; }
}
