// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * One commute's line on the bar, as text and colour roles: the next departure
 * the walk can still reach, how far off it is, the leave hint and the one after.
 * Departures the walk can't reach are skipped, not dimmed.
 */
final class Line {
    enum Tone { NORMAL, PRIMARY, ALERT, MUTED }

    final Commute commute;
    final String time, delay, in, hint, platform, arrival, then;
    final Tone hintTone;
    /** The data is out of date: the whole line greys out and the hint gives way to its age. */
    final boolean stale;
    /** When to leave for the departure shown, or Long.MAX_VALUE when none is shown. */
    final long leaveAt;
    /** No answer from the source yet. */
    final boolean waiting;
    /** The cancelled departure this one stands in for, such as "07:32 cancelled", or empty. The card says it, the bar doesn't. */
    final String cancelled;

    private Line(Commute commute, String time, String delay, String in, String hint, Tone hintTone,
                 String platform, String arrival, String then, boolean stale, long leaveAt, boolean waiting, String cancelled) {
        this.commute = commute;
        this.time = time;
        this.delay = delay;
        this.in = in;
        this.hint = hint;
        this.hintTone = hintTone;
        this.platform = platform;
        this.arrival = arrival;
        this.then = then;
        this.stale = stale;
        this.leaveAt = leaveAt;
        this.waiting = waiting;
        this.cancelled = cancelled;
    }

    static Line of(Commute c, Snapshot data, long now, TimeZone zone) {
        Words words = Words.now();
        if (data == null) return new Line(c, "", "", "", words.waiting, Tone.MUTED, "", "", "", false, Long.MAX_VALUE, true, "");
        Departure next = null, after = null;
        for (Departure d : data.departures) {
            if (Hint.of(d, c.walk, c.buffer, c.show, now).kind == Hint.Kind.UNREACHABLE) continue;
            if (next == null) next = d;
            // The API lists one train again for each way on from it: the next is a different departure.
            else if (d.planned != next.planned) { after = d; break; }
        }
        String cancelled = data.stale ? "" : cancelled(c, data, next, now, zone, words);
        if (next == null) return message(c, data.stale ? age(data, now, words) : words.noDeparture, data.stale, cancelled);
        int minutesAway = (int) Math.max(0, (next.expected() - now) / 60_000L);
        int late = next.delayMinutes();
        String hint = "";
        Tone tone = Tone.NORMAL;
        if (data.stale) {
            hint = age(data, now, words);
            tone = Tone.MUTED;
        } else {
            Hint h = Hint.of(next, c.walk, c.buffer, c.show, now);
            if (h.kind == Hint.Kind.LEAVE_NOW) { hint = words.leaveNow; tone = Tone.ALERT; }
            else if (h.kind == Hint.Kind.LEAVE_IN) { hint = Words.fill(words.leaveIn, h.minutes); tone = Tone.PRIMARY; }
        }
        return new Line(c, clock(next.planned, zone), late > 0 ? "+" + late : "", Words.fill(words.in, minutesAway),
            hint, tone, next.platform.isEmpty() ? "" : words.place(next.platform), c.showArrival ? arrival(next, zone, words) : "",
            after == null ? "" : Words.fill(words.then, clock(after.planned, zone)), data.stale,
            data.stale ? Long.MAX_VALUE : Hint.leaveAt(next, c.walk, c.buffer), false, cancelled);
    }

    private static Line message(Commute c, String text, boolean stale, String cancelled) {
        return new Line(c, "", "", "", text, Tone.MUTED, "", "", "", stale, Long.MAX_VALUE, false, cancelled);
    }

    /**
     * The first cancelled departure the walk could still have reached before the one shown. One that
     * leaves at the time of a departure still running isn't named: that train runs, another way on doesn't.
     */
    private static String cancelled(Commute c, Snapshot data, Departure next, long now, TimeZone zone, Words words) {
        for (Departure d : data.cancelled) {
            if (Hint.of(d, c.walk, c.buffer, c.show, now).kind == Hint.Kind.UNREACHABLE) continue;
            if (next != null && d.planned >= next.planned) continue;
            boolean runs = false;
            for (Departure other : data.departures) runs |= other.planned == d.planned;
            if (!runs) return Words.fill(words.cancelled, clock(d.planned, zone));
        }
        return "";
    }

    /** "~" marks a live estimate, so a planned time never reads as one. Empty where the source has no arrival. */
    private static String arrival(Departure d, TimeZone zone, Words words) {
        if (d.arrivalPrognosis != null) return Words.fill(words.arrives, "~" + clock(d.arrivalPrognosis, zone));
        return d.arrival == null ? "" : Words.fill(words.arrives, clock(d.arrival, zone));
    }

    private static String age(Snapshot data, long now, Words words) {
        return Words.fill(words.age, Math.max(1, (now - data.receivedAt) / 60_000L));
    }

    static String clock(long at, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone);
        c.setTimeInMillis(at);
        return String.format(Locale.ROOT, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }
}
