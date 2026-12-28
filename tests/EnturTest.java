// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Norway through Entur, against answers recorded from its API, trimmed to the
 * fields read. The trip answers name no stops; the geocoder's stop names are
 * invented.
 */
public final class EnturTest {
    static final long MIN = 60_000L;
    /**
     * Four trips: a walk inside the station, then the F6 at 12:50 Oslo time, live
     * at 12:54:01; the RE10 at 13:34; an F6 whose arrival is cancelled; a walk,
     * then the RE10 at 13:15.
     */
    static final String TRIPS = "{\"data\": {\"trip\": {\"tripPatterns\": [{\"legs\": [{\"mode\": \"foot\", \"aimedStartTime\": \"2026-12-04T12:53:15+01:00\", \"expectedStartTime\": \"2026-12-04T12:53:15+01:00\", \"aimedEndTime\": \"2026-12-04T12:54:01+01:00\", \"expectedEndTime\": \"2026-12-04T12:54:01+01:00\", \"fromPlace\": {\"quay\": {\"publicCode\": \"B\"}}, \"line\": null, \"fromEstimatedCall\": null, \"toEstimatedCall\": null}, {\"mode\": \"rail\", \"aimedStartTime\": \"2026-12-04T12:50:00+01:00\", \"expectedStartTime\": \"2026-12-04T12:54:01+01:00\", \"aimedEndTime\": \"2026-12-04T14:48:00+01:00\", \"expectedEndTime\": \"2026-12-04T14:48:00+01:00\", \"fromPlace\": {\"quay\": {\"publicCode\": \"1\"}}, \"line\": {\"publicCode\": \"F6\"}, \"fromEstimatedCall\": {\"cancellation\": false}, \"toEstimatedCall\": {\"cancellation\": false}}]}, {\"legs\": [{\"mode\": \"rail\", \"aimedStartTime\": \"2026-12-04T13:34:00+01:00\", \"expectedStartTime\": \"2026-12-04T13:34:00+01:00\", \"aimedEndTime\": \"2026-12-04T15:38:00+01:00\", \"expectedEndTime\": \"2026-12-04T15:38:00+01:00\", \"fromPlace\": {\"quay\": {\"publicCode\": \"11\"}}, \"line\": {\"publicCode\": \"RE10\"}, \"fromEstimatedCall\": {\"cancellation\": false}, \"toEstimatedCall\": {\"cancellation\": false}}]}, {\"legs\": [{\"mode\": \"rail\", \"aimedStartTime\": \"2026-12-04T14:02:00+01:00\", \"expectedStartTime\": \"2026-12-04T14:02:00+01:00\", \"aimedEndTime\": \"2026-12-04T15:59:00+01:00\", \"expectedEndTime\": \"2026-12-04T15:59:00+01:00\", \"fromPlace\": {\"quay\": {\"publicCode\": \"16\"}}, \"line\": {\"publicCode\": \"F6\"}, \"fromEstimatedCall\": {\"cancellation\": false}, \"toEstimatedCall\": {\"cancellation\": true}}]}, {\"legs\": [{\"mode\": \"foot\", \"aimedStartTime\": \"2026-12-04T13:14:02+01:00\", \"expectedStartTime\": \"2026-12-04T13:14:02+01:00\", \"aimedEndTime\": \"2026-12-04T13:15:00+01:00\", \"expectedEndTime\": \"2026-12-04T13:15:00+01:00\", \"fromPlace\": {\"quay\": {\"publicCode\": \"B\"}}, \"line\": null, \"fromEstimatedCall\": null, \"toEstimatedCall\": null}, {\"mode\": \"rail\", \"aimedStartTime\": \"2026-12-04T13:15:00+01:00\", \"expectedStartTime\": \"2026-12-04T13:15:00+01:00\", \"aimedEndTime\": \"2026-12-04T15:26:00+01:00\", \"expectedEndTime\": \"2026-12-04T15:26:00+01:00\", \"fromPlace\": {\"quay\": {\"publicCode\": \"3\"}}, \"line\": {\"publicCode\": \"RE10\"}, \"fromEstimatedCall\": {\"cancellation\": false}, \"toEstimatedCall\": {\"cancellation\": false}}]}]}}}";
    /** The geocoder's order puts the bus station first, as it does for a real town. */
    static final String STOPS = "{\"type\": \"FeatureCollection\", \"features\": ["
        + "{\"properties\": {\"id\": \"NSR:StopPlace:14115\", \"name\": \"Fjellby skysstasjon\", \"category\": [\"busStation\"]}},"
        + "{\"properties\": {\"id\": \"NSR:StopPlace:420\", \"name\": \"Fjellby stasjon\", \"category\": [\"railStation\"]}},"
        + "{\"properties\": {\"id\": \"NSR:Quay:7\", \"name\": \"Fjellby\"}},"
        + "{\"properties\": {\"id\": \"NSR:StopPlace:301\", \"name\": \"Fjellbø torg\", \"category\": [\"onstreetBus\"]}},"
        + "{\"properties\": {\"id\": \"NSR:StopPlace:302\", \"name\": \"Ålsvær kai\", \"category\": [\"ferryStop\"]}}]}";

