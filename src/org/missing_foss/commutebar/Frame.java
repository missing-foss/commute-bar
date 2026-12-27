// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/**
 * What the bar shows at one instant, worked out without any view: hidden,
 * collapsed to a tab with the most urgent line, or expanded with one line
 * per commute or one rotating line. The plugin draws it and reserves its depth.
 */
final class Frame {
    enum Mode { HIDDEN, COLLAPSED, EXPANDED }

    /** Each line of the list is 32 dp, inside 4 dp above and below. */
    static final int LINE_DP = 32, LIST_PAD_DP = 4, ROTATING_DP = 40;
    /** The credit line under an expanded bar's lines, divider included. */
    static final int CREDIT_DP = 24;
    /** How long the rotating line shows each commute; the most urgent shows twice as long. */
    static final long TURN_MS = 8_000L;
    /** How long the bar stays expanded after someone was last seen, or after a tap on the tab. */
    static final long PRESENCE_MS = 60_000L;

    final Mode mode;
    /** The lines drawn, top to bottom. One for the rotating line and the tab. */
    final List<Line> lines;
    /** The depth the dashboard keeps clear, in dp. The tab reserves nothing. */
    final int depth;
    /**
     * The networks the expanded bar credits under its lines: those of the
     * commutes shown whose data asks for it, each once. Empty for none, and
     * always while collapsed: a tab has no room.
     */
    final List<String> credits;

    private Frame(Mode mode, List<Line> lines, int depth) {
        this.mode = mode;
        this.lines = lines;
        this.credits = mode == Mode.EXPANDED ? credits(lines) : Collections.<String>emptyList();
        this.depth = depth + (credits.isEmpty() ? 0 : CREDIT_DP);
    }

    static final Frame HIDDEN = new Frame(Mode.HIDDEN, Collections.<Line>emptyList(), 0);

    /** Entur's data is licensed under NLOD 2.0, which asks for its source to be named. Swiss and Belgian data asks for none. */
    static List<String> credits(List<Line> shown) {
        java.util.Set<String> names = new java.util.LinkedHashSet<>();
        for (Line l : shown) if (EnturNetwork.NAME.equals(l.commute.network)) names.add("Entur");
        return Collections.unmodifiableList(new ArrayList<>(names));
    }

    /**
     * expandedUntil is when the bar last had a reason to stay expanded (someone
     * seen, or the tab tapped) plus PRESENCE_MS; it only matters while the options ask for the tab.
     */
    static Frame of(Options options, List<Commute> commutes, Map<Integer, Snapshot> data,
                    long now, TimeZone zone, boolean screenOn, long expandedUntil) {
        return of(options, commutes, data, Collections.<Integer>emptySet(), now, zone, screenOn, expandedUntil);
    }

    /** unmet holds the commutes whose condition doesn't hold now: they stay off the bar even in their window. */
    static Frame of(Options options, List<Commute> commutes, Map<Integer, Snapshot> data, java.util.Set<Integer> unmet,
                    long now, TimeZone zone, boolean screenOn, long expandedUntil) {
        if (!screenOn || options.off) return HIDDEN;
        List<Line> open = new ArrayList<>();
        for (Commute c : commutes) {
            if (!unmet.contains(c.index) && c.schedule.contains(now, zone)) open.add(Line.of(c, data.get(c.index), now, zone));
        }
        if (open.isEmpty()) return HIDDEN;
        if (options.tab && now >= expandedUntil) {
            return new Frame(Mode.COLLAPSED, Collections.singletonList(mostUrgent(open)), 0);
        }
        if (options.rotating) {
            return new Frame(Mode.EXPANDED, Collections.singletonList(turn(open, now)), ROTATING_DP);
        }
        return new Frame(Mode.EXPANDED, Collections.unmodifiableList(open), 2 * LIST_PAD_DP + LINE_DP * open.size());
    }

    /** The line that has to leave first. Ties keep the list's order. */
    static Line mostUrgent(List<Line> lines) {
        Line best = lines.get(0);
        for (Line l : lines) if (l.leaveAt < best.leaveAt) best = l;
        return best;
    }

    /**
     * The rotating line at this instant. It is worked out from the clock, so
     * every redraw agrees and nothing has to be remembered between them.
     */
    static Line turn(List<Line> lines, long now) {
        Line urgent = mostUrgent(lines);
        long cycle = 0;
        for (Line l : lines) cycle += l == urgent ? 2 * TURN_MS : TURN_MS;
        long at = now % cycle;
        for (Line l : lines) {
            long span = l == urgent ? 2 * TURN_MS : TURN_MS;
            if (at < span) return l;
            at -= span;
        }
        return lines.get(lines.size() - 1);
    }

    /** Below these widths in dp, a line has no room for "then", then the platform. An arrival needs more for itself, and leaves "then" less. */
    static final int THEN_DP = 560, PLATFORM_DP = 440, ARRIVAL_DP = 570, THEN_WITH_ARRIVAL_DP = 680;

    /** Whether a line shows its arrival. "then" drops first, so this holds at every width where thenFits does. */
    static boolean arrivalFits(int widthDp, Words words) { return widthDp >= ARRIVAL_DP + words.wider; }

    static boolean thenFits(int widthDp, boolean arrival, Words words) { return widthDp >= (arrival ? THEN_WITH_ARRIVAL_DP : THEN_DP) + words.wider; }

    static boolean platformFits(int widthDp, Words words) { return widthDp >= PLATFORM_DP + words.wider; }

    /** The top-level settings the frame depends on. */
    static final class Options {
        static final String ALWAYS = "Always expanded", TAPPED = "Small tab until tapped", OFF = "Off";
        /** tab: a tab until tapped or seen expands it. sensing: being seen does. */
        final boolean rotating, bottom, tab, overScreensaver, sensing;
        /** No bar at all: only the dashboard card shows the commutes. */
        final boolean off;

        Options(boolean rotating, boolean bottom, boolean tab, boolean overScreensaver, boolean sensing) {
            this(rotating, bottom, tab, overScreensaver, sensing, false);
        }

        Options(boolean rotating, boolean bottom, boolean tab, boolean overScreensaver, boolean sensing, boolean off) {
            this.off = off;
            this.rotating = rotating;
            this.bottom = bottom;
            this.tab = tab;
            this.overScreensaver = overScreensaver;
            this.sensing = sensing;
        }

        static Options of(Map<String, Object> settings) {
            String form = String.valueOf(settings.get("barForm"));
            boolean always = ALWAYS.equals(form) || switchedOff(settings);
            return new Options("One rotating line".equals(settings.get("layout")), "Bottom".equals(settings.get("edge")),
                !always, Boolean.TRUE.equals(settings.get("overScreensaver")), !always && !TAPPED.equals(form), OFF.equals(form));
        }

        /** The form's old switch, saved off. It defaults to on and is never shown, so only that switch could have saved this. */
        static boolean switchedOff(Map<String, Object> settings) {
            return Boolean.FALSE.equals(settings.get("presence"));
        }

        @Override public boolean equals(Object o) {
            if (!(o instanceof Options)) return false;
            Options x = (Options) o;
            return rotating == x.rotating && bottom == x.bottom && tab == x.tab && overScreensaver == x.overScreensaver && sensing == x.sensing && off == x.off;
        }

        @Override public int hashCode() { return (rotating ? 1 : 0) | (bottom ? 2 : 0) | (tab ? 4 : 0) | (overScreensaver ? 8 : 0) | (sensing ? 16 : 0) | (off ? 32 : 0); }
    }
}
