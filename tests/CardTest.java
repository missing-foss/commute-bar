// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import me.jxl.kiosk.plugins.PluginHost;

/** What the dashboard card says, and when the plugin asks for departures on its behalf. */
public final class CardTest {
    static final long MIN = 60_000L;
    static final Set<Integer> NONE = Collections.emptySet();

    public static void main(String[] args) {
        openings();
        faces();
        fits();
        closed();
        places();
        cancelled();
        languages();
        published();
        off();
        entur();
        cardCount();
        homeAssistant();
        DirectSourceTest.Unexpected.none();
        System.out.println("CardTest: ok");
    }

    static Departure departure(long planned, Integer delay, String platform) {
        return new Departure(planned, null, delay, platform, "");
    }

    static List<Commute> commutes(Object... rows) {
        return Commute.parse(Arrays.asList(rows), new ArrayList<String>());
    }

    static Map<?, ?> face(Map<String, Object> all, String key) { return (Map<?, ?>) all.get(key); }

    static Map<?, ?> urgent(List<Commute> commutes, Snapshot data, long now) {
        return face(Card.all(commutes, data == null ? new HashMap<Integer, Snapshot>() : Collections.singletonMap(0, data), NONE, now, LogicTest.ZONE), "urgent");
    }

    static void is(Map<?, ?> face, String... pairs) {
        for (int i = 0; i < pairs.length; i += 2) assert pairs[i + 1].equals(face.get(pairs[i])) : pairs[i] + ": " + face;
    }

    /** 2 November 2026 is a Monday. */
    static void openings() {
        Schedule weekdays = Schedule.parse("Mon–Fri", "06:45-08:15");
        Schedule.Opening o = weekdays.next(LogicTest.at(2, 6, 0), LogicTest.ZONE);
        assert o.daysAhead == 0 && o.start == 6 * 60 + 45;
        assert weekdays.next(LogicTest.at(2, 7, 0), LogicTest.ZONE).daysAhead == 1 : "open now: the next one is tomorrow's";
        o = weekdays.next(LogicTest.at(6, 9, 0), LogicTest.ZONE);
        assert o.daysAhead == 3 && o.day == java.util.Calendar.MONDAY : "Friday after it: Monday";
        assert weekdays.next(LogicTest.at(2, 6, 45), LogicTest.ZONE).daysAhead == 1 : "in the minute it opens, the same";
        assert Schedule.parse("Monday", "06:45-08:15").next(LogicTest.at(2, 9, 0), LogicTest.ZONE).daysAhead == 7 : "a week later";
        Schedule late = Schedule.parse("Friday", "22:30-00:30");
        assert late.next(LogicTest.at(7, 0, 15), LogicTest.ZONE).daysAhead == 6 : "Friday's window still open on Saturday";
    }

    static void faces() {
        long now = LogicTest.at(2, 7, 0);
        List<Commute> work = commutes(LogicTest.row("Work", "Mon–Fri", "06:45-08:15", 5, 2, 15));
        is(urgent(work, null, now), "big", "–", "tone", "muted", "small", "waiting for departures", "note", "waiting for departures", "name", "Work", "icon", "mdi:bus");
        // Plenty of time: the departure leads.
        Snapshot plenty = new Snapshot(Arrays.asList(departure(now + 32 * MIN, null, "3"), departure(now + 47 * MIN, null, "3")), now, false);
        is(urgent(work, plenty, now), "big", "07:32", "tone", "normal", "time", "", "small", "in 32 min · pl. 3", "after", "then 07:47", "credit", "");
        // Then what to do leads.
        is(urgent(work, plenty, now + 21 * MIN), "big", "leave in 4", "tone", "primary", "time", "07:32", "away", "in 11 min", "platform", "pl. 3", "small", "pl. 3");
        is(urgent(work, plenty, now + 26 * MIN), "big", "leave now", "tone", "alert");
        // The delay, and the arrival behind the one after.
        Map<String, Object> row = swiss();
        row.put("arrival", true);
        Departure late = new Departure(now + 32 * MIN, null, 4, "3", "", now + 62 * MIN, null);
        is(urgent(commutes(row), new Snapshot(Arrays.asList(late, departure(now + 47 * MIN, null, "3")), now, false), now), "late", "+4", "after", "then 07:47 · arrives 08:02");
        // Old data: its departure and its age, no hint, delay or platform.
        Map<?, ?> old = urgent(work, new Snapshot(Arrays.asList(departure(now + 12 * MIN, 6, "3")), now - 12 * MIN, true), now);
        is(old, "big", "07:12", "tone", "muted", "late", "", "platform", "", "small", "data 12 min old");
        assert Boolean.TRUE.equals(old.get("calm")) && Boolean.FALSE.equals(urgent(work, plenty, now).get("calm"));
    }

