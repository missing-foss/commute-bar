// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import me.jxl.kiosk.plugins.PluginHost;

/** The direct source against canned answers in the API's own shape, on a clock the test moves. */
public final class DirectSourceTest {
    static final long MIN = 60_000L;
    static final String BERN = "Bern", ZURICH = "Zürich HB";
    static final String BERN_ID = "8507000", ZURICH_ID = "8503000";

    /**
     * What a fake was asked and shouldn't have been. A task catches whatever is thrown in it, so
     * throwing alone would pass for a failed request: each test that uses a fake ends with none().
     */
    static final class Unexpected {
        private static final List<String> SEEN = new ArrayList<>();
        static IOException url(String url) { SEEN.add(url); return new IOException("unexpected " + url); }
        static void none() { assert SEEN.isEmpty() : "unexpected " + SEEN; }
    }

    /** Answers by path; records every URL asked. */
    static final class Http implements DirectSource.Http {
        final List<String> asked = new ArrayList<>();
        final Map<String, Object> answers = new HashMap<>();
        public DirectSource.Answer get(String url) throws IOException {
            asked.add(url);
            String path = url.substring(DirectSource.BASE.length(), url.indexOf('?'));
            Object a = answers.get(path);
            if (a == null && path.equals("locations")) return new DirectSource.Answer(200, url.contains("Bern") ? one(BERN_ID, BERN) : one(ZURICH_ID, ZURICH));
            if (a instanceof IOException) throw (IOException) a;
            if (a instanceof RuntimeException) throw (RuntimeException) a;
            if (a instanceof Error) throw (Error) a;
            if (a instanceof Integer) return new DirectSource.Answer((Integer) a, "{}");
            if (a == null) throw Unexpected.url(url);
            return new DirectSource.Answer(200, (String) a);
        }
        int count(String path) {
            int n = 0;
            for (String u : asked) if (u.startsWith(DirectSource.BASE + path + "?")) n++;
            return n;
        }
    }

    static final class Host implements PluginHost {
        final List<String> logs = new ArrayList<>();
        public void showWindow(String title, String message, String buttonLabel) {}
        public void hideWindow() {}
        public void log(String message) { logs.add(message); }
    }

    /** Lines: the filter over sections, the first vehicle after a walk, and two commutes on one route. */
    static void lines(long now) throws Exception {
        List<String> ic1 = Arrays.asList("IC1");
        assert DirectSource.uses(Arrays.asList("IC 1"), ic1) && DirectSource.uses(Arrays.asList("S 2", "IC 1", "S 11"), ic1);
        assert DirectSource.uses(Arrays.asList("IC 1"), Arrays.asList("1")) : "the number alone";
        assert !DirectSource.uses(Arrays.asList("IC 15"), Arrays.asList("1")) && !DirectSource.uses(Arrays.asList("IC 1"), Arrays.asList("IC"));
        assert DirectSource.uses(Arrays.asList("B 15", "S 3", "T 25"), Arrays.asList("15", "25")) : "something between them";
        assert !DirectSource.uses(Arrays.asList("T 25", "B 15"), Arrays.asList("15", "25")) : "in that order";
        assert !DirectSource.uses(Arrays.asList("B 15"), Arrays.asList("15", "25")) && !DirectSource.uses(new ArrayList<String>(), ic1);
        assert DirectSource.uses(new ArrayList<String>(), NONE);

        Map<String, Object> row = lineRow(" ic 1 ,, s3 ");
        Commute c = Commute.parse(Arrays.asList(row), new ArrayList<String>()).get(0);
        assert c.lines.equals(Arrays.asList("IC1", "S3")) && c.linesText.equals("ic 1 ,, s3") : c.lines;
        row.put("source", Commute.HOME_ASSISTANT);
        assert Commute.parse(Arrays.asList(row), new ArrayList<String>()).get(0).lines.isEmpty() : "Home Assistant ignores a hidden value";

        // The first vehicle after a walk: its time, platform, delay and line, on the bar and for the hint.
        String walking = section(null, null, now, "", 0) + "," + section("B", "15", now + 5 * MIN, "C", 2) + "," + section(null, null, now + 20 * MIN, "", 0) + "," + section("T", "25", now + 25 * MIN, "D", 0);
        String other = section("IC", "1", now + 8 * MIN, "7", 0);
        Departure d = DirectSource.connections(journeys(walking), NONE).get(0);
        assert d.planned == now + 5 * MIN && d.expected() == now + 7 * MIN && d.delayMinutes() == 2 && d.platform.equals("C") && d.line.equals("B 15") : d.line;

        // Kept in the API's order, at most four, whatever is filtered out.
        List<Departure> kept = DirectSource.connections(journeys(other, walking, other, walking, walking, walking, walking, other), Arrays.asList("15", "25"));
        assert kept.size() == 4 && kept.get(0).line.equals("B 15") : kept.size();
        assert DirectSource.connections(journeys(other), Arrays.asList("15")).isEmpty();
        assert DirectSource.connections(connections(now), Arrays.asList("15")).isEmpty() : "no sections, no line to match";

        // The URL: more journeys with a filter, and the fields the sections need.
        String filtered = URLDecoder.decode(DirectSource.connectionsUrl(lined("15"), BERN_ID, ZURICH_ID, now), "UTF-8");
        assert filtered.contains("&limit=16&") : filtered;
        // The fake answers in full, so only this catches a field the live answer would then lack.
        for (String field : new String[] {"journey/category", "journey/number", "departure/departure", "departure/delay", "departure/platform",
                "departure/prognosis/departure", "departure/prognosis/platform"}) {
            assert filtered.contains("fields[]=connections/sections/" + field + "&") || filtered.endsWith("fields[]=connections/sections/" + field) : field;
        }
        assert URLDecoder.decode(DirectSource.connectionsUrl(lined(""), BERN_ID, ZURICH_ID, now), "UTF-8").contains("&limit=4&");

        // Two commutes on one route keep their own answers, each at one request.
        Http http = new Http();
        DirectSource.Http answers = url -> {
            if (!url.contains("connections?")) return http.get(url);
            http.asked.add(url);
            return new DirectSource.Answer(200, url.contains("limit=16") ? journeys(walking, other) : journeys(other));
        };
        Host host = new Host();
        DirectSource source = new DirectSource(() -> {}, answers, Runnable::run);
        source.start(host);
        Commute all = lined(""), fifteen = lined("15"), typo = lined("99");
        source.configure(Arrays.asList(all, fifteen, typo), now);
        source.poll(all, now);
        source.poll(fifteen, now);
        source.poll(typo, now);
        assert http.count("connections") == 3 : http.asked;
        assert source.snapshot(all, now).departures.get(0).line.equals("IC 1");
        assert source.snapshot(fifteen, now).departures.size() == 1 && source.snapshot(fifteen, now).departures.get(0).line.equals("B 15");

        // The status names the filter, and says so if it found nothing, rather than an unexplained empty bar.
        assert source.report(fifteen, true).text.equals("Gym: Bern \u2192 Zürich HB, lines 15, found on Swiss open transport.") && !source.report(fifteen, true).problem : source.report(fifteen, true).text;
        assert source.report(typo, true).text.equals("Gym: Bern \u2192 Zürich HB, lines 99, found on Swiss open transport. No journey found on lines 99.") && source.report(typo, true).problem : source.report(typo, true).text;
        assert source.report(all, true).text.equals("Gym: Bern \u2192 Zürich HB, found on Swiss open transport.");

        // The fallback board filters too: one vehicle, so one line.
        String board = "{\"stationboard\":[" + boardEntry("B", "15", now + 5 * MIN) + "]}";
        assert DirectSource.board(board, ZURICH_ID, Arrays.asList("15")).size() == 1 && DirectSource.board(board, ZURICH_ID, NONE).size() == 1;
        assert DirectSource.board(board, ZURICH_ID, Arrays.asList("25")).isEmpty();

        // And through a poll: with /connections failing, a filtered commute's bar shows its own line, not every train at the stop.
        String both = "{\"stationboard\":[" + boardEntry("B", "15", now + 5 * MIN) + "," + boardEntry("IC", "1", now + 6 * MIN) + "]}";
        Http failing = new Http();
        failing.answers.put("connections", 500);
        failing.answers.put("stationboard", both);
        DirectSource fallback = new DirectSource(() -> {}, failing, Runnable::run);
        fallback.start(host);
        Commute only1 = lined("1");
        fallback.configure(Arrays.asList(only1), now);
        fallback.poll(only1, now);
        fallback.poll(only1, now + MIN);
        assert failing.count("stationboard") == 1;
        List<Departure> shown = fallback.snapshot(only1, now + MIN).departures;
        assert shown.size() == 1 && shown.get(0).line.equals("IC 1") : shown.size();
    }

