// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import me.jxl.kiosk.plugins.PluginHost;

/**
 * Belgian rail through iRail, against answers recorded from its API: trimmed to
 * the fields read, the station names replaced with invented ones.
 */
public final class IrailTest {
    static final long MIN = 60_000L;
    /** A departure at 10:22, Brussels time, 6 minutes late; a cancelled one; and one with a change. */
    static final String CONNECTIONS = "{\"version\": \"1.3\", \"timestamp\": \"0\", \"connection\": [{\"departure\": {\"time\": \"1796376120\", \"delay\": \"360\", \"platform\": \"12\", \"canceled\": \"0\", \"station\": \"Aarvelde\", \"stationinfo\": {\"id\": \"BE.NMBS.008892007\", \"name\": \"Aarvelde\", \"standardname\": \"Aarvelde\"}, \"vehicleinfo\": {\"name\": \"BE.NMBS.IC2831\", \"shortname\": \"IC 2831\", \"number\": \"2831\", \"type\": \"IC\"}}, \"arrival\": {\"time\": \"1796377800\", \"delay\": \"0\", \"platform\": \"6\", \"canceled\": \"0\", \"station\": \"Bremstad\", \"stationinfo\": {\"id\": \"BE.NMBS.008891009\", \"name\": \"Bremstad\", \"standardname\": \"Bremstad\"}, \"vehicleinfo\": {\"name\": \"BE.NMBS.IC2831\", \"shortname\": \"IC 2831\", \"number\": \"2831\", \"type\": \"IC\"}}}, {\"departure\": {\"time\": \"1796377920\", \"delay\": \"360\", \"platform\": \"12\", \"canceled\": \"1\", \"station\": \"Aarvelde\", \"stationinfo\": {\"id\": \"BE.NMBS.008892007\", \"name\": \"Aarvelde\", \"standardname\": \"Aarvelde\"}, \"vehicleinfo\": {\"name\": \"BE.NMBS.IC2831\", \"shortname\": \"IC 2831\", \"number\": \"2831\", \"type\": \"IC\"}}, \"arrival\": {\"time\": \"1796379600\", \"delay\": \"0\", \"platform\": \"6\", \"canceled\": \"0\", \"station\": \"Bremstad\", \"stationinfo\": {\"id\": \"BE.NMBS.008891009\", \"name\": \"Bremstad\", \"standardname\": \"Bremstad\"}, \"vehicleinfo\": {\"name\": \"BE.NMBS.IC2831\", \"shortname\": \"IC 2831\", \"number\": \"2831\", \"type\": \"IC\"}}}, {\"departure\": {\"time\": \"1796376600\", \"delay\": \"0\", \"platform\": \"8\", \"canceled\": \"0\", \"station\": \"Bremstad\", \"stationinfo\": {\"id\": \"BE.NMBS.008891009\", \"name\": \"Bremstad\", \"standardname\": \"Bremstad\"}, \"vehicleinfo\": {\"name\": \"BE.NMBS.IC1510\", \"shortname\": \"IC 1510\", \"number\": \"1510\", \"type\": \"IC\"}}, \"arrival\": {\"time\": \"1796384940\", \"delay\": \"0\", \"platform\": \"3\", \"canceled\": \"0\", \"station\": \"Corlinge\", \"stationinfo\": {\"id\": \"BE.NMBS.008831005\", \"name\": \"Corlinge\", \"standardname\": \"Corlinge\"}, \"vehicleinfo\": {\"name\": \"BE.NMBS.IC1710\", \"shortname\": \"IC 1710\", \"number\": \"1710\", \"type\": \"IC\"}}, \"vias\": {\"number\": \"1\", \"via\": [{\"station\": \"Dunwoude\", \"arrival\": {\"time\": \"1796380080\", \"delay\": \"0\", \"platform\": \"4\", \"canceled\": \"0\", \"station\": \"Dunwoude\", \"stationinfo\": {\"id\": \"BE.NMBS.008814001\", \"name\": \"Dunwoude\", \"standardname\": \"Dunwoude\"}, \"vehicleinfo\": {\"name\": \"BE.NMBS.IC1510\", \"shortname\": \"IC 1510\", \"number\": \"1510\", \"type\": \"IC\"}}, \"departure\": {\"time\": \"1796380800\", \"delay\": \"0\", \"platform\": \"13\", \"canceled\": \"0\", \"station\": \"Dunwoude\", \"stationinfo\": {\"id\": \"BE.NMBS.008814001\", \"name\": \"Dunwoude\", \"standardname\": \"Dunwoude\"}, \"vehicleinfo\": {\"name\": \"BE.NMBS.IC1710\", \"shortname\": \"IC 1710\", \"number\": \"1710\", \"type\": \"IC\"}}, \"vehicleinfo\": {\"name\": \"BE.NMBS.IC1710\", \"shortname\": \"IC 1710\", \"number\": \"1710\", \"type\": \"IC\"}}]}}]}";
    static final String STATIONS = "{\"version\": \"1.3\", \"timestamp\": \"0\", \"station\": [{\"id\": \"BE.NMBS.008892007\", \"name\": \"Aarvelde-Noord\", \"standardname\": \"Aarvelde-Noord\"}, {\"id\": \"BE.NMBS.008892008\", \"name\": \"Aarvelde\", \"standardname\": \"Aarvelde\"}, {\"id\": \"BE.NMBS.008891009\", \"name\": \"Bremstad\", \"standardname\": \"Bremstad\"}, {\"id\": \"BE.NMBS.008841004\", \"name\": \"Éverlin\", \"standardname\": \"Éverlin\"}, {\"id\": \"BE.NMBS.008814001\", \"name\": \"Dunwoude-South\", \"standardname\": \"Dunwoude-Zuid\"}]}";