    /** The longest of each language on the narrowest card: measured in the app, 14 letters are about 7 text sizes wide. */
    static void fits() {
        assert Card.fit("leave now") == 22 && Card.fit("07:32") == 22 && Card.fit("") == 22 : "short words keep their size";
        assert Card.fit("aujourd'hui") == 22 : "aujourd'hui";
        assert Card.fit("partez dans 3") == 18 && Card.fit("partez dans 14") == 17 && Card.fit("Aufbruch in 14") == 17 : "long ones shrink";
        assert Card.fit("a line far longer than any of them") == Card.LEAST_SIZE : "but stay legible";
    }

    static void closed() {
        List<Commute> work = commutes(LogicTest.row("Work", "Mon–Fri", "06:45-08:15", 5, 2, 15));
        is(urgent(work, null, LogicTest.at(2, 6, 0)), "big", "today", "note", "from 06:45 to 08:15", "small", "from 06:45 to 08:15", "tone", "muted");
        is(urgent(work, null, LogicTest.at(2, 9, 0)), "big", "tomorrow");
        is(urgent(work, null, LogicTest.at(6, 9, 0)), "big", "Monday");
        // In its window with its condition unmet: the next opening, not this one.
        Map<String, Object> holiday = Card.all(work, new HashMap<Integer, Snapshot>(), new HashSet<>(Arrays.asList(0)), LogicTest.at(2, 7, 0), LogicTest.ZONE);
        is(face(holiday, "urgent"), "big", "tomorrow");
    }

    static void places() {
        long now = LogicTest.at(2, 7, 0);
        List<Commute> two = commutes(LogicTest.row("Work", "Mon–Fri", "06:45-08:15", 5, 2, 15), LogicTest.row("School", "Mon–Fri", "06:45-08:15", 5, 2, 15));
        Map<Integer, Snapshot> data = new HashMap<>();
        data.put(0, new Snapshot(Arrays.asList(departure(now + 30 * MIN, null, "")), now, false));
        data.put(1, new Snapshot(Arrays.asList(departure(now + 10 * MIN, null, "")), now, false));
        Map<String, Object> all = Card.all(two, data, NONE, now, LogicTest.ZONE);
        is(face(all, "urgent"), "name", "School");
        is(face(all, "first"), "name", "Work");
        is(face(all, "second"), "name", "School");
        is(face(all, "third"), "big", "–", "small", "not set up");
        // A skipped row keeps its place: Second stays Second.
        all = Card.all(commutes(LogicTest.row("Work", "Mon–Fri", "7 to 8", 5, 2, 15), LogicTest.row("School", "Mon–Fri", "06:45-08:15", 5, 2, 15)), data, NONE, now, LogicTest.ZONE);
        is(face(all, "first"), "small", "not set up");
        is(face(all, "second"), "name", "School");
        // None open: the one that opens soonest, wherever it is in the list.
        all = Card.all(commutes(LogicTest.row("Work", "Mon–Fri", "16:00-17:00", 5, 2, 15), LogicTest.row("School", "Mon–Fri", "12:00-13:00", 5, 2, 15)), data, NONE, now, LogicTest.ZONE);
        is(face(all, "urgent"), "name", "School", "note", "from 12:00 to 13:00");
        is(face(Card.all(new ArrayList<Commute>(), data, NONE, now, LogicTest.ZONE), "urgent"), "big", "–", "small", Words.now().noCommutes);
    }

