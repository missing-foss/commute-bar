// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What a source last said about one commute: its departures, in time order,
 * when it said so, and whether that is now out of date. The source decides
 * staleness, since the rules differ per source.
 */
final class Snapshot {
    final List<Departure> departures;
    /** The departures the source marks as cancelled, in time order. Empty from a source that marks none. */
    final List<Departure> cancelled;
    /** When the source answered, epoch milliseconds. */
    final long receivedAt;
    final boolean stale;

    Snapshot(List<Departure> departures, long receivedAt, boolean stale) {
        this(departures, Collections.<Departure>emptyList(), receivedAt, stale);
    }

    Snapshot(List<Departure> departures, List<Departure> cancelled, long receivedAt, boolean stale) {
        this.departures = sorted(departures);
        this.cancelled = sorted(cancelled);
        this.receivedAt = receivedAt;
        this.stale = stale;
    }

    private static List<Departure> sorted(List<Departure> departures) {
        List<Departure> sorted = new ArrayList<>(departures);
        Collections.sort(sorted, (a, b) -> Long.compare(a.expected(), b.expected()));
        return Collections.unmodifiableList(sorted);
    }
}
