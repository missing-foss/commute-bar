// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Belgian rail through iRail. iRail has no station search, so its whole station
 * list (about 700 stations, 120 KB) is fetched once a day and a typed name is
 * matched here: the same name first, ignoring case and accents, else the first
 * station whose name starts with it. Departures come from /connections, in
 * Unix seconds with delays in seconds. A cancelled connection is kept
 * apart: nobody can catch it. iRail has no departure board that says where a train
 * calls, so there's no fallback while /connections fails.
 */
final class IrailNetwork implements Network {
    static final String NAME = "Belgian rail (iRail)";
    static final String BASE = "https://api.irail.be/v1/";
    static final TimeZone BELGIAN = TimeZone.getTimeZone("Europe/Brussels");
    static final long STATIONS_FOR_MS = 24 * 60 * 60_000L;
    /** iRail returns at most about seven, however many are asked for. */
    static final int ASKED = 6;

    private String stations;
    private long stationsAt;

    public String name() { return NAME; }

    public String[] lookUp(DirectSource.Http http, String text, long now) throws IOException {
        String list;
        synchronized (this) {
            list = stations != null && now - stationsAt < STATIONS_FOR_MS ? stations : null;
        }
        if (list == null) {
            DirectSource.Answer a = http.get(BASE + "stations/?format=json&lang=en");
            if (a.code != 200) throw new Network.Failed(a.code);
            list = a.body;
            // Kept only once it reads as a station list: a 200 that isn't one, such as a
            // maintenance page, throws here, so the lookup is tried again after its backoff.
            station(list, "");
            synchronized (this) {
                stations = list;
                stationsAt = now;
            }
        }
        return station(list, text);
    }

    /** {id, name} of the station a typed name stands for in a /stations answer, or null for none. */
    static String[] station(String body, String text) {
        Object list = Json.at(Json.parse(body), "station");
        if (!(list instanceof List)) throw new IllegalArgumentException("no stations in the answer");
        String wanted = plain(text);
        String[] starts = null;
        for (Object item : (List<?>) list) {
            Object id = Json.at(item, "id"), name = Json.at(item, "name"), standard = Json.at(item, "standardname");
            if (!(id instanceof String) || !(name instanceof String)) continue;
            String a = plain((String) name), b = standard instanceof String ? plain((String) standard) : a;
            if (a.equals(wanted) || b.equals(wanted)) return new String[] {(String) id, (String) name};
            if (starts == null && !wanted.isEmpty() && (a.startsWith(wanted) || b.startsWith(wanted))) starts = new String[] {(String) id, (String) name};
        }
        return starts;
    }

    /**
     * Lower case, without accents, so "Liege" finds "Liège" and "Tromso" finds
     * "Tromsø". Letters with no accent to strip, such as ø and æ, are spelled
     * as a keyboard without them would type them.
     */
    static String plain(String s) {
        String folded = Normalizer.normalize(s.trim(), Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        return folded.replace("ø", "o").replace("æ", "ae").replace("œ", "oe").replace("ß", "ss").replace("ł", "l").replace("đ", "d");
    }

    public String connectionsUrl(Commute c, String from, String to, long now) {
        Calendar at = Calendar.getInstance(BELGIAN);
        at.setTimeInMillis(now + c.walk * 60_000L);
        return BASE + "connections/?from=" + DirectSource.enc(from) + "&to=" + DirectSource.enc(to)
            + String.format(Locale.ROOT, "&date=%02d%02d%02d&time=%02d%02d", at.get(Calendar.DAY_OF_MONTH), at.get(Calendar.MONTH) + 1,
                at.get(Calendar.YEAR) % 100, at.get(Calendar.HOUR_OF_DAY), at.get(Calendar.MINUTE))
            + "&timesel=departure&results=" + ASKED + "&format=json&lang=en";
    }

    /**
     * /connections: {connection: [{departure, vias?, arrival}]}. The first vehicle
     * is the departure's, then each change's. Every number is a string.
     */
    public List<Departure> connections(String body, List<String> lines) { return read(body, lines, false); }

    @Override
    public List<Departure> cancelled(String body, List<String> lines) { return read(body, lines, true); }

    /** The connections that run, or the cancelled ones. */
    private static List<Departure> read(String body, List<String> lines, boolean cancelled) {
        Object list = Json.at(Json.parse(body), "connection");
        if (!(list instanceof List)) throw new IllegalArgumentException("no connections in the answer");
        List<Departure> out = new ArrayList<>();
        for (Object item : (List<?>) list) {
            Object from = Json.at(item, "departure"), to = Json.at(item, "arrival");
            if (cancelled != ("1".equals(Json.at(from, "canceled")) || "1".equals(Json.at(to, "canceled")))) continue;
            Long planned = seconds(Json.at(from, "time"));
            if (planned == null) continue;
            List<String> vehicles = new ArrayList<>();
            String first = vehicle(from);
            if (!first.isEmpty()) vehicles.add(first);
            Object vias = Json.at(item, "vias", "via");
            if (vias instanceof List) for (Object via : (List<?>) vias) {
                String v = vehicle(Json.at(via, "departure"));
                if (v.isEmpty()) v = vehicle(via);
                if (!v.isEmpty()) vehicles.add(v);
            }
            if (!DirectSource.uses(vehicles, lines)) continue;
            Long arrival = seconds(Json.at(to, "time"));
            Object platform = Json.at(from, "platform");
            out.add(new Departure(planned, late(planned, Json.at(from, "delay")), null,
                platform instanceof String ? (String) platform : "", first,
                arrival, arrival == null ? null : late(arrival, Json.at(to, "delay"))));
            if (out.size() == DirectSource.SHOWN) break;
        }
        return out;
    }

    /** A vehicle's short name, such as "IC 2831", or empty for none. */
    private static String vehicle(Object stop) {
        Object name = Json.at(stop, "vehicleinfo", "shortname");
        return name instanceof String ? ((String) name).trim() : "";
    }

    /** Unix seconds as a string, as epoch milliseconds. */
    static Long seconds(Object value) {
        if (!(value instanceof String)) return null;
        try { return Long.parseLong((String) value) * 1000L; }
        catch (NumberFormatException notANumber) { return null; }
    }

    /** The time plus a delay in seconds, or null when the delay is missing. */
    private static Long late(long planned, Object delay) {
        Long d = seconds(delay);
        return d == null ? null : planned + d;
    }

    public String boardUrl(String from) { return null; }

    public List<Departure> board(String body, String to, List<String> lines) {
        throw new UnsupportedOperationException("iRail has no board here");
    }
}