    static void cancelled() {
        long now = LogicTest.at(2, 7, 0);
        List<Commute> work = commutes(LogicTest.row("Work", "Mon–Fri", "06:45-08:15", 5, 2, 15));
        Departure gone = departure(now + 2 * MIN, null, ""), out = departure(now + 12 * MIN, null, "3"), runs = departure(now + 27 * MIN, null, "5"), after = departure(now + 42 * MIN, null, "");
        is(urgent(work, new Snapshot(Arrays.asList(runs), Arrays.asList(gone, out, after), now, false), now), "big", "07:27", "cancelled", "07:12 cancelled");
        assert Line.of(work.get(0), new Snapshot(Arrays.asList(runs), Arrays.asList(out), now, false), now, LogicTest.ZONE).time.equals("07:27") : "the bar goes on as before";
        is(urgent(work, new Snapshot(Arrays.asList(runs), Arrays.asList(gone), now, false), now), "cancelled", "");
        is(urgent(work, new Snapshot(Arrays.asList(runs), Arrays.asList(after), now, false), now), "cancelled", "");
        is(urgent(work, new Snapshot(Arrays.asList(runs), Arrays.asList(out), now - 12 * MIN, true), now), "cancelled", "");
        is(urgent(work, new Snapshot(Arrays.asList(departure(now + 12 * MIN, null, "3")), Arrays.asList(out), now, false), now), "cancelled", "");
        // A late train still runs at the cancelled time, behind the one shown: 07:12 isn't cancelled.
        is(urgent(work, new Snapshot(Arrays.asList(runs, departure(now + 12 * MIN, 30, "3")), Arrays.asList(out), now, false), now), "big", "07:27", "cancelled", "");
        is(urgent(work, new Snapshot(new ArrayList<Departure>(), Arrays.asList(out), now, false), now), "big", "–", "note", "no departure in reach", "cancelled", "07:12 cancelled");

        // The networks that mark them, from the answers their own tests use; the Swiss one has no mark.
        List<Departure> rail = new IrailNetwork().cancelled(IrailTest.CONNECTIONS, DirectSourceTest.NONE);
        assert rail.size() == 1 && rail.get(0).planned == 1796377920000L : rail.size();
        assert new IrailNetwork().cancelled(IrailTest.CONNECTIONS, Arrays.asList("IC 1510")).isEmpty() : "only the wanted lines";
        List<Departure> norway = new EnturNetwork().cancelled(EnturTest.TRIPS, DirectSourceTest.NONE);
        assert norway.size() == 1 && norway.get(0).line.equals("F6") && norway.get(0).planned == 1796389320000L : norway.size();
    }

    static void languages() {
        Locale before = Locale.getDefault();
        List<Commute> work = commutes(LogicTest.row("Work", "Mon–Fri", "06:45-08:15", 5, 2, 15));
        long now = LogicTest.at(2, 7, 0);
        Snapshot data = new Snapshot(Arrays.asList(departure(now + 27 * MIN, null, "")), Arrays.asList(departure(now + 12 * MIN, null, "")), now, false);
        String[][] all = {
            {"en", "tomorrow", "Monday", "from 06:45 to 08:15", "07:12 cancelled"},
            {"fr", "demain", "lundi", "de 06:45 à 08:15", "07:12 supprimé"},
            {"de", "morgen", "Montag", "von 06:45 bis 08:15", "07:12 fällt aus"},
            {"it", "domani", "lunedì", "dalle 06:45 alle 08:15", "07:12 soppresso"},
            // Any other language reads English throughout, the day's name too.
            {"es", "tomorrow", "Monday", "from 06:45 to 08:15", "07:12 cancelled"},
        };
        try {
            for (String[] w : all) {
                Locale.setDefault(new Locale(w[0], "CH"));
                is(urgent(work, null, LogicTest.at(2, 9, 0)), "big", w[1], "note", w[3]);
                is(urgent(work, null, LogicTest.at(6, 9, 0)), "big", w[2]);
                is(urgent(work, data, now), "cancelled", w[4]);
            }
        } finally {
            Locale.setDefault(before);
        }
    }

    static Map<String, Object> swiss() {
        Map<String, Object> row = LogicTest.row("Work", "Mon–Fri", "07:00-08:00", 5, 2, 15);
        row.put("source", Commute.SWISS);
        row.put("from", DirectSourceTest.BERN);
        row.put("to", DirectSourceTest.ZURICH);
        return row;
    }

    static void published() {
        CommuteBarTest.Clock clock = new CommuteBarTest.Clock();
        clock.now = LogicTest.at(2, 6, 0);
        CommuteBarTest.Host host = new CommuteBarTest.Host();
        CommuteBarPlugin plugin = new CommuteBarPlugin(clock, false);
        plugin.start(host, CommuteBarTest.settings());
        assert host.cards.size() == 1 && host.subscribed.contains("dashboard.cards") : host.cards.size();
        for (int i = 0; i < 5; i++) { clock.now += 1_000L; plugin.tick(); }
        assert host.cards.size() == 1 : "unchanged data isn't sent again";
        // Refused as too often: the next redraw sends it.
        host.tooOften = true;
        clock.now = LogicTest.at(2, 7, 30);
        plugin.tick();
        assert host.cards.size() == 1;
        host.tooOften = false;
        plugin.tick();
        assert host.cards.size() == 2;
        is(face(host.cards.get(1), "urgent"), "small", "waiting for departures");
        // A new session has no data yet, so it is sent again.
        plugin.stop();
        plugin.start(host, CommuteBarTest.settings());
        assert host.cards.size() == 3;
    }

