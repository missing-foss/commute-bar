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
    /** When the source answered, epoch milliseconds. */
    final long receivedAt;
    final boolean stale;

    Snapshot(List<Departure> departures, long receivedAt, boolean stale) {
        List<Departure> sorted = new ArrayList<>(departures);
        Collections.sort(sorted, (a, b) -> Long.compare(a.expected(), b.expected()));
        this.departures = Collections.unmodifiableList(sorted);
        this.receivedAt = receivedAt;
        this.stale = stale;
    }
}
