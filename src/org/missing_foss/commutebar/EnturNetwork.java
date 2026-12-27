// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Norway through Entur. Stations come from its geocoder (stop places only), and
 * departures from its journey planner's GraphQL trip query, which takes POST
 * only. Every request names the app in ET-Client-Name, as Entur asks. A trip may
 * begin with a walk inside the station; the departure shown is its first leg
 * with a line. A trip with a cancelled call is kept apart: nobody can make it.
 * Entur has no board in this plugin, so there's no fallback while trips fail.
 */
final class EnturNetwork implements Network {
    static final String NAME = "Norway (Entur)";
    static final String GEOCODER = "https://api.entur.io/geocoder/v1/";
    static final String JOURNEYS = "https://api.entur.io/journey-planner/v3/graphql";
    static final String CLIENT_NAME = "missing-foss-commutebar";
    /** Trips asked for: the bar shows four, and a Lines filter leaves out some. */
    static final int ASKED = 6;
    static final String QUERY = "query($from: String!, $to: String!, $at: DateTime!, $n: Int!) "
        + "{ trip(from: {place: $from}, to: {place: $to}, dateTime: $at, numTripPatterns: $n) "
        + "{ tripPatterns { legs { mode aimedStartTime expectedStartTime aimedEndTime expectedEndTime "
        + "fromPlace { quay { publicCode } } line { publicCode } "
        + "fromEstimatedCall { cancellation } toEstimatedCall { cancellation } } } } }";

    public String name() { return NAME; }

    public String[] lookUp(DirectSource.Http http, String text, long now) throws IOException {
        DirectSource.Answer a = http.get(GEOCODER + "autocomplete?text=" + DirectSource.enc(text) + "&layers=venue&size=10&lang=en");
        if (a.code != 200) throw new Network.Failed(a.code);
        return stop(a.body, text);
    }

    /**
     * {id, name} of the stop a typed name stands for in a geocoder answer, or
     * null for none: the same name first, ignoring case and accents, else the
     * geocoder's first. "Lillehammer" ranks the bus station first, so a typed
     * "Lillehammer stasjon" must win over the order.
     */
    static String[] stop(String body, String text) {
        Object list = Json.at(Json.parse(body), "features");
        if (!(list instanceof List)) throw new IllegalArgumentException("no stops in the answer");
        String wanted = IrailNetwork.plain(text);
        String[] first = null;
        for (Object item : (List<?>) list) {
            Object id = Json.at(item, "properties", "id"), name = Json.at(item, "properties", "name");
            if (!(id instanceof String) || !(name instanceof String) || !((String) id).startsWith("NSR:StopPlace:")) continue;
            if (IrailNetwork.plain((String) name).equals(wanted)) return new String[] {(String) id, (String) name};
            if (first == null) first = new String[] {(String) id, (String) name};
        }
        return first;
    }

    public String connectionsUrl(Commute c, String from, String to, long now) { return JOURNEYS; }

    @Override
    public String connectionsBody(Commute c, String from, String to, long now) {
        Calendar at = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        at.setTimeInMillis(now + c.walk * 60_000L);
        String time = String.format(Locale.ROOT, "%04d-%02d-%02dT%02d:%02d:%02dZ", at.get(Calendar.YEAR), at.get(Calendar.MONTH) + 1,
            at.get(Calendar.DAY_OF_MONTH), at.get(Calendar.HOUR_OF_DAY), at.get(Calendar.MINUTE), at.get(Calendar.SECOND));
        return "{\"query\": " + quote(QUERY) + ", \"variables\": {\"from\": " + quote(from) + ", \"to\": " + quote(to)
            + ", \"at\": " + quote(time) + ", \"n\": " + ASKED + "}}";
    }

    /** A JSON string. */
    static String quote(String s) {
        StringBuilder out = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            if (ch == '"' || ch == '\\') out.append('\\').append(ch);
            else if (ch < 0x20) out.append(String.format(Locale.ROOT, "\\u%04x", (int) ch));
            else out.append(ch);
        }
        return out.append('"').toString();
    }

    /**
     * The trip query's answer: {data: {trip: {tripPatterns: [{legs: [...]}]}}}.
     * GraphQL reports a refused query as {errors: [...]} with a 200.
     */
    public List<Departure> connections(String body, List<String> lines) { return read(body, lines, false); }

    @Override
    public List<Departure> cancelled(String body, List<String> lines) { return read(body, lines, true); }

    /** The trips that run, or the cancelled ones. */
    private static List<Departure> read(String body, List<String> lines, boolean wanted) {
        Object root = Json.parse(body);
        Object patterns = Json.at(root, "data", "trip", "tripPatterns");
        if (!(patterns instanceof List)) {
            Object message = Json.at(root, "errors", 0, "message");
            throw new IllegalArgumentException(message instanceof String ? "Entur: " + message : "no trips in the answer");
        }
        List<Departure> out = new ArrayList<>();
        for (Object pattern : (List<?>) patterns) {
            Object legs = Json.at(pattern, "legs");
            if (!(legs instanceof List) || ((List<?>) legs).isEmpty()) continue;
            Object first = null;
            boolean cancelled = false;
            List<String> vehicles = new ArrayList<>();
            for (Object leg : (List<?>) legs) {
                Object line = Json.at(leg, "line", "publicCode");
                if (!(line instanceof String)) continue;
                if (first == null) first = leg;
                vehicles.add(((String) line).trim());
                if (Boolean.TRUE.equals(Json.at(leg, "fromEstimatedCall", "cancellation"))
                    || Boolean.TRUE.equals(Json.at(leg, "toEstimatedCall", "cancellation"))) cancelled = true;
            }
            if (first == null || cancelled != wanted || !DirectSource.uses(vehicles, lines)) continue;
            Long planned = IsoTime.parse(Json.at(first, "aimedStartTime"));
            if (planned == null) continue;
            Object last = ((List<?>) legs).get(((List<?>) legs).size() - 1);
            Object platform = Json.at(first, "fromPlace", "quay", "publicCode");
            out.add(new Departure(planned, IsoTime.parse(Json.at(first, "expectedStartTime")), null,
                platform instanceof String ? (String) platform : "", vehicles.get(0),
                IsoTime.parse(Json.at(last, "aimedEndTime")), IsoTime.parse(Json.at(last, "expectedEndTime"))));
            if (out.size() == DirectSource.SHOWN) break;
        }
        return out;
    }

    public String boardUrl(String from) { return null; }

    public List<Departure> board(String body, String to, List<String> lines) {
        throw new UnsupportedOperationException("Entur has no board here");
    }
}