    /** With the bar off, departures are asked for only while a card shows. */
    static void off() {
        CommuteBarTest.Clock clock = new CommuteBarTest.Clock();
        long at = clock.now = LogicTest.at(2, 7, 30);
        DirectSourceTest.Http http = new DirectSourceTest.Http();
        http.answers.put("connections", DirectSourceTest.connections(at + 12 * MIN, at + 27 * MIN));
        CommuteBarTest.Host host = new CommuteBarTest.Host();
        CommuteBarPlugin plugin = new CommuteBarPlugin(clock, false, http, Runnable::run);
        Map<String, Object> settings = CommuteBarTest.settings("barForm", "Off");
        settings.put("commutes", Arrays.asList(swiss()));
        plugin.start(host, settings);
        for (int i = 0; i < 5; i++) { plugin.tick(); clock.now += MIN; }
        assert http.count("connections") == 0 && host.shown.isEmpty() : "no bar, no card: nothing asked";
        assert host.insets == null || Arrays.equals(host.insets, new int[4]) : Arrays.toString(host.insets);
        assert host.tile.equals("|Waiting for the bar or a card to show") && !host.statusError && host.status.contains("The bar is off") : host.tile + host.status;
        plugin.execute("show", new HashMap<String, Object>());
        assert host.shown.isEmpty() : "Show doesn't bring it back";

        clock.now = at;
        plugin.onEvent("ks.dashboard.cards", CommuteBarTest.payload("shown", 1));
        assert http.count("connections") == 1 && host.shown.isEmpty() : "a card on screen: asked at once";
        plugin.tick();
        assert "07:42".equals(face(host.cards.get(host.cards.size() - 1), "urgent").get("time")) : host.cards.get(host.cards.size() - 1);
        plugin.onEvent("ks.dashboard.cards", CommuteBarTest.payload("shown", 0));
        for (int i = 0; i < 5; i++) { clock.now += MIN; plugin.tick(); }
        assert http.count("connections") == 1 : "gone from the screen: no more";
        plugin.stop();

        // A card already on screen when the plugin starts is asked about, as no event tells of it.
        clock.now = at;
        host.cardsShown = 1;
        plugin = new CommuteBarPlugin(clock, false, http, Runnable::run);
        plugin.start(host, settings);
        assert http.count("connections") == 2 : http.count("connections");
        plugin.stop();

        // With the bar on, a card changes nothing about when it asks.
        host.cardsShown = 0;
        settings.put("barForm", "Always expanded");
        plugin = new CommuteBarPlugin(clock, false, http, Runnable::run);
        plugin.start(host, settings);
        assert http.count("connections") == 3 && host.shown.containsKey("bar");
        plugin.stop();
    }

    /** From Entur's answer to the card, through the whole plugin: the cancelled departure and the credit. */
    static void entur() {
        CommuteBarTest.Clock clock = new CommuteBarTest.Clock();
        // 13:42 in Oslo: of the answer's trips only the cancelled 14:02 is still to come.
        clock.now = 1796389320000L - 20 * MIN;
        EnturTest.Http http = new EnturTest.Http();
        CommuteBarTest.Host host = new CommuteBarTest.Host();
        CommuteBarPlugin plugin = new CommuteBarPlugin(clock, false, http, Runnable::run);
        Map<String, Object> row = LogicTest.row("Work", "Every day", "13:00-15:00", 5, 2, 15);
        row.put("source", EnturNetwork.NAME);
        row.put("from", "Fjellby stasjon");
        row.put("to", "Fjellby");
        Map<String, Object> settings = CommuteBarTest.settings("barForm", "Off");
        settings.put("commutes", Arrays.asList(row));
        plugin.start(host, settings);
        assert http.posted.isEmpty() : "no card: nothing asked";
        plugin.onEvent("ks.dashboard.cards", CommuteBarTest.payload("shown", 1));
        assert http.posted.size() == 1 : http.posted.size();
        is(face(host.cards.get(host.cards.size() - 1), "urgent"), "big", "–", "cancelled", "14:02 cancelled", "credit", "Data from Entur");
        plugin.stop();
    }