    /** Answers the geocoder and the trip query; records what it's asked. */
    static final class Http implements DirectSource.Http {
        final List<String> asked = new ArrayList<>();
        final List<String> posted = new ArrayList<>();
        Object stops = STOPS, trips = TRIPS;
        public DirectSource.Answer get(String url) throws IOException {
            asked.add(url);
            if (!url.startsWith(EnturNetwork.GEOCODER + "autocomplete?")) throw DirectSourceTest.Unexpected.url(url);
            return answer(stops);
        }
        public DirectSource.Answer post(String url, String json) throws IOException {
            asked.add(url);
            posted.add(json);
            if (!url.equals(EnturNetwork.JOURNEYS)) throw DirectSourceTest.Unexpected.url(url);
            return answer(trips);
        }
        private static DirectSource.Answer answer(Object a) throws IOException {
            if (a instanceof IOException) throw (IOException) a;
            if (a instanceof Integer) return new DirectSource.Answer((Integer) a, "{}");
            return new DirectSource.Answer(200, (String) a);
        }
    }

    public static void main(String[] args) throws Exception {
        stops();
        trips();
        request();
        throughTheSource();
        credits();
        DirectSourceTest.Unexpected.none();
        System.out.println("EnturTest: ok");
    }

    /** The same name first, ignoring case and accents, else the geocoder's first; quays are not stops. */
    static void stops() {
        assert Arrays.equals(EnturNetwork.stop(STOPS, "fjellby stasjon"), new String[] {"NSR:StopPlace:420", "Fjellby stasjon"}) : "the same name, ahead of the geocoder's order";
        assert EnturNetwork.stop(STOPS, "Fjellby")[0].equals("NSR:StopPlace:14115") : "else the first";
        assert EnturNetwork.stop(STOPS, "fjellbo torg")[0].equals("NSR:StopPlace:301") : "ø typed as o";
        assert EnturNetwork.stop(STOPS, "Alsvaer kai")[0].equals("NSR:StopPlace:302") : "Å without its ring, æ as ae";
        assert EnturNetwork.stop(STOPS, "FJELLBØ TORG")[0].equals("NSR:StopPlace:301") : "in capitals";
        assert EnturNetwork.stop("{\"features\": []}", "Fjellby") == null;
        assert EnturNetwork.stop("{\"features\": [{\"properties\": {\"id\": \"NSR:Quay:7\", \"name\": \"Fjellby\"}}]}", "Fjellby") == null : "a quay isn't a stop place";
        boolean refused = false;
        try { EnturNetwork.stop("{}", "Fjellby"); } catch (IllegalArgumentException expected) { refused = true; }
        assert refused : "an answer without features is no answer";
    }