    static String boardEntry(String category, String number, long at) {
        return "{\"stop\":{\"departure\":\"" + iso(at) + "\"},\"category\":\"" + category + "\",\"number\":\"" + number + "\",\"passList\":[{\"station\":{\"id\":\"" + ZURICH_ID + "\"}}]}";
    }

    static Commute lined(String lines) {
        return Commute.parse(Arrays.asList(lineRow(lines)), new ArrayList<String>()).get(0);
    }

    static Map<String, Object> lineRow(String lines) {
        Map<String, Object> row = LogicTest.row("Gym", "Mon–Fri", "07:00-08:00", 5, 2, 15);
        row.put("source", Commute.SWISS);
        row.put("from", BERN);
        row.put("to", ZURICH);
        row.put("lines", lines);
        return row;
    }

    static String one(String id, String name) {
        return "{\"stations\":[{\"id\":\"" + id + "\",\"name\":\"" + name + "\"},{\"id\":\"1\",\"name\":\"Not this one\"}]}";
    }

    static String iso(long at) {
        Calendar c = Calendar.getInstance(DirectSource.SWISS);
        c.setTimeInMillis(at);
        int offset = c.getTimeZone().getOffset(at) / 60_000;
        return String.format(java.util.Locale.ROOT, "%04d-%02d-%02dT%02d:%02d:00+%02d%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
            c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), offset / 60, offset % 60);
    }

    static final List<String> NONE = java.util.Collections.emptyList();

    /** Arrival: the matching journey's, live or planned and marked so, and where it can't be had. */
    static void arrivals(long now) throws Exception {
        java.util.TimeZone zone = DirectSource.SWISS;
        Map<String, Object> row = lineRow("15");
        row.put("arrival", true);
        Commute c = Commute.parse(Arrays.asList(row), new ArrayList<String>()).get(0);
        assert c.showArrival && !lined("15").showArrival : "off by default";
        row.put("source", Commute.HOME_ASSISTANT);
        assert !Commute.parse(Arrays.asList(row), new ArrayList<String>()).get(0).showArrival : "Home Assistant ignores a hidden value";

        long leave = now + 10 * MIN, planned = now + 60 * MIN, live = now + 63 * MIN;
        String other = "{\"sections\":[" + section("IC", "1", leave - 5 * MIN, "7", 0) + "],\"to\":{\"arrival\":\"" + iso(now + 20 * MIN) + "\",\"prognosis\":{\"arrival\":null}}}";
        String estimated = "{\"sections\":[" + section("B", "15", leave, "C", 0) + "],\"to\":{\"arrival\":\"" + iso(planned) + "\",\"prognosis\":{\"arrival\":\"" + iso(live) + "\"}}}";
        String plan = "{\"sections\":[" + section("B", "15", leave + MIN, "C", 0) + "],\"to\":{\"arrival\":\"" + iso(planned + MIN) + "\",\"prognosis\":{\"arrival\":null}}}";
        String none = "{\"sections\":[" + section("B", "15", leave + 2 * MIN, "C", 0) + "]}";
        List<Departure> d = DirectSource.connections("{\"connections\":[" + other + "," + estimated + "," + plan + "," + none + "]}", c.lines);
        assert d.size() == 3 && d.get(0).arrival == planned && d.get(0).arrivalPrognosis == live : "the matching journey, not the first";
        assert d.get(1).arrival == planned + MIN && d.get(1).arrivalPrognosis == null && d.get(2).arrival == null;

        assert Line.of(c, new Snapshot(d.subList(0, 1), now, false), now, zone).arrival.equals("arrives ~" + Line.clock(live, zone)) : "a live estimate is marked";
        assert Line.of(c, new Snapshot(d.subList(1, 2), now, false), now, zone).arrival.equals("arrives " + Line.clock(planned + MIN, zone)) : "a planned time isn't";
        assert Line.of(c, new Snapshot(d.subList(2, 3), now, false), now, zone).arrival.isEmpty();
        assert Line.of(lined("15"), new Snapshot(d.subList(0, 1), now, false), now, zone).arrival.isEmpty() : "off";

        // The arrival is the shown departure's, not the one after it, and moves on with it once the first is out of reach.
        Departure gone = new Departure(now + 2 * MIN, null, null, "", "", planned - 9 * MIN, null);
        Departure next = new Departure(leave, null, null, "", "", planned, null);
        Departure after = new Departure(leave + 15 * MIN, null, null, "", "", planned + 15 * MIN, null);
        assert Line.of(c, new Snapshot(Arrays.asList(next, after), now, false), now, zone).arrival.equals("arrives " + Line.clock(planned, zone)) : "not the next journey's";
        assert Line.of(c, new Snapshot(Arrays.asList(gone, next, after), now, false), now, zone).arrival.equals("arrives " + Line.clock(planned, zone)) : "not the unreachable one's";

        String url = URLDecoder.decode(DirectSource.connectionsUrl(c, BERN_ID, ZURICH_ID, now), "UTF-8");
        assert url.contains("fields[]=connections/to/arrival&") && url.contains("fields[]=connections/to/prognosis/arrival&") : url;

        // In another language, the time and the mark stay.
        java.util.Locale before = java.util.Locale.getDefault();
        java.util.Locale.setDefault(java.util.Locale.GERMAN);
        try {
            assert Line.of(c, new Snapshot(d.subList(0, 1), now, false), now, zone).arrival.equals("Ankunft ~" + Line.clock(live, zone));
            assert Line.of(c, new Snapshot(d.subList(1, 2), now, false), now, zone).arrival.equals("Ankunft " + Line.clock(planned + MIN, zone));
        } finally {
            java.util.Locale.setDefault(before);
        }

        // "then" goes first, then the arrival, then the platform.
        Words en = Words.of(java.util.Locale.ENGLISH), de = Words.of(java.util.Locale.GERMAN), fr = Words.of(java.util.Locale.FRENCH), it = Words.of(java.util.Locale.ITALIAN);
        assert Frame.thenFits(560, false, en) && !Frame.thenFits(559, false, en) && Frame.thenFits(680, true, en) && !Frame.thenFits(679, true, en);
        assert Frame.arrivalFits(570, en) && !Frame.arrivalFits(569, en) && Frame.platformFits(440, en) && !Frame.platformFits(439, en);
        assert Frame.PLATFORM_DP < Frame.ARRIVAL_DP && Frame.ARRIVAL_DP < Frame.THEN_WITH_ARRIVAL_DP;
        // Longer languages lose each a little sooner.
        assert !Frame.platformFits(480, de) && !Frame.platformFits(480, fr) && Frame.platformFits(500, de) && Frame.platformFits(460, it) && !Frame.platformFits(459, it);
        assert !Frame.arrivalFits(629, fr) && Frame.arrivalFits(630, fr) && !Frame.thenFits(739, true, de) && Frame.thenFits(740, true, de) && !Frame.thenFits(619, false, fr);
    }

    /** A section of a journey: a walk when category is null. */
    static String section(String category, String number, long at, String platform, int delay) {
        if (category == null) return "{\"journey\":null,\"walk\":{\"duration\":300},\"departure\":{\"departure\":\"" + iso(at) + "\",\"delay\":null,\"platform\":null,\"prognosis\":{\"platform\":null,\"departure\":null}}}";
        return "{\"journey\":{\"category\":\"" + category + "\",\"number\":\"" + number + "\"},\"walk\":null,\"departure\":{\"departure\":\"" + iso(at) + "\",\"delay\":" + delay
            + ",\"platform\":\"" + platform + "\",\"prognosis\":{\"platform\":null,\"departure\":\"" + iso(at + delay * MIN) + "\"}}}";
    }

    /** /connections with sections, as sections[] of each journey: the shape of the live answer for Bern to Zürich HB and for a route with walks. */
    static String journeys(String... sections) {
        StringBuilder out = new StringBuilder("{\"connections\":[");
        for (int i = 0; i < sections.length; i++) out.append(i == 0 ? "" : ",").append("{\"sections\":[").append(sections[i]).append("]}");
        return out.append("]}").toString();
    }

    /** A /connections answer, trimmed by fields[] as the real one is. */
    /** As Android 7.0 throws it, measured on API 24. */
    static javax.net.ssl.SSLHandshakeException untrusted() {
        javax.net.ssl.SSLHandshakeException e = new javax.net.ssl.SSLHandshakeException("Trust anchor for certification path not found.");
        e.initCause(new java.security.cert.CertificateException(new java.security.cert.CertPathValidatorException("Trust anchor for certification path not found.")));
        return e;
    }

    static String connections(long... departures) {
        StringBuilder out = new StringBuilder("{\"connections\":[");
        for (int i = 0; i < departures.length; i++) {
            if (i > 0) out.append(',');
            out.append("{\"from\":{\"departure\":\"").append(iso(departures[i])).append("\",\"delay\":").append(i == 1 ? "3" : "0")
               .append(",\"platform\":\"9\",\"prognosis\":{\"departure\":").append(i == 1 ? "\"" + iso(departures[i] + 3 * MIN) + "\"" : "null")
               .append(",\"platform\":").append(i == 0 ? "\"9A\"" : "null").append("}},\"products\":[\"IC 8\"]}");
        }
        return out.append("]}").toString();
    }

    static Commute commute(int walk) {
        Map<String, Object> row = LogicTest.row("Work", "Every day", "06:00-09:00", walk, 2, 15);
        row.put("source", Commute.SWISS);
        row.put("from", BERN);
        row.put("to", ZURICH);
        row.put("haConnection", "sensor.left_over");
        return Commute.parse(Arrays.asList(row), new ArrayList<String>()).get(0);
    }

    public static void main(String[] args) throws Exception {
        json();
        parsing();
        urls();
        polling();
        failures();
        lookups();
        lines(LogicTest.at(2, 7, 0));
        arrivals(LogicTest.at(2, 7, 0));
        limit();
        timeLimit();
        errors(LogicTest.at(2, 7, 0));
        Unexpected.none();
        System.out.println("DirectSourceTest: ok");
    }

    static void json() {
        Object v = Json.parse(" {\"a\": [1, -2.5, 3e2, true, false, null], \"b\": {\"c\": \"x\\\"\\\\\\/\\n\\u00fc\"}, \"d\": []} ");
        assert Json.at(v, "a", 0).equals(1L) && Json.at(v, "a", 1).equals(-2.5) && Json.at(v, "a", 2).equals(300.0);
        assert Json.at(v, "a", 3) == Boolean.TRUE && Json.at(v, "a", 4) == Boolean.FALSE && Json.at(v, "a", 5) == null;
        assert Json.at(v, "b", "c").equals("x\"\\/\nü") : Json.at(v, "b", "c");
        assert ((List<?>) Json.at(v, "d")).isEmpty() && Json.at(v, "a", 9) == null && Json.at(v, "b", 0) == null && Json.at(v, "zz", "c") == null;
        for (String bad : new String[] {"", "{", "{\"a\":}", "[1,]", "{\"a\":1}x", "nul", "\"open", "{a:1}", "1.2.3"}) {
            try {
                Json.parse(bad);
                assert false : bad + " parsed";
            } catch (IllegalArgumentException expected) {}
        }
    }

    static void parsing() {
        long at = LogicTest.at(2, 7, 40);
        List<Departure> c = DirectSource.connections(connections(at, at + 15 * MIN), NONE);
        assert c.size() == 2;
        assert c.get(0).planned == at && c.get(0).prognosis == null && c.get(0).delay == 0;
        assert c.get(0).platform.equals("9A") : "the prognosis platform wins";
        assert c.get(1).platform.equals("9") && c.get(0).line.equals("IC 8");
        assert c.get(1).prognosis == at + 18 * MIN && c.get(1).delay == 3 && c.get(1).expected() == at + 18 * MIN;
        try { DirectSource.connections("{\"errors\":[]}", NONE); assert false; } catch (IllegalArgumentException expected) {}

        String board = "{\"stationboard\":["
            + "{\"stop\":{\"departure\":\"" + iso(at) + "\",\"delay\":0,\"platform\":\"8\",\"prognosis\":{\"departure\":null}},\"category\":\"IR\",\"number\":\"15\",\"passList\":[{\"station\":{\"id\":\"8505000\"}}]},"
            + "{\"stop\":{\"departure\":\"" + iso(at + 2 * MIN) + "\",\"delay\":2,\"platform\":\"6\",\"prognosis\":{\"departure\":\"" + iso(at + 4 * MIN) + "\"}},\"category\":\"IC\",\"number\":\"8\",\"passList\":[{\"station\":{\"id\":\"8507000\"}},{\"station\":{\"id\":\"8503000\"}}]},"
            + "{\"stop\":{\"departure\":\"" + iso(at + 5 * MIN) + "\",\"delay\":null,\"platform\":null},\"category\":\"S\",\"passList\":[]}]}";
        List<Departure> b = DirectSource.board(board, "8503000", NONE);
        assert b.size() == 1 : "only the departure that passes Zürich HB";
        assert b.get(0).planned == at + 2 * MIN && b.get(0).prognosis == at + 4 * MIN && b.get(0).delay == 2;
        assert b.get(0).platform.equals("6") && b.get(0).line.equals("IC 8");

    }

    static void urls() throws Exception {
        // The request's time is Swiss whatever the kiosk's own zone: run this part as if the device were on UTC.
        java.util.TimeZone device = java.util.TimeZone.getDefault();
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
        try { swissUrls(); } finally { java.util.TimeZone.setDefault(device); }
    }

    static void swissUrls() throws Exception {
        // Winter: 07:30 local is 06:30 UTC. A 5-minute walk asks from 07:35.
        // Spelled out, not built from BASE, so a change to BASE itself shows.
        assert DirectSource.BASE.equals("https://transport.opendata.ch/v1/");
        String winter = URLDecoder.decode(DirectSource.connectionsUrl(commute(5), BERN_ID, ZURICH_ID, LogicTest.at(2, 7, 30)), "UTF-8");
        assert winter.startsWith("https://transport.opendata.ch/v1/connections?") : winter;
        assert winter.startsWith(DirectSource.BASE + "connections?from=8507000&to=8503000&limit=4&date=2026-11-02&time=07:35") : winter;
        assert winter.contains("fields[]=connections/from/departure") && winter.contains("fields[]=connections/products");
        // Summer: the same wall-clock time at UTC+2.
        String summer = URLDecoder.decode(DirectSource.connectionsUrl(commute(5), BERN_ID, ZURICH_ID, LogicTest.utc(Calendar.JULY, 6, 5, 30)), "UTF-8");
        assert summer.contains("date=2026-07-06&time=07:35") : summer;
        // Across midnight the date moves too.
        assert URLDecoder.decode(DirectSource.connectionsUrl(commute(10), BERN_ID, ZURICH_ID, LogicTest.at(2, 23, 55)), "UTF-8").contains("date=2026-11-03&time=00:05");
        String board = URLDecoder.decode(DirectSource.boardUrl(BERN_ID), "UTF-8");
        assert board.startsWith("https://transport.opendata.ch/v1/stationboard?id=8507000&limit=30&fields[]=") : board;
        assert board.contains("fields[]=stationboard/passList/station/id");
    }

    static void polling() {
        Http http = new Http();
        Host host = new Host();
        int[] redraws = {0};
        DirectSource source = new DirectSource(() -> redraws[0]++, http, Runnable::run);
        Commute c = commute(5);
        long now = LogicTest.at(2, 7, 30);
        source.poll(c, now);
        assert http.asked.isEmpty() : "nothing before start";
        source.start(host);
        source.configure(Arrays.asList(c), 0);
        assert c.haConnection.isEmpty() && c.direct() : "a direct row's hidden HA field is ignored";
        assert source.snapshot(c, now) == null;

        // Leaving for the 07:42 is at 07:35, within 20 minutes: ask again in 60 s.
        http.answers.put("connections", connections(now + 12 * MIN, now + 27 * MIN));
        source.poll(c, now);
        assert http.count("connections") == 1 && redraws[0] == 3 : "two lookups and this answer";
        Snapshot s = source.snapshot(c, now);
        assert !s.stale && s.departures.size() == 2 && s.receivedAt == now;
        source.poll(c, now + 59_000L);
        assert http.count("connections") == 1 : "not before 60 s";
        source.poll(c, now + 60_000L);
        assert http.count("connections") == 2;

        // Leaving more than 20 minutes away: every 3 minutes.
        long later = now + 2 * MIN;
        http.answers.put("connections", connections(later + 40 * MIN));
        source.poll(c, later);
        assert http.count("connections") == 3;
        source.poll(c, later + 179_000L);
        assert http.count("connections") == 3;
        source.poll(c, later + 180_000L);
        assert http.count("connections") == 4;

        // Refresh: ten in ten seconds make at most one more request, and not within a minute of the last.
        long asked = later + 180_000L;
        for (int i = 1; i <= 10; i++) { source.refresh(); source.poll(c, asked + i * 1_000L); }
        assert http.count("connections") == 4 : "refreshes within the minute: " + http.count("connections");
        source.refresh();
        source.poll(c, asked + 60_000L);
        assert http.count("connections") == 5 : "a minute after the last request";
        for (int i = 1; i <= 10; i++) { source.refresh(); source.poll(c, asked + 60_000L + i * 1_000L); }
        assert http.count("connections") == 5;
        asked += 60_000L;

        // Stale after three minutes without an answer.
        assert !source.snapshot(c, asked + 180_000L).stale;
        assert source.snapshot(c, asked + 180_001L).stale;

        // Network down: no requests.
        source.network(false);
        source.poll(c, later + 20 * MIN);
        assert http.count("connections") == 5;
        source.network(true);
        source.poll(c, later + 20 * MIN);
        assert http.count("connections") == 6;

        // While a request is out, another poll doesn't send a second one.
        List<Runnable> queued = new ArrayList<>();
        Http slow = new Http();
        slow.answers.put("connections", connections(now + 30 * MIN));
        DirectSource pending = new DirectSource(() -> {}, slow, queued::add);
        pending.start(host);
        pending.configure(Arrays.asList(c), 0);
        assert queued.size() == 2 : "the two lookups, on the request thread";
        for (Runnable lookup : queued) lookup.run();
        queued.clear();
        pending.poll(c, now);
        pending.poll(c, now + 2 * MIN);
        assert queued.size() == 1 : "one request in flight, not " + queued.size();
        queued.get(0).run();
        // Leaving for the answer's departure is 23 minutes away, so the next is due 3 minutes after the ask.
        pending.poll(c, now + 3 * MIN);
        assert queued.size() == 2 : "the next once the first is answered";

        // Two commutes on the same route share one request: another row, another name, same stops.
        Map<String, Object> other = LogicTest.row("School", "Every day", "06:00-09:00", 5, 2, 15);
        other.put("source", Commute.SWISS);
        other.put("from", BERN);
        other.put("to", ZURICH);
        Commute twin = Commute.parse(Arrays.asList(LogicTest.row("Skipped", "Every day", "bad", 5, 2, 15), other), new ArrayList<String>()).get(0);
        assert twin.index == 1 && twin.name.equals("School");
        source.poll(twin, later + 20 * MIN + 1);
        assert http.count("connections") == 6 : "the twin asked again";
        assert source.snapshot(twin, later + 20 * MIN + 1).receivedAt == later + 20 * MIN : "and reads the shared answer";

        // A route no commute uses any more is dropped.
        source.configure(new ArrayList<Commute>(), later);
        assert source.snapshot(c, later) == null;

        // After stop, nothing.
        source.stop();
        source.poll(c, later + 60 * MIN);
        assert http.count("connections") == 6;
    }

    static void failures() {
        Http http = new Http();
        Host host = new Host();
        DirectSource source = new DirectSource(() -> {}, http, Runnable::run);
        source.start(host);
        Commute c = commute(5);
        source.configure(Arrays.asList(c), 0);
        long t = LogicTest.at(2, 7, 0);
        http.answers.put("connections", connections(t + 15 * MIN, t + 30 * MIN));
        source.poll(c, t);

        // /connections fails: it waits 2 minutes, and the board fills in after 60 s.
        long f = t + MIN;
        http.answers.put("connections", 503);
        http.answers.put("stationboard", "{\"stationboard\":[{\"stop\":{\"departure\":\"" + iso(f + 20 * MIN) + "\",\"delay\":0},\"passList\":[{\"station\":{\"id\":\"8503000\"}}]}]}");
        source.poll(c, f);
        assert http.count("connections") == 2 && host.logs.get(host.logs.size() - 1).contains("HTTP 503");
        assert source.snapshot(c, f).departures.size() == 2 : "the last answer stays";
        source.poll(c, f + 59_000L);
        assert http.count("stationboard") == 0;
        source.poll(c, f + 60_000L);
        assert http.count("stationboard") == 1 && http.count("connections") == 2 : "the board, not /connections";
        assert source.snapshot(c, f + 60_000L).departures.size() == 1 && source.snapshot(c, f + 60_000L).receivedAt == f + 60_000L;
        // Two minutes after the failure, /connections again: it fails, so it waits 4 minutes, then 8.
        source.poll(c, f + 2 * MIN);
        assert http.count("connections") == 3;
        source.poll(c, f + 5 * MIN);
        assert http.count("connections") == 3 && http.count("stationboard") == 2 : "within 4 minutes, the board";
        source.poll(c, f + 6 * MIN);
        assert http.count("connections") == 4 : "4 minutes after the second failure";
        source.poll(c, f + 7 * MIN);
        source.poll(c, f + 13 * MIN);
        assert http.count("connections") == 4 : "8 minutes after the third";
        source.poll(c, f + 14 * MIN);
        assert http.count("connections") == 5 : "and 8 again";

        // A timeout counts the same; a success puts /connections back at once.
        http.answers.put("connections", new SocketTimeoutException("Read timed out"));
        source.poll(c, f + 23 * MIN);
        assert http.count("connections") == 6 && host.logs.get(host.logs.size() - 1).contains("SocketTimeoutException");
        http.answers.put("connections", connections(f + 40 * MIN));
        source.poll(c, f + 31 * MIN);
        assert http.count("connections") == 7;
        source.poll(c, f + 34 * MIN);
        assert http.count("connections") == 8 && http.count("stationboard") > 0 : "no board once /connections answers";
        int boards = http.count("stationboard");

        // Both failing: each waits on its own failures. /connections at +40 (then waits 2 min),
        // the board at +41 (2 min), /connections at +43 (4 min), the board at +44 (4 min).
        http.answers.put("connections", 429);
        http.answers.put("stationboard", 500);
        int conns = http.count("connections");
        source.poll(c, f + 40 * MIN);
        source.poll(c, f + 41 * MIN);
        assert http.count("connections") == conns + 1 && http.count("stationboard") == boards + 1;
        source.poll(c, f + 42 * MIN + 59_000L);
        assert http.count("connections") == conns + 1 && http.count("stationboard") == boards + 1 : "the board waits its 2 minutes";
        source.poll(c, f + 43 * MIN);
        assert http.count("connections") == conns + 2;
        source.poll(c, f + 44 * MIN);
        assert http.count("stationboard") == boards + 2;
        source.poll(c, f + 47 * MIN + 59_000L);
        assert http.count("connections") == conns + 2 && http.count("stationboard") == boards + 2 : "4 minutes after the board's second failure";
        source.poll(c, f + 48 * MIN);
        assert http.count("connections") == conns + 3;

        // Anything else thrown is a failure too: the route isn't left in flight.
        Http odd = new Http();
        odd.answers.put("connections", new SecurityException("no network permission"));
        DirectSource o = new DirectSource(() -> {}, odd, Runnable::run);
        Host oh = new Host();
        o.start(oh);
        o.configure(Arrays.asList(c), 0);
        o.poll(c, t);
        assert oh.logs.get(0).contains("SecurityException");
        odd.answers.put("connections", connections(t + 30 * MIN));
        o.poll(c, t + 2 * MIN);
        assert odd.count("connections") == 2 && o.snapshot(c, t + 2 * MIN) != null : "asked again after the throw";

        // An answer that isn't JSON is a failure, not a crash.
        Http garbage = new Http();
        garbage.answers.put("connections", "<html>busy</html>");
        DirectSource g = new DirectSource(() -> {}, garbage, Runnable::run);
        Host gh = new Host();
        g.start(gh);
        g.configure(Arrays.asList(c), 0);
        g.poll(c, t);
        assert g.snapshot(c, t) == null && gh.logs.get(0).contains("JSON");
    }

    static Commute direct(String name, String from, String to) {
        Map<String, Object> row = LogicTest.row(name, "Every day", "06:00-09:00", 5, 2, 15);
        row.put("source", Commute.SWISS);
        row.put("from", from);
        row.put("to", to);
        return Commute.parse(Arrays.asList(row), new ArrayList<String>()).get(0);
    }

    static void lookups() {
        long now = LogicTest.at(2, 7, 0);
        Http http = new Http();
        Host host = new Host();
        int[] redraws = {0};
        DirectSource source = new DirectSource(() -> redraws[0]++, http, Runnable::run);
        source.start(host);
        Commute c = direct("Work", "Bern", "Zurich HB");

        // Each name once, and the report names what the API found rather than what was typed.
        http.answers.put("locations", one(ZURICH_ID, ZURICH));
        source.configure(Arrays.asList(direct("Home", "Zurich HB", "Zurich HB")), now);
        assert http.count("locations") == 1 : "one name, one lookup";
        assert source.report(direct("Home", "Zurich HB", "Zurich HB"), true).text.equals("Home: From and To are the same station, Zürich HB.");
        assert source.report(direct("Home", "Zurich HB", "Zurich HB"), true).problem;
        assert redraws[0] == 1 : "a lookup's answer redraws, which updates the status";
        source.poll(direct("Home", "Zurich HB", "Zurich HB"), now);
        assert http.count("connections") == 0 : "no departures are asked for between a station and itself";
        http.answers.remove("locations");
        http.answers.put("connections", connections(now + 30 * MIN));
        Commute ok = direct("Work", "Bern", "Zürich HB");
        source.configure(Arrays.asList(ok), now);
        DirectSource.Report report = source.report(ok, true);
        assert report.text.equals("Work: Bern \u2192 Zürich HB, found on Swiss open transport.") && !report.problem : report.text;
        assert http.asked.get(http.asked.size() - 1).equals(DirectSource.BASE + "locations?type=station&query=Z%C3%BCrich+HB") : http.asked;
        int lookups = http.count("locations");
        source.configure(Arrays.asList(ok), now);
        source.retry(now + 60 * MIN);
        assert http.count("locations") == lookups : "a known name isn't looked up again";
        // The requests use the IDs the lookup gave.
        source.poll(ok, now);
        assert http.asked.get(http.asked.size() - 1).startsWith(DirectSource.BASE + "connections?from=" + BERN_ID + "&to=" + ZURICH_ID) : http.asked;

        // The report and the requests use what was found, not what was typed.
        Http fuzzy = new Http();
        fuzzy.answers.put("locations", one("8503000", "Zürich HB"));
        Host fuzzyHost = new Host();
        DirectSource guessed = new DirectSource(() -> {}, fuzzy, Runnable::run);
        guessed.start(fuzzyHost);
        Commute typed = direct("Work", "Bernn", "Zurch");
        guessed.configure(Arrays.asList(typed), now);
        fuzzy.answers.put("locations", one(BERN_ID, BERN));
        Commute other = direct("Work", "Berne", "Zurch");
        guessed.configure(Arrays.asList(other), now);
        assert guessed.report(other, true).text.equals("Work: Bern \u2192 Zürich HB, found on Swiss open transport.") : guessed.report(other, true).text;
        fuzzy.answers.put("connections", 503);
        fuzzy.answers.put("stationboard", "{\"stationboard\":[]}");
        guessed.poll(other, now);
        assert fuzzy.asked.get(fuzzy.asked.size() - 1).contains("connections?from=" + BERN_ID + "&to=" + ZURICH_ID) : fuzzy.asked;
        guessed.poll(other, now + MIN);
        assert fuzzy.asked.get(fuzzy.asked.size() - 1).contains("stationboard?id=" + BERN_ID + "&") : "the fallback asks by stop too: " + fuzzy.asked;
        // An entry with an empty ID isn't a station.
        assert DirectSource.firstStation("{\"stations\":[{\"id\":\"\",\"name\":\"Nowhere\"},{\"id\":\"1\",\"name\":\"Somewhere\"}]}")[1].equals("Somewhere");
        assert DirectSource.firstStation("{\"stations\":[{\"id\":null,\"name\":\"Nowhere\"}]}") == null;

        // Nothing found: said once by name, not asked again, and no departures are asked for.
        Http none = new Http();
        none.answers.put("locations", "{\"stations\":[]}");
        DirectSource typo = new DirectSource(() -> {}, none, Runnable::run);
        typo.start(host);
        Commute bad = direct("Work", "Brrnxq", "Qqq");
        typo.configure(Arrays.asList(bad), now);
        assert typo.report(bad, true).text.equals("Work: no station found for \"Brrnxq\" or \"Qqq\".") && typo.report(bad, true).problem : typo.report(bad, true).text;
        DirectSource twice = new DirectSource(() -> {}, none, Runnable::run);
        twice.start(host);
        Commute same = direct("Work", "Brrnxq", "Brrnxq");
        twice.configure(Arrays.asList(same), now);
        assert twice.report(same, true).text.equals("Work: no station found for \"Brrnxq\".") : "one name once: " + twice.report(same, true).text;
        none.asked.clear();
        typo.retry(now + 60 * MIN);
        typo.poll(bad, now + 60 * MIN);
        assert none.asked.isEmpty() : "no more lookups, and no departures: " + none.asked;
        // A stationless answer that isn't the API's shape is a failure, not "nothing found".
        none.answers.put("locations", "{\"errors\":[]}");
        Commute shape = direct("Work", "Brn", "Zzz");
        typo.configure(Arrays.asList(shape), now);
        assert typo.report(shape, true).text.contains("didn't answer") : typo.report(shape, true).text;

        // No answer: reported, retried after a minute, and known once it comes.
        Http down = new Http();
        down.answers.put("locations", new IOException("timeout"));
        Host downHost = new Host();
        DirectSource failing = new DirectSource(() -> {}, down, Runnable::run);
        failing.start(downHost);
        Commute f = direct("Work", "Bern", "Zürich HB");
        failing.configure(Arrays.asList(f), now);
        assert failing.report(f, true).text.equals("Work: stations not checked yet, the transport API didn't answer.") && failing.report(f, true).problem;
        assert downHost.logs.get(0).contains("Bern") && downHost.logs.get(0).contains("timeout") : downHost.logs;
        int tried = down.count("locations");
        // It backs off: 2, 4, then every 8 minutes, so a failure that lasts stays about 180 lookups a name a day.
        long tries = now;
        for (long wait : new long[] {2 * MIN, 4 * MIN, 8 * MIN, 8 * MIN}) {
            int before = down.count("locations");
            failing.retry(tries + wait - 1);
            assert down.count("locations") == before : "not before " + wait;
            tries += wait;
            failing.retry(tries);
            assert down.count("locations") == before + tried : "then again after " + wait;
        }
        failing.network(false);
        assert failing.report(f, true).text.equals("Work: stations not checked yet, no network.") : failing.report(f, true).text;
        int offlineTries = down.count("locations");
        failing.retry(tries + 60 * MIN);
        assert down.count("locations") == offlineTries : "offline, nothing goes out";
        down.answers.remove("locations");
        failing.network(true);
        failing.retry(tries + 1);
        assert failing.report(f, true).text.equals("Work: Bern \u2192 Zürich HB, found on Swiss open transport.") : "back on the network, at once: " + failing.report(f, true).text;
        // Saved with no network: said at once, and looked up when the network comes back.
        Http later = new Http();
        DirectSource offline = new DirectSource(() -> {}, later, Runnable::run);
        offline.start(host);
        offline.network(false);
        Commute o = direct("Gym", "Bern", "Zürich HB");
        offline.configure(Arrays.asList(o), now);
        assert later.asked.isEmpty();
        assert offline.report(o, true).text.equals("Gym: stations not checked yet, no network.") && offline.report(o, true).problem : offline.report(o, true).text;
        offline.network(true);
        offline.retry(now + 1);
        assert offline.report(o, true).text.equals("Gym: Bern \u2192 Zürich HB, found on Swiss open transport.") : offline.report(o, true).text;
        // A certificate this Android refuses says so, for lookups and for departures: only a newer Android cures it.

        Http cert = new Http();
        cert.answers.put("locations", untrusted());
        DirectSource seven = new DirectSource(() -> {}, cert, Runnable::run);
        seven.start(host);
        seven.configure(Arrays.asList(o), now);
        assert seven.report(o, true).text.equals("Gym: stations not checked yet, " + DirectSource.UNTRUSTED + ".") && seven.report(o, true).problem : seven.report(o, true).text;
        cert.answers.remove("locations");
        seven.retry(now + 2 * MIN);
        cert.answers.put("connections", untrusted());
        seven.poll(o, now + 2 * MIN);
        assert seven.report(o, true).text.equals("Gym: Bern \u2192 Zürich HB, found on Swiss open transport. No departures now: " + DirectSource.UNTRUSTED + ".") : seven.report(o, true).text;
        // Any other TLS failure can happen on any Android: it isn't called a certificate problem.
        assert DirectSource.why(new javax.net.ssl.SSLException("Read error")).equals(DirectSource.NO_ANSWER);
        assert DirectSource.why(new javax.net.ssl.SSLProtocolException("handshake failure")).equals(DirectSource.NO_ANSWER);
        assert DirectSource.why(new javax.net.ssl.SSLHandshakeException("no cipher")).equals(DirectSource.NO_ANSWER);
        assert DirectSource.why(new IOException(untrusted())).equals(DirectSource.NO_ANSWER) : "the handshake itself, not one wrapped";
        assert DirectSource.why(new javax.net.ssl.SSLException("Read error", untrusted().getCause())).equals(DirectSource.NO_ANSWER) : "a handshake, not any TLS failure";
        javax.net.ssl.SSLHandshakeException reset = new javax.net.ssl.SSLHandshakeException("Connection reset");
        reset.initCause(new IOException("Connection reset"));
        assert DirectSource.why(reset).equals(DirectSource.NO_ANSWER) : "a certificate cause, not any cause";
        // Other failures, an empty answer, and offline with a route.
        cert.answers.put("connections", 503);
        seven.poll(o, now + 20 * MIN);
        assert seven.report(o, true).text.endsWith("No departures now: the transport API didn't answer.") && seven.report(o, true).problem : seven.report(o, true).text;
        cert.answers.put("connections", "{\"connections\":[]}");
        seven.poll(o, now + 40 * MIN);
        assert seven.report(o, true).text.endsWith("No connections found between them.") && seven.report(o, true).problem : seven.report(o, true).text;
        cert.answers.put("connections", connections(now + 70 * MIN));
        seven.poll(o, now + 60 * MIN);
        assert seven.report(o, true).text.equals("Gym: Bern \u2192 Zürich HB, found on Swiss open transport.") && !seven.report(o, true).problem : "fixed by an answer: " + seven.report(o, true).text;
        seven.network(false);
        assert seven.report(o, true).text.endsWith("No departures now: no network.") : seven.report(o, true).text;

        // Only an empty /connections says there is no connection. During a failure the board holds direct trains
        // only, so one without this route keeps the failure's reason.
        Http board = new Http();
        DirectSource boarded = new DirectSource(() -> {}, board, Runnable::run);
        boarded.start(host);
        boarded.configure(Arrays.asList(o), now);
        assert boarded.report(o, true).text.equals("Gym: Bern \u2192 Zürich HB, found on Swiss open transport.") && !boarded.report(o, true).problem : "no answer yet";
        board.answers.put("connections", 500);
        boarded.poll(o, now);
        String reason = "Gym: Bern \u2192 Zürich HB, found on Swiss open transport. No departures now: " + DirectSource.NO_ANSWER + ".";
        assert boarded.report(o, true).text.equals(reason) : boarded.report(o, true).text;
        board.answers.put("stationboard", "{\"stationboard\":[]}");
        boarded.poll(o, now + MIN);
        assert board.count("stationboard") == 1 && boarded.report(o, true).text.equals(reason) && boarded.report(o, true).problem : boarded.report(o, true).text;
        // Outside its window nothing asks again, so the last answer isn't news: the route alone, and no error.
        assert boarded.report(o, false).text.equals("Gym: Bern \u2192 Zürich HB, found on Swiss open transport.") && !boarded.report(o, false).problem : boarded.report(o, false).text;
        boarded.network(false);
        assert boarded.report(o, false).text.equals("Gym: Bern \u2192 Zürich HB, found on Swiss open transport.") : "nor is being offline: " + boarded.report(o, false).text;

        // A refused lookup gives its reason, and either end can be the one that failed.
        Http refused = new Http();
        refused.answers.put("locations", 429);
        DirectSource busy = new DirectSource(() -> {}, refused, Runnable::run);
        busy.start(host);
        busy.configure(Arrays.asList(o), now);
        assert busy.report(o, true).text.equals("Gym: stations not checked yet, " + DirectSource.NO_ANSWER + ".") && busy.report(o, true).problem : busy.report(o, true).text;
        DirectSource half = new DirectSource(() -> {}, url -> {
            if (!url.contains("Bern")) throw new IOException("timeout");
            return new Http().get(url);
        }, Runnable::run);
        half.start(host);
        half.configure(Arrays.asList(o), now);
        assert half.report(o, true).text.equals("Gym: stations not checked yet, " + DirectSource.NO_ANSWER + ".") : half.report(o, true).text;

        // A save tries a failed name at once, without waiting its minute.
        Http saved = new Http();
        saved.answers.put("locations", new IOException("timeout"));
        DirectSource again = new DirectSource(() -> {}, saved, Runnable::run);
        again.start(host);
        Commute a = direct("Work", "Bern", "Bern");
        again.configure(Arrays.asList(a), now);
        int first = saved.count("locations");
        again.configure(Arrays.asList(a), now + 1);
        assert saved.count("locations") == first * 2;

        // Before start, nothing is asked.
        Http idle = new Http();
        new DirectSource(() -> {}, idle, Runnable::run).configure(Arrays.asList(c), now);
        assert idle.asked.isEmpty();
    }

    /** A connection whose answer is as long as asked, or without end. Counts what is read of it. */
    static final class Canned extends java.net.HttpURLConnection {
        final int code;
        final long length;
        long read;
        boolean disconnected;
        Canned(int code, long length) { super(null); this.code = code; this.length = length; }
        private final java.io.InputStream body = new java.io.InputStream() {
            public int read() { return read++ < length ? 'x' : -1; }
            public int read(byte[] into, int from, int most) {
                int n = (int) Math.min(most, length - read);
                if (n <= 0) return -1;
                Arrays.fill(into, from, from + n, (byte) 'x');
                read += n;
                return n;
            }
        };
        public int getResponseCode() { return code; }
        public java.io.InputStream getInputStream() { return body; }
        public java.io.InputStream getErrorStream() { return body; }
        public void disconnect() { disconnected = true; }
        public boolean usingProxy() { return false; }
        public void connect() {}
    }

    private static java.net.HttpURLConnection canned;

    /** The real request reads up to the limit and gives up past it, whatever the code, without reading the rest. */
    static void limit() throws Exception {
        java.net.URL.setURLStreamHandlerFactory(protocol -> !protocol.equals("canned") ? null : new java.net.URLStreamHandler() {
            protected java.net.URLConnection openConnection(java.net.URL url) { return canned; }
        });
        int most = DirectSource.MAX_ANSWER_BYTES;
        assert most >= 1024 * 1024 && most <= 4 * 1024 * 1024 : most;
        canned = new Canned(200, most);
        assert DirectSource.fetch("canned://api/", null).body.length() == most : "up to the limit";
        for (int code : new int[] {200, 500}) for (long length : new long[] {most + 1L, Long.MAX_VALUE}) {
            Canned answer = new Canned(code, length);
            canned = answer;
            String refused = null;
            try { DirectSource.fetch("canned://api/", null); } catch (IOException tooLong) { refused = tooLong.getMessage(); }
            assert refused != null && refused.contains("over " + most) : code + ", " + length + ": " + refused;
            assert answer.read <= most + 8192L : "the rest stays unread: " + answer.read;
            assert answer.disconnected;
        }
    }

    /** A connection that never ends: byte after byte without a pause too long, or no headers until it's disconnected. */
    static final class Endless extends java.net.HttpURLConnection {
        final boolean headers;
        final java.util.concurrent.CountDownLatch cut = new java.util.concurrent.CountDownLatch(1);
        Endless(boolean headers) { super(null); this.headers = headers; }
        public int getResponseCode() throws IOException {
            if (headers) return 200;
            try { assert cut.await(20, java.util.concurrent.TimeUnit.SECONDS) : "never disconnected"; }
            catch (InterruptedException e) { throw new IOException(e); }
            throw new java.net.SocketException("Socket closed");
        }
        public java.io.InputStream getInputStream() {
            long started = System.nanoTime();
            return new java.io.InputStream() {
                public int read() throws IOException {
                    try { Thread.sleep(5); } catch (InterruptedException e) { throw new IOException(e); }
                    assert System.nanoTime() - started < 20_000_000_000L : "never cut off";
                    return 'x';
                }
                public int read(byte[] into, int from, int most) throws IOException { into[from] = (byte) read(); return 1; }
            };
        }
        public void disconnect() { cut.countDown(); }
        public boolean usingProxy() { return false; }
        public void connect() {}
    }

    /** A request ends at its time limit, in the headers or in the body, and leaves no thread waiting once it's done. */
    static void timeLimit() throws Exception {
        assert DirectSource.LIMIT_MS > 2 * DirectSource.TIMEOUT_MS && DirectSource.LIMIT_MS < DirectSource.SOON_MS : "room for a slow answer, over before the next ask";
        for (boolean headers : new boolean[] {true, false}) {
            canned = new Endless(headers);
            String refused = null;
            try { DirectSource.fetch("canned://api/", null, 1_000); } catch (IOException late) { refused = late.getMessage(); }
            assert "no whole answer in 1 s".equals(refused) : headers + ": " + refused;
        }
        canned = new Canned(200, 10);
        assert DirectSource.fetch("canned://api/", null).body.length() == 10;
        boolean waiting = true;
        for (int i = 0; i < 50 && waiting; i++) {
            waiting = false;
            for (Thread t : Thread.getAllStackTraces().keySet()) waiting |= t.getName().equals("commute-bar-http-limit");
            if (waiting) Thread.sleep(100);
        }
        assert !waiting : "the limit's thread ends with its request";
    }

    /**
     * An Error in a task stays in it: on a thread of the plugin's own it would end all of Kiosk
     * Satellite. It counts as a failed request, so the name or the route is asked again later.
     */
    static void errors(long now) {
        Host host = new Host();
        Commute c = direct("Work", "Bern", "Zürich HB");
        Http http = new Http();
        http.answers.put("locations", new OutOfMemoryError("test"));
        DirectSource source = new DirectSource(() -> {}, http, Runnable::run);
        source.start(host);
        source.configure(Arrays.asList(c), now);
        assert source.report(c, true).text.equals("Work: stations not checked yet, " + DirectSource.NO_ANSWER + ".") : source.report(c, true).text;
        assert host.logs.get(0).contains("OutOfMemoryError") : host.logs;
        http.answers.remove("locations");
        source.retry(now + 2 * MIN);
        assert !source.report(c, true).problem : "looked up again: " + source.report(c, true).text;

        http.answers.put("connections", new OutOfMemoryError("test"));
        source.poll(c, now + 2 * MIN);
        assert source.report(c, true).text.endsWith("No departures now: " + DirectSource.NO_ANSWER + ".") : source.report(c, true).text;
        http.answers.put("connections", connections(now + 10 * MIN));
        source.poll(c, now + 20 * MIN);
        assert source.snapshot(c, now + 20 * MIN) != null && !source.report(c, true).problem : "asked again: " + source.report(c, true).text;

        // A real one, from an answer well within the limit: lists inside lists, deeper than the stack.
        char[] deep = new char[1_000_000];
        Arrays.fill(deep, '[');
        http.answers.put("connections", new String(deep));
        host.logs.clear();
        source.poll(c, now + 40 * MIN);
        assert host.logs.size() == 1 && host.logs.get(0).contains("StackOverflowError") : host.logs;

        // What the redraw after a request throws stays in the task too, and is logged; and so does a log that fails.
        DirectSource redrawing = new DirectSource(() -> { throw new OutOfMemoryError("redraw"); }, new Http(), Runnable::run);
        host.logs.clear();
        redrawing.start(host);
        redrawing.configure(Arrays.asList(c), now);
        assert host.logs.size() == 2 && host.logs.get(0).contains("redraw") : host.logs;
        redrawing.start(new PluginHost() {
            public void showWindow(String title, String message, String buttonLabel) {}
            public void hideWindow() {}
            public void log(String message) { throw new OutOfMemoryError("log"); }
        });
        redrawing.configure(Arrays.asList(direct("Gym", "Zürich HB", "Bern Wankdorf")), now);
    }
}