    /** Answers stations and connections; records every URL asked. */
    static final class Http implements DirectSource.Http {
        final List<String> asked = new ArrayList<>();
        Object stations = STATIONS, connections = CONNECTIONS;
        public DirectSource.Answer get(String url) throws IOException {
            asked.add(url);
            Object a = url.startsWith(IrailNetwork.BASE + "stations/") ? stations : url.startsWith(IrailNetwork.BASE + "connections/") ? connections : null;
            if (a == null) throw DirectSourceTest.Unexpected.url(url);
            if (a instanceof IOException) throw (IOException) a;
            if (a instanceof Integer) return new DirectSource.Answer((Integer) a, "{}");
            return new DirectSource.Answer(200, (String) a);
        }
        int count(String path) {
            int n = 0;
            for (String u : asked) if (u.startsWith(IrailNetwork.BASE + path)) n++;
            return n;
        }
    }

    static final class Host implements PluginHost {
        final List<String> logs = new ArrayList<>();
        public void showWindow(String title, String message, String buttonLabel) {}
        public void hideWindow() {}
        public void log(String message) { logs.add(message); }
    }

    public static void main(String[] args) throws Exception {
        stations();
        connections();
        lookUps();
        throughTheSource();
        defaultNetwork();
        DirectSourceTest.Unexpected.none();
        System.out.println("IrailTest: ok");
    }

    /** The same name first, ignoring case and accents, then the first that starts with it. */
    static void stations() {
        assert Arrays.equals(IrailNetwork.station(STATIONS, "aarvelde"), new String[] {"BE.NMBS.008892008", "Aarvelde"}) : "the same name, ahead of an earlier one it begins";
        assert IrailNetwork.station(STATIONS, " Everlin ")[0].equals("BE.NMBS.008841004") : "without the accent";
        assert IrailNetwork.station(STATIONS, "Dunwoude-Zuid")[1].equals("Dunwoude-South") : "by its standard name, named as listed";
        assert IrailNetwork.station(STATIONS, "Brems")[0].equals("BE.NMBS.008891009") : "the beginning of a name";
        assert IrailNetwork.station(STATIONS, "Zellik") == null && IrailNetwork.station(STATIONS, "") == null;
        boolean refused = false;
        try { IrailNetwork.station("{}", "Aarvelde"); } catch (IllegalArgumentException expected) { refused = true; }
        assert refused : "an answer without stations is no answer";
    }