    static void trips() {
        EnturNetwork n = new EnturNetwork();
        List<Departure> all = n.connections(TRIPS, DirectSourceTest.NONE);
        assert all.size() == 3 : "the cancelled arrival left out: " + all.size();
        Departure first = all.get(0);
        assert first.line.equals("F6") && first.planned == 1796385000000L && first.prognosis == 1796385241000L : "the first leg with a line, not the walk";
        assert first.platform.equals("1") && first.delayMinutes() == 4 && first.arrival == 1796392080000L;
        assert all.get(1).line.equals("RE10") && all.get(1).planned == 1796387640000L && all.get(1).platform.equals("11");
        assert all.get(2).planned == 1796386500000L : "the walk's trip, from its train";
        assert n.connections(TRIPS, Arrays.asList("RE10")).size() == 2;

        String change = "{\"data\": {\"trip\": {\"tripPatterns\": [{\"legs\": ["
            + "{\"mode\": \"bus\", \"aimedStartTime\": \"2026-12-04T12:50:00+01:00\", \"aimedEndTime\": \"2026-12-04T13:05:00+01:00\", \"fromPlace\": {\"quay\": {\"publicCode\": \"A\"}}, \"line\": {\"publicCode\": \"31\"}},"
            + "{\"mode\": \"foot\", \"aimedStartTime\": \"2026-12-04T13:10:00+01:00\", \"line\": null},"
            + "{\"mode\": \"rail\", \"aimedStartTime\": \"2026-12-04T13:15:00+01:00\", \"fromPlace\": {\"quay\": {\"publicCode\": \"7\"}}, \"line\": {\"publicCode\": \"R11\"}, \"toEstimatedCall\": {\"cancellation\": %s}%s}]}]}}}";
        assert n.connections(String.format(change, "false", ""), Arrays.asList("31", "R11")).get(0).line.equals("31") : "the line after the change counts";
        assert n.connections(String.format(change, "false", ""), Arrays.asList("R11", "31")).isEmpty() : "in that order";
        assert n.connections(String.format(change, "true", ""), DirectSourceTest.NONE).isEmpty() : "a later leg's cancelled call";
        String boarding = String.format(change, "false", "").replace("\"toEstimatedCall\"", "\"fromEstimatedCall\": {\"cancellation\": true}, \"toEstimatedCall\"");
        assert boarding.contains("\"fromEstimatedCall\": {\"cancellation\": true}");
        assert n.connections(boarding, DirectSourceTest.NONE).isEmpty() : "the connecting train cancelled where it's boarded";
        assert n.connections(String.format(change, "false", ""), DirectSourceTest.NONE).get(0).platform.equals("A") : "the first train's platform, not the second's";
        assert n.connections(String.format(change, "false", ""), DirectSourceTest.NONE).get(0).arrival == null : "no arrival time on the last leg";
        Departure through = n.connections(String.format(change, "false", ", \"aimedEndTime\": \"2026-12-04T14:00:00+01:00\""), DirectSourceTest.NONE).get(0);
        assert through.arrival == 1796389200000L : "the arrival is the last leg's, not the first's";

        String one = "{\"legs\": [{\"aimedStartTime\": \"2026-12-04T12:50:00+01:00\", \"line\": {\"publicCode\": \"F6\"}}]}";
        String six = "{\"data\": {\"trip\": {\"tripPatterns\": [" + String.join(", ", java.util.Collections.nCopies(6, one)) + "]}}}";
        assert n.connections(six, DirectSourceTest.NONE).size() == DirectSource.SHOWN : "four kept, as for every network";

        assert n.connections("{\"data\": {\"trip\": {\"tripPatterns\": []}}}", DirectSourceTest.NONE).isEmpty() : "an unknown stop: no trips, not an error";
        String refusal = null;
        try { n.connections("{\"errors\": [{\"message\": \"Too many requests\"}]}", DirectSourceTest.NONE); }
        catch (IllegalArgumentException expected) { refusal = expected.getMessage(); }
        assert "Entur: Too many requests".equals(refusal) : refusal;
    }

    /** The trip query is a POST naming both stops and the time the walk reaches the stop; requests to Entur name the app. */
    static void request() {
        Commute c = IrailTest.commute(EnturNetwork.NAME, "Fjellby", "Oslo S");
        EnturNetwork n = new EnturNetwork();
        long now = 1796385000000L - 5 * MIN;
        String body = n.connectionsBody(c, "NSR:StopPlace:420", "NSR:StopPlace:59872", now);
        Object parsed = Json.parse(body);
        assert EnturNetwork.QUERY.equals(Json.at(parsed, "query"));
        assert "NSR:StopPlace:420".equals(Json.at(parsed, "variables", "from")) && "NSR:StopPlace:59872".equals(Json.at(parsed, "variables", "to"));
        assert "2026-12-04T11:50:00Z".equals(Json.at(parsed, "variables", "at")) : Json.at(parsed, "variables", "at");
        assert Long.valueOf(EnturNetwork.ASKED).equals(((Number) Json.at(parsed, "variables", "n")).longValue()) && EnturNetwork.ASKED == 6 : "six trips asked for";
        assert EnturNetwork.quote("a\"b\\c\n").equals("\"a\\\"b\\\\c\\u000a\"") : EnturNetwork.quote("a\"b\\c\n");
        assert new IrailNetwork().connectionsBody(c, "a", "b", now) == null : "other networks GET";

        Map<String, String> entur = DirectSource.headers(EnturNetwork.JOURNEYS), irail = DirectSource.headers(IrailNetwork.BASE + "stations/");
        assert EnturNetwork.CLIENT_NAME.equals(entur.get("ET-Client-Name")) && EnturNetwork.CLIENT_NAME.equals(DirectSource.headers(EnturNetwork.GEOCODER).get("ET-Client-Name"));
        assert !irail.containsKey("ET-Client-Name") && DirectSource.USER_AGENT.equals(irail.get("User-Agent")) && DirectSource.USER_AGENT.equals(entur.get("User-Agent"));
    }

