// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.io.IOException;
import java.util.List;

/**
 * A network a direct commute asks for its stations and departures. Each answers
 * in its own shape; each gives back the same station pair and Departure list.
 */
interface Network {
    /** The option that names it in the settings, such as "Swiss open transport". */
    String name();

    /**
     * The station a typed name stands for, as {id, name}, or null when the
     * network answered that there's none. Throws when no answer came: an
     * IOException for the link, a {@link Failed} for an HTTP error.
     */
    String[] lookUp(DirectSource.Http http, String text, long now) throws IOException;

    /** The request for departures from the time the walk reaches the stop. */
    String connectionsUrl(Commute c, String from, String to, long now);

    /** The body to POST to {@link #connectionsUrl}, or null for a GET, as for most networks. */
    default String connectionsBody(Commute c, String from, String to, long now) { return null; }

    /** The departures in a connections answer, on the wanted lines. At most four. */
    List<Departure> connections(String body, List<String> lines);

    /**
     * The departures the same answer marks as cancelled, on the wanted lines, which {@link #connections}
     * leaves out. Empty for a network whose answers don't mark them.
     */
    default List<Departure> cancelled(String body, List<String> lines) { return java.util.Collections.emptyList(); }

    /** The departure board to ask while connections fail, or null for a network without one. */
    String boardUrl(String from);

    /** The board's departures that reach the to stop, on the wanted lines. At most four. */
    List<Departure> board(String body, String to, List<String> lines);

    /** An HTTP answer other than 200, which says nothing about the station. */
    final class Failed extends IOException {
        final int code;
        Failed(int code) {
            super("HTTP " + code);
            this.code = code;
        }
    }
}