    static void connections() {
        IrailNetwork n = new IrailNetwork();
        List<Departure> all = n.connections(CONNECTIONS, DirectSourceTest.NONE);
        assert all.size() == 2 : "the cancelled one is left out: " + all.size();
        Departure first = all.get(0);
        assert first.planned == 1796376120000L && first.prognosis == 1796376120000L + 6 * MIN : "seconds, and the delay in seconds";
        assert first.delayMinutes() == 6 && first.platform.equals("12") && first.line.equals("IC 2831");
        assert first.arrival == 1796377800000L && first.arrivalPrognosis == 1796377800000L;
        assert all.get(1).line.equals("IC 1510") : "a journey with a change departs with its first train";
        assert n.connections(CONNECTIONS, Arrays.asList("1710")).get(0).line.equals("IC 1510") : "the line after the change counts";
        assert n.connections(CONNECTIONS, Arrays.asList("IC1510", "IC1710")).size() == 1;
        assert n.connections(CONNECTIONS, Arrays.asList("IC1710", "IC1510")).isEmpty() : "in that order";
        assert n.connections(CONNECTIONS, Arrays.asList("2831")).size() == 1 : "the cancelled IC 2831 still left out";
        assert n.connections("{\"connection\": []}", DirectSourceTest.NONE).isEmpty();

        // A train cut short before To: it leaves, but its arrival is cancelled.
        String cutShort = "{\"connection\": [{\"departure\": {\"time\": \"1796376120\", \"delay\": \"0\", \"canceled\": \"0\", "
            + "\"vehicleinfo\": {\"shortname\": \"IC 2831\"}}, \"arrival\": {\"time\": \"1796377800\", \"delay\": \"0\", \"canceled\": \"%s\"}}]}";
        assert n.connections(String.format(cutShort, "0"), DirectSourceTest.NONE).size() == 1 : "the control is kept";
        assert n.connections(String.format(cutShort, "1"), DirectSourceTest.NONE).isEmpty() : "a cancelled arrival left out";
        boolean refused = false;
        try { n.connections("{}", DirectSourceTest.NONE); } catch (IllegalArgumentException expected) { refused = true; }
        assert refused;

        Commute c = commute(IrailNetwork.NAME, "Aarvelde", "Bremstad");
        String url = n.connectionsUrl(c, "BE.NMBS.008892008", "BE.NMBS.008891009", 1796376120000L - 5 * MIN);
        assert url.equals(IrailNetwork.BASE + "connections/?from=BE.NMBS.008892008&to=BE.NMBS.008891009&date=041226&time=1022"
            + "&timesel=departure&results=6&format=json&lang=en") : "from when the walk reaches the stop, in Brussels time: " + url;
        assert n.boardUrl("BE.NMBS.008892008") == null;
    }

    /** The station list once a day, for every name; an HTTP error is no answer, not "no station". */
    static void lookUps() throws Exception {
        long now = 1796376120000L;
        Http http = new Http();
        IrailNetwork n = new IrailNetwork();
        assert n.lookUp(http, "Aarvelde", now)[1].equals("Aarvelde") && n.lookUp(http, "Bremstad", now + 60 * MIN)[1].equals("Bremstad");
        assert http.count("stations/") == 1 : "one list for both names: " + http.asked;
        assert n.lookUp(http, "Zellik", now + 23 * 60 * MIN) == null && http.count("stations/") == 1;
        n.lookUp(http, "Aarvelde", now + 24 * 60 * MIN);
        assert http.count("stations/") == 2 : "a day later, the list again";
        assert http.asked.get(0).equals(IrailNetwork.BASE + "stations/?format=json&lang=en");

        IrailNetwork failing = new IrailNetwork();
        http.stations = 500;
        boolean failed = false;
        try { failing.lookUp(http, "Aarvelde", now); } catch (Network.Failed e) { failed = e.code == 500; }
        assert failed;
        http.stations = STATIONS;
        assert failing.lookUp(http, "Aarvelde", now) != null : "a failed list isn't kept";

        // A 200 that isn't a station list, such as a maintenance page, isn't kept either.
        IrailNetwork page = new IrailNetwork();
        http.stations = "<html>Back soon</html>";
        boolean refused = false;
        try { page.lookUp(http, "Aarvelde", now); } catch (IllegalArgumentException expected) { refused = true; }
        assert refused;
        http.stations = "{\"station\": \"none\"}";
        refused = false;
        try { page.lookUp(http, "Aarvelde", now + MIN); } catch (IllegalArgumentException expected) { refused = true; }
        assert refused : "JSON without a list of stations";
        http.stations = STATIONS;
        int before = http.count("stations/");
        assert page.lookUp(http, "Bremstad", now + 2 * MIN)[1].equals("Bremstad") && http.count("stations/") == before + 1 : "the real list, asked for again";
    }