    /** A commute on Entur through DirectSource: looked up, named with its network, its trips POSTed, and no board while they fail. */
    static void throughTheSource() {
        long now = 1796385000000L - 30 * MIN;
        Http http = new Http();
        IrailTest.Host host = new IrailTest.Host();
        DirectSource source = new DirectSource(() -> {}, http, Runnable::run);
        source.start(host);
        Commute c = IrailTest.commute(EnturNetwork.NAME, "Fjellby stasjon", "Fjellby");
        source.configure(Arrays.asList(c), now);
        assert source.report(c, true).text.equals("Work: Fjellby stasjon → Fjellby skysstasjon, found on Norway (Entur).") : source.report(c, true).text;

        source.poll(c, now);
        assert http.posted.size() == 1 && source.snapshot(c, now).departures.size() == 3 : http.asked;
        assert http.posted.get(0).contains("NSR:StopPlace:420") && http.posted.get(0).contains("NSR:StopPlace:14115");

        http.trips = 429;
        source.poll(c, now + DirectSource.LATER_MS);
        assert http.posted.size() == 2 && source.report(c, true).problem;
        int asked = http.asked.size();
        for (long t = now + DirectSource.LATER_MS + MIN; t < now + DirectSource.LATER_MS + DirectSource.BACKOFF_MS[0]; t += MIN) source.poll(c, t);
        assert http.asked.size() == asked : "no board to ask: the trips wait out the backoff";
        http.trips = TRIPS;
        source.poll(c, now + DirectSource.LATER_MS + DirectSource.BACKOFF_MS[0]);
        assert http.posted.size() == 3 && !source.report(c, true).problem : "asked again once the backoff is over";
    }

    /** The expanded bar credits Entur under its lines while an Entur commute is shown, once however many; a tab never does. */
    static void credits() {
        Map<String, Object> ferry = IrailTest.row(EnturNetwork.NAME), boat = IrailTest.row(EnturNetwork.NAME), work = IrailTest.row(Commute.SWISS);
        ferry.put("name", "Ferry");
        boat.put("name", "Boat");
        List<Commute> both = Commute.parse(Arrays.asList(work, ferry), new ArrayList<String>());
        List<Commute> swiss = both.subList(0, 1);
        List<Commute> two = Commute.parse(Arrays.asList(ferry, boat), new ArrayList<String>());
        long now = LogicTest.at(2, 7, 30);
        Map<Integer, Snapshot> data = new java.util.HashMap<>();
        for (int i = 0; i < 2; i++) data.put(i, new Snapshot(Arrays.asList(new Departure(now + (10 + 5 * i) * MIN, null, null, "", "")), now, false));
        Frame.Options list = new Frame.Options(false, false, false, false, false);

        Frame f = Frame.of(list, both, data, now, LogicTest.ZONE, true, 0);
        assert f.credits.equals(Arrays.asList("Entur")) && f.depth == 2 * Frame.LIST_PAD_DP + 2 * Frame.LINE_DP + Frame.CREDIT_DP : f.depth;
        assert Frame.of(list, two, data, now, LogicTest.ZONE, true, 0).credits.equals(Arrays.asList("Entur")) : "named once";
        Frame plain = Frame.of(list, swiss, data, now, LogicTest.ZONE, true, 0);
        assert plain.credits.isEmpty() && plain.depth == 2 * Frame.LIST_PAD_DP + Frame.LINE_DP : "Swiss data asks for no credit";

        Frame tab = Frame.of(new Frame.Options(false, false, true, false, true), two, data, now, LogicTest.ZONE, true, 0);
        assert tab.mode == Frame.Mode.COLLAPSED && tab.credits.isEmpty() && tab.depth == 0 : "no room in a tab";
        assert Frame.HIDDEN.credits.isEmpty() && Frame.HIDDEN.depth == 0;

        // The rotating line credits Entur only while it shows the ferry.
        Frame.Options rotating = new Frame.Options(true, false, false, false, false);
        int credited = 0;
        for (long t = now; t < now + 24_000L; t += 1_000L) {
            Frame r = Frame.of(rotating, both, data, t, LogicTest.ZONE, true, 0);
            boolean entur = r.lines.get(0).commute.network.equals(EnturNetwork.NAME);
            assert r.credits.isEmpty() != entur && r.depth == Frame.ROTATING_DP + (entur ? Frame.CREDIT_DP : 0) : t;
            if (entur) credited++;
        }
        assert credited > 0 && credited < 24 : "both commutes took turns: " + credited;
    }
}
