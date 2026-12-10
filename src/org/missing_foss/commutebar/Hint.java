// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

/**
 * The leave hint for one departure. It plans with the delay less one minute,
 * because a delay can shrink and neither source says how sure it is, while
 * the line still shows the full delay.
 */
final class Hint {
    enum Kind { UNREACHABLE, LEAVE_NOW, LEAVE_IN, NONE }

    final Kind kind;
    /** Whole minutes until leaving, for LEAVE_IN; 0 otherwise. */
    final int minutes;

    private Hint(Kind kind, int minutes) {
        this.kind = kind;
        this.minutes = minutes;
    }

    /**
     * The time the hint plans with: the planned time plus the delay less one
     * minute, never before the planned time. A departure expected early is
     * planned at its expected time.
     */
    static long planned(Departure d) {
        long expected = d.expected();
        long late = expected - d.planned;
        if (late > 60_000L) return expected - 60_000L;
        return late > 0 ? d.planned : expected;
    }

    /**
     * walk and buffer are the row's minutes; show is how many minutes before
     * leaving "leave in N" appears.
     */
    static Hint of(Departure d, int walk, int buffer, int show, long now) {
        long at = planned(d);
        // Reachable: leaving now, and using up the buffer, still makes it.
        if (at - walk * 60_000L < now) return new Hint(Kind.UNREACHABLE, 0);
        long leaveAt = at - (walk + buffer) * 60_000L;
        if (now >= leaveAt) return new Hint(Kind.LEAVE_NOW, 0);
        // Rounded down, so it never promises a minute too many. Under a minute is "leave now".
        int n = (int) ((leaveAt - now) / 60_000L);
        if (n < 1) return new Hint(Kind.LEAVE_NOW, 0);
        if (n <= show) return new Hint(Kind.LEAVE_IN, n);
        return new Hint(Kind.NONE, 0);
    }

    /** When to leave for it, for ranking commutes by urgency. */
    static long leaveAt(Departure d, int walk, int buffer) {
        return planned(d) - (walk + buffer) * 60_000L;
    }
}