    /** How many cards show: the event beats a late answer, and neither outlives the session. */
    static void cardCount() {
        CommuteBarTest.Clock clock = new CommuteBarTest.Clock();
        long at = clock.now = LogicTest.at(2, 7, 30);
        DirectSourceTest.Http http = new DirectSourceTest.Http();
        http.answers.put("connections", DirectSourceTest.connections(at + 12 * MIN, at + 27 * MIN));
        final List<PluginHost.CommandCallback> waiting = new ArrayList<>();
        CommuteBarTest.Host slow = new CommuteBarTest.Host() {
            @Override public void executeCommand(String command, Map<String, Object> arguments, CommandCallback callback) { if (command.equals("getCardState")) waiting.add(callback); }
        };
        Map<String, Object> settings = CommuteBarTest.settings("barForm", "Off");
        settings.put("commutes", Arrays.asList(swiss()));
        CommuteBarPlugin plugin = new CommuteBarPlugin(clock, false, http, Runnable::run);
        plugin.start(slow, settings);
        plugin.onEvent("ks.dashboard.cards", CommuteBarTest.payload("shown", 0));
        waiting.get(0).onResult(true, CommuteBarTest.payload("shown", 1), null);
        plugin.tick();
        assert http.count("connections") == 0 : "the event said none, after the question was asked";

        // The next session hears of its cards anew: what the last event said doesn't silence the answer.
        plugin.stop();
        plugin.start(slow, settings);
        waiting.get(1).onResult(true, CommuteBarTest.payload("shown", 1), null);
        assert http.count("connections") == 1 : http.count("connections");

        // Nor does the last count: until the answer comes, no card shows.
        plugin.stop();
        clock.now = at + 10 * MIN;
        plugin.start(slow, settings);
        plugin.tick();
        assert http.count("connections") == 1 : "the last session's card is gone";

        // A failed search is in the status while a card shows, and not once nobody is asking.
        http.answers.put("connections", 500);
        plugin.onEvent("ks.dashboard.cards", CommuteBarTest.payload("shown", 1));
        assert slow.statusError && slow.status.contains("No departures now") : slow.status;
        plugin.onEvent("ks.dashboard.cards", CommuteBarTest.payload("shown", 0));
        assert !slow.statusError && !slow.status.contains("No departures now") : slow.status;
        plugin.stop();
    }

    /** With the bar off, a card on screen has Home Assistant fetch every departure's delay, as the expanded bar does. */
    static void homeAssistant() {
        CommuteBarTest.Clock clock = new CommuteBarTest.Clock();
        long at = clock.now = LogicTest.at(2, 7, 30);
        CommuteBarTest.HaHost host = new CommuteBarTest.HaHost();
        host.ha.entities.put(HaSourceTest.SENSOR, HaSourceTest.entry("Bern Zürich_departure"));
        host.ha.entities.put("sensor.bern_zurich_departure_1", HaSourceTest.entry("Bern Zürich_departure1"));
        host.ha.serviceResult = new HashMap<String, Object>();
        Map<String, Object> row = LogicTest.row("Work", "Mon–Fri", "07:00-08:00", 5, 2, 15);
        row.put("haConnection", HaSourceTest.SENSOR);
        Map<String, Object> settings = CommuteBarTest.settings("barForm", "Off");
        settings.put("commutes", Arrays.asList(row));
        CommuteBarPlugin plugin = new CommuteBarPlugin(clock, false);
        plugin.start(host, settings);
        // Two in reach: the sensors alone would do.
        plugin.onEvent("ks.ha.entity." + HaSourceTest.SENSOR, HaSourceTest.state(HaSourceTest.iso(at + 12 * MIN)));
        plugin.onEvent("ks.ha.entity.sensor.bern_zurich_departure_1", HaSourceTest.state(HaSourceTest.iso(at + 27 * MIN)));
        clock.now += 3 * MIN;
        plugin.tick();
        int before = host.services;
        clock.now += 3 * MIN;
        plugin.tick();
        assert host.services == before : "no card: " + host.services;
        plugin.onEvent("ks.dashboard.cards", CommuteBarTest.payload("shown", 1));
        assert host.services == before + 1 : "a card shows: " + host.services;
        plugin.stop();
    }
}
