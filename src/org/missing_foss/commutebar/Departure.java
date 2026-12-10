// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

/**
 * One departure as a source reports it. Times are epoch milliseconds. A source
 * gives a prognosis, a delay in minutes, both or neither.
 */
final class Departure {
    final long planned;
    final Long prognosis;
    final Integer delay;
    /** May be empty: not every source or stop has them. */
    final String platform, line;
    /** Arrival at the destination, planned and live. Null where the source has none. */
    final Long arrival, arrivalPrognosis;

    Departure(long planned, Long prognosis, Integer delay, String platform, String line) {
        this(planned, prognosis, delay, platform, line, null, null);
    }

    Departure(long planned, Long prognosis, Integer delay, String platform, String line, Long arrival, Long arrivalPrognosis) {
        this.planned = planned;
        this.prognosis = prognosis;
        this.delay = delay;
        this.platform = platform == null ? "" : platform;
        this.line = line == null ? "" : line;
        this.arrival = arrival;
        this.arrivalPrognosis = arrivalPrognosis;
    }

    /** The prognosis, else the planned time plus the delay, else the planned time. */
    long expected() {
        if (prognosis != null) return prognosis;
        if (delay != null) return planned + delay * 60_000L;
        return planned;
    }

    /** The delay shown as "+N": whole minutes late, never negative. */
    int delayMinutes() {
        long late = expected() - planned;
        return late <= 0 ? 0 : (int) (late / 60_000L);
    }
}