    /** A commute on iRail through DirectSource: looked up, named with its network, and no board while connections fail. */
    static void throughTheSource() {
        long now = 1796376120000L - 30 * MIN;
        Http http = new Http();
        Host host = new Host();
        DirectSource source = new DirectSource(() -> {}, http, Runnable::run);
        source.start(host);
        Commute c = commute(IrailNetwork.NAME, "Aarvelde", "Bremstad");
        source.configure(Arrays.asList(c), now);
        assert http.count("stations/") == 1 : "both names from one list";
        assert source.report(c, true).text.equals("Work: Aarvelde \u2192 Bremstad, found on Belgian rail (iRail).") : source.report(c, true).text;

        source.poll(c, now);
        assert http.count("connections/") == 1 && source.snapshot(c, now).departures.size() == 2;

        http.connections = 503;
        source.poll(c, now + DirectSource.LATER_MS);
        assert http.count("connections/") == 2 && source.report(c, true).problem;
        assert source.report(c, true).text.endsWith("No departures now: " + DirectSource.NO_ANSWER + ".") : source.report(c, true).text;
        int asked = http.asked.size();
        for (long t = now + DirectSource.LATER_MS + MIN; t < now + DirectSource.LATER_MS + DirectSource.BACKOFF_MS[0]; t += MIN) source.poll(c, t);
        assert http.asked.size() == asked : "no board to ask, and connections wait out the backoff: " + http.asked.subList(asked, http.asked.size());
        int logged = host.logs.size();
        source.refresh();
        source.poll(c, now + DirectSource.LATER_MS + MIN);
        assert http.asked.size() == asked && host.logs.size() == logged : "Refresh doesn't cut the backoff short, with no board to ask instead: " + host.logs;
        http.connections = CONNECTIONS;
        source.poll(c, now + DirectSource.LATER_MS + DirectSource.BACKOFF_MS[0]);
        assert http.count("connections/") == 3 && !source.report(c, true).problem : "asked again once the backoff is over";

        // The same name on two networks is two places.
        assert !DirectSource.place(c, "Bern").equals(DirectSource.place(DirectSourceTest.direct("Work", "Bern", "Zurich"), "Bern"));
        assert !DirectSource.key(c).equals(DirectSource.key(commute(Commute.SWISS, "Aarvelde", "Bremstad")));
    }

    /** A row on Default network follows the top-level choice; with none chosen it's skipped, saying so; a row's own network stays. */
    static void defaultNetwork() {
        List<String> problems = new ArrayList<>();
        Map<String, Object> following = row(Commute.DEFAULT), swiss = row(Commute.SWISS), ha = row(Commute.HOME_ASSISTANT), unset = row(null);
        ha.put("haConnection", "sensor.work");
        unset.put("haConnection", "sensor.work");
        List<Commute> none = Commute.parse(Arrays.asList(following, swiss), Commute.NONE_CHOSEN, problems);
        assert none.size() == 1 && none.get(0).network.equals(Commute.SWISS) : "only the row with its own network";
        assert problems.equals(Arrays.asList("Work: " + Commute.CHOOSE)) : problems;
        problems.clear();
        List<Commute> belgian = Commute.parse(Arrays.asList(following, swiss, ha, unset), IrailNetwork.NAME, problems);
        assert problems.isEmpty() && belgian.get(0).network.equals(IrailNetwork.NAME) && belgian.get(1).network.equals(Commute.SWISS);
        assert !belgian.get(2).direct() && !belgian.get(3).direct() : "a row without a source is Home Assistant, as in 0.1.0";
        assert Commute.parse(Arrays.asList(following), null, problems).isEmpty() && problems.size() == 1 : "no setting at all is none chosen";
        problems.clear();
        assert Commute.parse(Arrays.asList(row("Mars rail")), IrailNetwork.NAME, problems).isEmpty() && problems.get(0).contains("Mars rail");
    }

    static Map<String, Object> row(String source) {
        Map<String, Object> row = LogicTest.row("Work", "Every day", "06:00-09:00", 5, 2, 15);
        if (source != null) row.put("source", source);
        row.put("from", "Aarvelde");
        row.put("to", "Bremstad");
        return row;
    }

    static Commute commute(String network, String from, String to) {
        Map<String, Object> row = row(network);
        row.put("from", from);
        row.put("to", to);
        return Commute.parse(Arrays.asList(row), new ArrayList<String>()).get(0);
    }
}
