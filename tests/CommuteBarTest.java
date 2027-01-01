// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import me.jxl.kiosk.plugins.OverlayFactory;
import me.jxl.kiosk.plugins.OverlaySpec;
import me.jxl.kiosk.plugins.PluginHost;

/** What the plugin asks Kiosk Satellite for, on a clock the test moves. Drawing the bar needs a device. */
public final class CommuteBarTest {
    static class Host implements PluginHost {
        final List<Map<String, Object>> updates = new ArrayList<>();
        @Override public void updateSettings(Map<String, Object> values) { updates.add(values); }
        final Map<String, OverlaySpec> shown = new LinkedHashMap<>();
        final List<String> calls = new ArrayList<>();
        final List<String> subscribed = new ArrayList<>();
        final List<String> actions = new ArrayList<>();
        int[] insets;
        boolean older;
        String status;
        boolean statusError;
        /** Events this host refuses as unknown, as a host older than the event does. */
        final java.util.Set<String> unknown = new java.util.HashSet<>();
        public void subscribe(String event) {
            if (unknown.contains(event)) throw new IllegalArgumentException("Unknown KS event");
            subscribed.add(event);
        }
        public void showOverlay(String key, OverlaySpec spec, OverlayFactory factory) {
            if (older) throw new UnsupportedOperationException("Native overlays are unavailable");
            assert factory != null;
            shown.put(key, spec); calls.add("show " + key);
        }
        public void hideOverlay(String key) { shown.remove(key); calls.add("hide " + key); }
        public void setContentInsets(int left, int top, int right, int bottom) {
            insets = new int[] {left, top, right, bottom}; calls.add("insets " + Arrays.toString(insets));
        }
        public void runAction(String setting, CommandCallback callback) { actions.add(setting); callback.onResult(true, null, null); }
        public void status(String message, boolean error) { status = message; statusError = error; calls.add("status"); }
        // What the bar tells the kiosk, recorded apart from calls.
        final Map<String, String> texts = new LinkedHashMap<>();
        final List<String> published = new ArrayList<>();
        Boolean leaving;
        int triggers;
        String tile;
        public void publishTextSensor(String key, String name, String state) { texts.put(key, state); published.add(key + "=" + state); }
        public void removeTextSensor(String key) { texts.remove(key); published.add("-" + key); }
        public void publishBinarySensor(String key, String name, String deviceClass, Boolean state) {
            assert key.equals("leave_now") && deviceClass.equals("");
            leaving = state; published.add(key + "=" + state);
        }
        public void fireTrigger(String id) { assert id.equals("leaveNow"); triggers++; }
        public void publishStatusTile(String key, String title, String level, String text) {
            assert key.equals("commute_bar") && title.equals("Commute Bar") && text.length() <= 80;
            tile = level + "|" + text; published.add("tile " + tile);
        }
        // The dashboard card: what was published, and how many show.
        final List<Map<String, Object>> cards = new ArrayList<>();
        boolean tooOften;
        int cardsShown;
        // What getNavigationView answers, at once or when the test says so, or how it refuses.
        Map<String, Object> onScreen = view("dashboard", null);
        boolean holdView;
        CommandCallback heldView;
        RuntimeException viewError;
        @Override public void publishCardData(String key, Map<String, Object> value) {
            assert key.equals(Card.DATA);
            if (tooOften) throw new IllegalStateException("Too many card data changes");
            cards.add(value);
        }
        @Override public void executeCommand(String command, Map<String, Object> arguments, CommandCallback callback) {
            if (command.equals("getNavigationView")) {
                if (viewError != null) throw viewError;
                if (holdView) heldView = callback;
                else callback.onResult(onScreen != null, onScreen, null);
                return;
            }
            assert command.equals("getCardState") : command;
            callback.onResult(true, payload("shown", cardsShown), null);
        }
        public void showWindow(String title, String message, String buttonLabel) { throw new AssertionError("no window"); }
        public void hideWindow() {}
        public void log(String message) {}
    }

    /** A host with Home Assistant behind it: the registry and the service answer as HaSourceTest's host does. */
    static class HaHost extends Host {
        final HaSourceTest.Host ha = new HaSourceTest.Host();
        int services;
        @Override public void haCall(Map<String, Object> message, CommandCallback callback) {
            if ("call_service".equals(message.get("type"))) services++;
            ha.haCall(message, callback);
        }
        @Override public void executeCommand(String command, Map<String, Object> arguments, CommandCallback callback) {
            if (command.equals("getCardState") || command.equals("getNavigationView")) super.executeCommand(command, arguments, callback);
            else ha.executeCommand(command, arguments, callback);
        }
    }

    static final class Clock implements CommuteBarPlugin.Clock {
        long now;
        public long now() { return now; }
        public TimeZone zone() { return LogicTest.ZONE; }
    }

    static Map<String, Object> settings(Object... pairs) {
        Map<String, Object> s = new HashMap<>();
        s.put("commutes", Arrays.asList(LogicTest.row("Work", "Mon–Fri", "07:00-08:00", 5, 2, 15)));
        for (int i = 0; i < pairs.length; i += 2) s.put((String) pairs[i], pairs[i + 1]);
        return s;
    }

    static Map<String, Object> payload(String key, Object value) {
        Map<String, Object> p = new HashMap<>();
        p.put(key, value);
        return p;
    }

    /**
     * The request budget (proposal §4): fetch_connections only inside a
     * window, with the screen on and the condition met. The walk is long, so
     * one departure is in reach and HaSource would ask whenever it is allowed to.
     */
    static void budget() {
        Clock clock = new Clock();
        clock.now = LogicTest.at(2, 6, 0);
        HaHost host = new HaHost();
        host.ha.entities.put(HaSourceTest.SENSOR, HaSourceTest.entry("Bern Zürich_departure"));
        host.ha.entities.put("sensor.bern_zurich_departure_1", HaSourceTest.entry("Bern Zürich_departure1"));
        host.ha.serviceResult = new HashMap<String, Object>();
        CommuteBarPlugin plugin = new CommuteBarPlugin(clock, false);
        Map<String, Object> row = LogicTest.row("Work", "Mon–Fri", "07:00-08:00", 15, 2, 15);
        row.put("haConnection", HaSourceTest.SENSOR);
        row.put("condition", "binary_sensor.workday");
        row.put("conditionState", "on");
        Map<String, Object> s = settings("barForm", "Always expanded");
        s.put("commutes", Arrays.asList(row));
        plugin.start(host, s);
        Map<String, Object> on = HaSourceTest.state("on");
        plugin.onEvent("ks.ha.entity.binary_sensor.workday", on);
        long at = LogicTest.at(2, 7, 30);
        plugin.onEvent("ks.ha.entity." + HaSourceTest.SENSOR, HaSourceTest.state(HaSourceTest.iso(at + 10 * 60_000L)));
        plugin.onEvent("ks.ha.entity.sensor.bern_zurich_departure_1", HaSourceTest.state(HaSourceTest.iso(at + 40 * 60_000L)));

        // Outside the window: none, however often it redraws.
        for (int i = 0; i < 5; i++) { plugin.tick(); clock.now += 3 * 60_000L; }
        assert host.services == 0 : "outside the window: " + host.services;

        // In the window with the screen off: none.
        clock.now = at;
        plugin.onEvent("ks.screen.state", payload("on", false));
        for (int i = 0; i < 3; i++) { plugin.tick(); clock.now += 3 * 60_000L; }
        assert host.services == 0 : "screen off: " + host.services;

        // Screen on, but a holiday: none.
        clock.now = at;
        plugin.onEvent("ks.ha.entity.binary_sensor.workday", HaSourceTest.state("off"));
        plugin.onEvent("ks.screen.state", payload("on", true));
        for (int i = 0; i < 3; i++) { plugin.tick(); clock.now += 3 * 60_000L; }
        assert host.services == 0 : "condition unmet: " + host.services;

        // A workday, in the window, screen on: one, and no second within two minutes.
        clock.now = at;
        plugin.onEvent("ks.ha.entity.binary_sensor.workday", HaSourceTest.state("on"));
        for (int i = 0; i < 10; i++) { plugin.tick(); clock.now += 10_000L; }
        assert host.services == 1 : "inside the window: " + host.services;
    }

    /**
     * Between two fetch_connections answers the line never falls back to the sensors, which here don't
     * know the train's delay: the answer in hand counts until the next one is there. Ticked every
     * second over six calls, each answered four seconds later. One departure, one trigger.
     */
    static void betweenAnswers() {
        Clock clock = new Clock();
        long at = LogicTest.at(2, 7, 30);
        clock.now = at;
        List<Runnable> waiting = new ArrayList<>();
        HaHost host = new HaHost() {
            @Override public void haCall(Map<String, Object> message, CommandCallback callback) {
                if (!"call_service".equals(message.get("type"))) { super.haCall(message, callback); return; }
                super.haCall(message, (ok, data, error) -> waiting.add(() -> callback.onResult(ok, data, error)));
            }
        };
        host.ha.entities.put(HaSourceTest.SENSOR, HaSourceTest.entry("Bern Zürich_departure"));
        host.ha.entities.put("sensor.bern_zurich_departure_1", HaSourceTest.entry("Bern Zürich_departure1"));
        Map<String, Object> first = payload("departure", HaSourceTest.iso(at + 12 * 60_000L)), second = payload("departure", HaSourceTest.iso(at + 27 * 60_000L));
        first.put("delay", 5);
        host.ha.serviceResult = payload("response", payload("connections", Arrays.asList(first, second)));
        CommuteBarPlugin plugin = new CommuteBarPlugin(clock, false);
        Map<String, Object> row = LogicTest.row("Work", "Mon–Fri", "07:00-08:00", 5, 2, 15);
        row.put("haConnection", HaSourceTest.SENSOR);
        Map<String, Object> s = settings("barForm", "Always expanded");
        s.put("commutes", Arrays.asList(row));
        plugin.start(host, s);
        plugin.onEvent("ks.ha.entity." + HaSourceTest.SENSOR, HaSourceTest.state(HaSourceTest.iso(at + 12 * 60_000L)));
        plugin.onEvent("ks.ha.entity.sensor.bern_zurich_departure_1", HaSourceTest.state(HaSourceTest.iso(at + 27 * 60_000L)));
        assert host.services == 1 && host.texts.get("next_1").startsWith("07:42 · in") : host.services + " " + host.texts;

        int answered = -1;
        long asked = clock.now;
        for (int i = 0; i <= 10 * 60 + 30; i++) {
            clock.now = at + i * 1_000L;
            if (!waiting.isEmpty() && clock.now - asked >= 4_000L) {
                waiting.remove(0).run();
                if (answered < 0) answered = host.published.size() - 1;
            }
            boolean idle = waiting.isEmpty();
            plugin.tick();
            if (idle && !waiting.isEmpty()) asked = clock.now;
        }
        assert host.services == 6 : "a call every two minutes: " + host.services;
        List<String> since = host.published.subList(answered, host.published.size());
        for (String said : since) {
            assert !said.startsWith("next_1=") || said.startsWith("next_1=07:42 · +5 · ") : "without the delay between two answers: " + since;
        }
        assert Boolean.TRUE.equals(host.leaving) && host.triggers == 1 : host.leaving + ", triggers: " + host.triggers;
    }

    /** A tick that throws, an Error too, isn't the last one: the ticker goes on, and says it once. */
    static void ticker() throws Exception {
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean failing = new java.util.concurrent.atomic.AtomicBoolean();
        List<String> logs = java.util.Collections.synchronizedList(new ArrayList<String>());
        Host host = new Host() { @Override public void log(String message) { logs.add(message); } };
        CommuteBarPlugin plugin = new CommuteBarPlugin(new CommuteBarPlugin.Clock() {
            public long now() {
                asked.incrementAndGet();
                if (failing.get()) throw new OutOfMemoryError("test");
                return LogicTest.at(2, 6, 0);
            }
            public TimeZone zone() { return LogicTest.ZONE; }
        }, true);
        plugin.start(host, settings());
        failing.set(true);
        int before = asked.get();
        for (int i = 0; i < 100 && asked.get() < before + 2; i++) Thread.sleep(100);
        assert asked.get() >= before + 2 : "a second tick after one that threw";
        plugin.stop();
        assert logs.size() == 1 && logs.get(0).contains("OutOfMemoryError") : logs;
    }

    /** The same failure is said once while a session lasts, and again in the next one. */
    static void failuresPerSession() {
        List<String> logs = new ArrayList<>();
        Host host = new Host() { @Override public void log(String message) { logs.add(message); } };
        Clock clock = new Clock();
        clock.now = LogicTest.at(2, 6, 0);
        CommuteBarPlugin plugin = new CommuteBarPlugin(clock, false);
        Runnable failing = () -> { throw new OutOfMemoryError("test"); };
        plugin.start(host, settings());
        plugin.guarded(failing);
        plugin.guarded(failing);
        assert logs.size() == 1 && logs.get(0).contains("OutOfMemoryError") : logs;
        plugin.stop();
        plugin.start(host, settings());
        plugin.guarded(failing);
        assert logs.size() == 2 && logs.get(1).equals(logs.get(0)) : "said again in the next session: " + logs;
    }

    /** What a tap throws stays in it, on a line and on the tab: the main thread is all of Kiosk Satellite's. */
    static void taps() {
        List<String> logs = new ArrayList<>();
        boolean[] failing = {false};
        Host host = new Host() {
            @Override public void log(String message) { logs.add(message); }
            @Override public void runAction(String setting, CommandCallback callback) {
                if (failing[0]) throw new OutOfMemoryError("action");
                super.runAction(setting, callback);
            }
        };
        CommuteBarPlugin plugin = new CommuteBarPlugin(new CommuteBarPlugin.Clock() {
            public long now() {
                if (failing[0]) throw new OutOfMemoryError("tab");
                return LogicTest.at(2, 7, 30);
            }
            public TimeZone zone() { return LogicTest.ZONE; }
        }, false);
        Map<String, Object> row = LogicTest.row("Work", "Mon–Fri", "07:00-08:00", 5, 2, 15);
        row.put("tap", payload("command", "refresh"));
        Commute commute = Commute.parse(Arrays.asList(row), new ArrayList<String>()).get(0);
        plugin.start(host, settings());
        plugin.clicked(commute, false);
        assert host.actions.equals(Arrays.asList("commutes.0.tap")) && logs.isEmpty() : host.actions + " " + logs;
        failing[0] = true;
        plugin.clicked(commute, false);
        plugin.clicked(commute, true);
        assert logs.size() == 2 && logs.get(0).contains("action") && logs.get(1).contains("tab") : logs;
    }

    /** The direct source's budget: requests only inside a window, with the screen on and the network up. */
    static void directBudget() {
        Clock clock = new Clock();
        clock.now = LogicTest.at(2, 6, 0);
        DirectSourceTest.Http http = new DirectSourceTest.Http();
        Host host = new Host();
        CommuteBarPlugin plugin = new CommuteBarPlugin(clock, false, http, Runnable::run);
        Map<String, Object> row = LogicTest.row("Work", "Mon–Fri", "07:00-08:00", 5, 2, 15);
        row.put("source", Commute.SWISS);
        row.put("from", DirectSourceTest.BERN);
        row.put("to", DirectSourceTest.ZURICH);
        Map<String, Object> s = settings("barForm", "Always expanded");
        s.put("commutes", Arrays.asList(row));
        plugin.start(host, s);
        long at = LogicTest.at(2, 7, 30);
        http.answers.put("connections", DirectSourceTest.connections(at + 12 * 60_000L, at + 27 * 60_000L));

        // A commute's status: the stations it found, whatever the hour.
        assert http.count("locations") == 2 && host.status.equals("Work: Bern \u2192 Zürich HB, found on Swiss open transport. Mon–Fri, 07:00-08:00.\nThe bar is empty now: no commute is in its window.") && !host.statusError : host.status;
        int statuses = java.util.Collections.frequency(host.calls, "status");
        for (int i = 0; i < 20; i++) { plugin.tick(); clock.now += 60_000L; }
        assert java.util.Collections.frequency(host.calls, "status") == statuses : "an unchanged status isn't sent again";
        assert http.count("connections") == 0 : "outside the window: " + http.count("connections");
        clock.now = at;
        plugin.onEvent("ks.screen.state", payload("on", false));
        for (int i = 0; i < 5; i++) { plugin.tick(); clock.now += 60_000L; }
        assert http.count("connections") == 0 : "screen off";
        plugin.onEvent("ks.device.network", payload("up", false));
        plugin.onEvent("ks.screen.state", payload("on", true));
        for (int i = 0; i < 5; i++) { plugin.tick(); clock.now += 60_000L; }
        assert http.count("connections") == 0 : "offline";
        // Back online, in the window: one request at once, then once a minute while leaving is
        // within 20 minutes (the 07:57 is in reach, leaving at 07:50).
        plugin.onEvent("ks.device.network", payload("up", true));
        assert http.count("connections") == 1;
        for (int i = 0; i < 120; i++) { plugin.tick(); clock.now += 1_000L; }
        assert http.count("connections") == 2 : "two minutes in the window: " + http.count("connections");
        assert host.shown.containsKey("bar");

        // A name that finds nothing shows as an error, beside a skipped row, and clears once it's fixed.
        http.answers.put("locations", "{\"stations\":[]}");
        Map<String, Object> typo = LogicTest.row("School", "Mon–Fri", "07:00-08:00", 5, 2, 15);
        typo.put("source", Commute.SWISS);
        typo.put("from", "Brrnxq");
        typo.put("to", DirectSourceTest.ZURICH);
        s.put("commutes", Arrays.asList(row, typo, LogicTest.row("Late", "Mon–Fri", "7 to 8", 5, 2, 15)));
        plugin.configure(s);
        assert host.statusError && host.status.equals("Skipped, Late: the window \"7 to 8\" isn't HH:MM-HH:MM.\n"
            + "Work: Bern \u2192 Zürich HB, found on Swiss open transport. Mon–Fri, 07:00-08:00.\nSchool: no station found for \"Brrnxq\". Mon–Fri, 07:00-08:00.") : host.status;
        s.put("commutes", Arrays.asList(row));
        plugin.configure(s);
        assert !host.statusError && host.status.equals("Work: Bern \u2192 Zürich HB, found on Swiss open transport. Mon–Fri, 07:00-08:00.") : host.status;
        // A failure shows while the window is open. Once it's over nothing asks again, so the failure isn't kept up.
        http.answers.put("connections", 500);
        clock.now = LogicTest.at(2, 7, 58);
        plugin.tick();
        assert host.statusError && host.status.contains("No departures now: the transport API didn't answer.") : host.status;
        // The window over, the status says so without a save.
        clock.now = LogicTest.at(2, 9, 0);
        plugin.tick();
        assert !host.statusError && host.status.equals("Work: Bern \u2192 Zürich HB, found on Swiss open transport. Mon–Fri, 07:00-08:00.\nThe bar is empty now: no commute is in its window.") : host.status;
    }

    /** Lookups on their own thread, as on a device: only a tick carries their answers to the status, and retries them. */
    static void lookupsAfterConfigure() {
        Clock clock = new Clock();
        clock.now = LogicTest.at(2, 6, 0);
        DirectSourceTest.Http http = new DirectSourceTest.Http();
        Host host = new Host();
        List<Runnable> queued = new ArrayList<>();
        CommuteBarPlugin plugin = new CommuteBarPlugin(clock, false, http, queued::add);
        Map<String, Object> row = LogicTest.row("Work", "Mon–Fri", "07:00-08:00", 5, 2, 15);
        row.put("source", Commute.SWISS);
        row.put("from", "Bernn");
        row.put("to", DirectSourceTest.ZURICH);
        Map<String, Object> s = settings("barForm", "Always expanded");
        s.put("commutes", Arrays.asList(row));
        http.answers.put("locations", new java.io.IOException("timeout"));
        plugin.start(host, s);
        assert queued.size() == 2 && host.status.startsWith("Work: looking up the stations. Mon–Fri, 07:00-08:00.") && !host.statusError : host.status;
        List<Runnable> first = new ArrayList<>(queued);
        queued.clear();
        for (Runnable r : first) r.run();
        plugin.tick();
        assert host.status.startsWith("Work: stations not checked yet, the transport API didn't answer. Mon–Fri") && host.statusError : host.status;
        assert queued.isEmpty() : "two minutes first";

        // tick is what retries, outside a window too. A name that found something shows as the API spelt it.
        http.answers.remove("locations");
        clock.now += 2 * 60_000L;
        plugin.tick();
        assert queued.size() == 2 : "retried: " + queued.size();
        for (Runnable r : new ArrayList<>(queued)) r.run();
        plugin.tick();
        assert host.status.startsWith("Work: Bern \u2192 Zürich HB, found on Swiss open transport. Mon–Fri") && !host.statusError : host.status;

        // A status is sent again after a stop and start, which a new session needs.
        plugin.stop();
        host.status = null;
        plugin.start(host, s);
        assert host.status != null && host.status.startsWith("Work: Bern \u2192 Zürich HB, found on Swiss open transport. Mon–Fri") : host.status;

        // The host takes 1000 characters.
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < 1100; i++) name.append('n');
        row.put("name", name.toString());
        plugin.configure(s);
        assert host.status.length() == 1000 : host.status.length();
    }

    /** The readings, the trigger, the tile and the commands. */
    static void outputs() {
        Clock clock = new Clock();
        clock.now = LogicTest.at(2, 6, 0);
        DirectSourceTest.Http http = new DirectSourceTest.Http();
        Host host = new Host();
        CommuteBarPlugin plugin = new CommuteBarPlugin(clock, false, http, Runnable::run);
        Map<String, Object> row = LogicTest.row("Work", "Mon–Fri", "07:00-08:00", 5, 2, 15);
        row.put("source", Commute.SWISS);
        row.put("from", DirectSourceTest.BERN);
        row.put("to", DirectSourceTest.ZURICH);
        Map<String, Object> s = settings("barForm", "Always expanded");
        s.put("commutes", Arrays.asList(row));
        plugin.start(host, s);

        // Outside the window: the commute's reading is empty, leave_now off, the tile grey.
        assert "".equals(host.texts.get("next_1")) && Boolean.FALSE.equals(host.leaving);
        assert host.tile.equals("|Waiting for a commute's window") : host.tile;
        int quiet = host.published.size();
        plugin.tick();
        plugin.tick();
        assert host.published.size() == quiet : "unchanged readings aren't published again: " + host.published.subList(quiet, host.published.size());

        // In the window, before an answer: amber.
        long at = LogicTest.at(2, 7, 30);
        clock.now = at;
        http.answers.put("connections", "{\"connections\":[]}");
        plugin.tick();
        // The tile is worked out before the first request goes, so it said "waiting"; the answer
        // redraws within the same tick, and an empty answer is an answer.
        assert host.published.contains("tile warn|Work: waiting for departures") : host.published;
        assert host.tile.equals("on|1 commute, up to date") : host.tile;
        http.answers.put("connections", DirectSourceTest.connections(at + 11 * 60_000L, at + 26 * 60_000L));

        // A refresh a minute later (not sooner: that's its floor). Leaving for the 07:41 is at 07:34:
        // "leave in 3", then "leave now" turns the sensor on and fires the trigger once.
        clock.now = at + 60_000L;
        plugin.execute("refresh", new HashMap<String, Object>());
        assert host.texts.get("next_1").equals("07:41 · in 10 min · leave in 3 · pl. 9A · then 07:56") : host.texts.get("next_1");
        assert Boolean.FALSE.equals(host.leaving) && host.triggers == 0 && host.tile.equals("on|1 commute, up to date") : host.tile;
        clock.now = at + 4 * 60_000L;
        plugin.tick();
        assert Boolean.TRUE.equals(host.leaving) && host.triggers == 1 : host.leaving + " " + host.triggers;
        clock.now += 30_000L;
        plugin.tick();
        assert host.triggers == 1 : "once as it turns on, not while it stays on";

        // Stale: the hint goes, so leave_now goes off, and the tile turns amber.
        http.answers.put("connections", 503);
        http.answers.put("stationboard", 503);
        clock.now = at + 8 * 60_000L;
        plugin.tick();
        assert host.texts.get("next_1").contains("data ") && Boolean.FALSE.equals(host.leaving) : host.texts.get("next_1");
        assert host.tile.startsWith("warn|Work: data ") : host.tile;

        // hide: off the screen, and back when the window has closed and opens again. show brings it back at once.
        assert host.shown.containsKey("bar");
        plugin.execute("hide", new HashMap<String, Object>());
        assert host.status.endsWith("\nHidden until the next window.") : host.status;
        assert host.shown.isEmpty();
        clock.now += 60_000L;
        plugin.tick();
        assert host.shown.isEmpty() : "stays hidden within the window";
        plugin.execute("show", new HashMap<String, Object>());
        assert host.shown.containsKey("bar");
        plugin.execute("hide", new HashMap<String, Object>());
        clock.now = LogicTest.at(2, 8, 30);
        plugin.tick();
        clock.now = LogicTest.at(3, 7, 10);
        plugin.tick();
        assert host.shown.containsKey("bar") : "the next window shows it again";
        plugin.execute("nonsense", new HashMap<String, Object>());

        // A commute removed: its reading goes too.
        Map<String, Object> none = settings("barForm", "Always expanded");
        none.put("commutes", new ArrayList<Object>());
        plugin.configure(none);
        assert !host.texts.containsKey("next_1") && host.published.contains("-next_1");
        assert host.tile.equals("|No commutes set up");
    }

    /** Outputs on its own: the trigger at start-up, renames, and the tile's 80 characters. */
    static void outputsUnit() {
        long now = LogicTest.at(2, 7, 30);
        Map<String, Object> row = LogicTest.row("Work", "Every day", "06:00-09:00", 5, 2, 15);
        List<Commute> commutes = Commute.parse(Arrays.asList(row), new ArrayList<String>());
        Commute c = commutes.get(0);
        Line leave = Line.of(c, new Snapshot(Arrays.asList(new Departure(now + 6 * 60_000L, null, null, "", "")), now, false), now, LogicTest.ZONE);
        assert leave.hintTone == Line.Tone.ALERT;

        // Starting in a "leave now" minute: the sensor is on, but a restart doesn't fire the trigger.
        Host host = new Host();
        Outputs o = new Outputs();
        o.publish(host, commutes, Arrays.asList(leave), "on", "x", now);
        assert Boolean.TRUE.equals(host.leaving) && host.triggers == 0;
        o.publish(host, commutes, new ArrayList<Line>(), "on", "x", now + 60_000L);
        o.publish(host, commutes, Arrays.asList(leave), "on", "x", now + 90_000L);
        assert host.triggers == 1 : "off for half a minute, then on, fires";
        // Off for a moment only: the sensor follows, the trigger doesn't fire a second time.
        o.publish(host, commutes, new ArrayList<Line>(), "on", "x", now + 100_000L);
        assert Boolean.FALSE.equals(host.leaving);
        o.publish(host, commutes, Arrays.asList(leave), "on", "x", now + 129_999L);
        assert Boolean.TRUE.equals(host.leaving) && host.triggers == 1 : "off for less than half a minute: " + host.triggers;
        // A clock set back while it is off doesn't hold the trigger up.
        o.publish(host, commutes, new ArrayList<Line>(), "on", "x", now + 140_000L);
        o.publish(host, commutes, Arrays.asList(leave), "on", "x", now);
        assert host.triggers == 2 : "after the clock was set back: " + host.triggers;

        // A rename reaches the sensor even when its value stays the same: empty before and after.
        o.publish(host, commutes, new ArrayList<Line>(), "on", "x", now);
        int before = host.published.size();
        Map<String, Object> renamed = LogicTest.row("Office", "Every day", "06:00-09:00", 5, 2, 15);
        o.publish(host, Commute.parse(Arrays.asList(renamed), new ArrayList<String>()), new ArrayList<Line>(), "on", "x", now);
        assert host.published.subList(before, host.published.size()).contains("next_1=") : host.published.subList(before, host.published.size());

        // The tile's text is cut to 80 characters.
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < 9; i++) name.append("Commute ").append(i).append(' ');
        Map<String, Object> longRow = LogicTest.row(name.toString(), "Every day", "06:00-09:00", 5, 2, 15);
        Commute longOne = Commute.parse(Arrays.asList(longRow), new ArrayList<String>()).get(0);
        Line stale = Line.of(longOne, new Snapshot(Arrays.asList(new Departure(now + 30 * 60_000L, null, null, "", "")), now - 10 * 60_000L, true), now, LogicTest.ZONE);
        String text = Outputs.tile(Arrays.asList(longOne), Arrays.asList(stale), false)[1];
        assert text.length() == 80 && text.endsWith("…") && text.startsWith("Commute 0") : text.length() + " " + text;
    }

    /** With an HA commute, leave_now and the reading keep going while the bar is hidden or the screen is off. */
    static void outputsWhileHidden() {
        Clock clock = new Clock();
        long at = LogicTest.at(2, 7, 30);
        clock.now = at;
        HaHost host = new HaHost();
        host.ha.entities.put(HaSourceTest.SENSOR, HaSourceTest.entry("Bern Zürich_departure"));
        host.ha.serviceResult = new HashMap<String, Object>();
        CommuteBarPlugin plugin = new CommuteBarPlugin(clock, false);
        Map<String, Object> row = LogicTest.row("Work", "Mon–Fri", "07:00-08:00", 5, 2, 15);
        row.put("haConnection", HaSourceTest.SENSOR);
        Map<String, Object> s = settings("barForm", "Always expanded");
        s.put("commutes", Arrays.asList(row));
        plugin.start(host, s);
        // The 07:45: leaving at 07:38.
        plugin.onEvent("ks.ha.entity." + HaSourceTest.SENSOR, HaSourceTest.state(HaSourceTest.iso(at + 15 * 60_000L)));
        assert host.texts.get("next_1").startsWith("07:45 · in 15 min") && Boolean.FALSE.equals(host.leaving) : host.texts.get("next_1");

        plugin.execute("hide", new HashMap<String, Object>());
        clock.now = at + 5 * 60_000L;
        plugin.tick();
        assert host.shown.isEmpty() && host.texts.get("next_1").startsWith("07:45 · in 10 min") : "hidden, the reading goes on: " + host.texts.get("next_1");
        plugin.onEvent("ks.screen.state", payload("on", false));
        clock.now = at + 8 * 60_000L;
        plugin.tick();
        assert Boolean.TRUE.equals(host.leaving) && host.triggers == 1 : "screen off and hidden, leave_now still turns on: " + host.leaving;
    }

    static Map<String, Object> view(String view, String dialog) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("mode", "classic");
        payload.put("view", view);
        payload.put("dialog", dialog);
        return payload;
    }

    static Map<String, Object> dashboard(String type) {
        Map<String, Object> payload = view("dashboard", null);
        payload.put("type", type);
        return payload;
    }

    /** On a native dashboard a bar at the top moves to the bottom, tab included, and its insets stay at the top. */
    static void nativeDashboards() {
        Clock clock = new Clock();
        clock.now = LogicTest.at(2, 7, 30);
        Host host = new Host();
        CommuteBarPlugin plugin = new CommuteBarPlugin(clock, false);
        plugin.start(host, settings("barForm", "Always expanded"));
        int[] top = {0, 40, 0, 0};
        assert OverlaySpec.TOP.equals(host.shown.get("bar").anchor()) && Arrays.equals(host.insets, top) : Arrays.toString(host.insets);
        plugin.onEvent("ks.navigation.view", dashboard("native"));
        assert OverlaySpec.BOTTOM.equals(host.shown.get("bar").anchor()) : host.shown.get("bar").anchor();
        assert Arrays.equals(host.insets, top) : "the page underneath doesn't jump: " + Arrays.toString(host.insets);
        int calls = host.calls.size();
        clock.now += 1_000L;
        plugin.tick();
        assert !host.calls.subList(calls, host.calls.size()).contains("show bar") : "moved once: " + host.calls;
        // A popup over it, and closed again: hidden, then back at the bottom.
        Map<String, Object> popup = dashboard("native");
        popup.put("dialog", "popup");
        plugin.onEvent("ks.navigation.view", popup);
        assert host.shown.isEmpty();
        plugin.onEvent("ks.navigation.view", dashboard("native"));
        assert OverlaySpec.BOTTOM.equals(host.shown.get("bar").anchor());
        // Home Assistant's page, another view, or an app that has no type field: the edge chosen.
        for (Map<String, Object> other : Arrays.asList(dashboard("webview"), view("calendar", null), view("dashboard", null))) {
            plugin.onEvent("ks.navigation.view", dashboard("native"));
            plugin.onEvent("ks.navigation.view", other);
            assert OverlaySpec.TOP.equals(host.shown.get("bar").anchor()) && Arrays.equals(host.insets, top) : other;
        }
        // The small tab: from corner to corner.
        plugin.configure(settings("barForm", "Small tab until tapped"));
        assert OverlaySpec.TOP_RIGHT.equals(host.shown.get("bar").anchor()) : host.shown.get("bar").anchor();
        plugin.onEvent("ks.navigation.view", dashboard("native"));
        assert OverlaySpec.BOTTOM_RIGHT.equals(host.shown.get("bar").anchor()) : host.shown.get("bar").anchor();
        // The bar grows while it's down there: it is drawn at the bottom, and its room is still asked for at the top.
        plugin.configure(settings("barForm", "Always expanded"));
        assert OverlaySpec.BOTTOM.equals(host.shown.get("bar").anchor()) && Arrays.equals(host.insets, top) : Arrays.toString(host.insets);
        // Edge on Bottom: at the bottom either way, its room too.
        plugin.configure(settings("barForm", "Always expanded", "edge", "Bottom"));
        for (String type : new String[] {"native", "webview"}) {
            plugin.onEvent("ks.navigation.view", dashboard(type));
            assert OverlaySpec.BOTTOM.equals(host.shown.get("bar").anchor()) && Arrays.equals(host.insets, new int[] {0, 0, 0, 40}) : type;
        }

        // A native start dashboard: no event tells of it, so the plugin asks as it starts, and in each session.
        host.onScreen = dashboard("native");
        plugin.stop();
        host.shown.clear();
        plugin.start(host, settings("barForm", "Always expanded"));
        assert OverlaySpec.BOTTOM.equals(host.shown.get("bar").anchor()) : "at the bottom from the start";
        host.onScreen = dashboard("webview");
        plugin.stop();
        host.shown.clear();
        plugin.start(host, settings("barForm", "Always expanded"));
        assert OverlaySpec.TOP.equals(host.shown.get("bar").anchor()) : "nothing kept from the session before";
        // Nor before the answer comes: whatever was on screen last, the bar is at its edge until then.
        host.holdView = true;
        Map<String, Object> question = view("dashboard", "confirmation");
        for (Map<String, Object> last : Arrays.asList(dashboard("native"), view("camera", null), question)) {
            plugin.onEvent("ks.navigation.view", last);
            plugin.stop();
            host.shown.clear();
            plugin.start(host, settings("barForm", "Always expanded"));
            assert host.shown.containsKey("bar") && OverlaySpec.TOP.equals(host.shown.get("bar").anchor()) : "kept from the session before: " + last;
        }
        // An event that comes before the answer is newer than it.
        plugin.stop();
        plugin.start(host, settings("barForm", "Always expanded"));
        plugin.onEvent("ks.navigation.view", dashboard("native"));
        host.heldView.onResult(true, dashboard("webview"), null);
        assert OverlaySpec.BOTTOM.equals(host.shown.get("bar").anchor()) : "the event wins";
        // An app that doesn't know the command, or can't answer: the edge chosen.
        for (RuntimeException refused : new RuntimeException[] {new UnsupportedOperationException(), new IllegalArgumentException(), null}) {
            Host older = new Host();
            older.viewError = refused;
            older.onScreen = null;
            CommuteBarPlugin there = new CommuteBarPlugin(clock, false);
            there.start(older, settings("barForm", "Always expanded"));
            assert OverlaySpec.TOP.equals(older.shown.get("bar").anchor()) : String.valueOf(refused);
        }
    }

    public static void main(String[] args) throws Exception {
        nativeDashboards();
        betweenAnswers();
        Clock clock = new Clock();
        clock.now = LogicTest.at(2, 6, 0);
        Host host = new Host();
        CommuteBarPlugin plugin = new CommuteBarPlugin(clock, false);
        plugin.start(host, settings());

        // It listens for the screen and for someone in front of the kiosk.
        // And for which page or view is on screen, to step aside for a camera view, and for its dashboard cards.
        assert host.subscribed.equals(Arrays.asList("screen.state", "device.network", "detection.person", "detection.presence", "detection.proximity", "navigation.view", "dashboard.cards")) : host.subscribed;
        // Outside the window: nothing shows and nothing is reserved.
        assert host.shown.isEmpty() && Arrays.equals(host.insets, new int[] {0, 0, 0, 0}) : host.calls;

        // A host older than navigation.view refuses it as unknown: the bar starts all the same, with
        // the other events, and draws in the window.
        Host preViews = new Host();
        preViews.unknown.add("navigation.view");
        Clock preViewsClock = new Clock();
        preViewsClock.now = LogicTest.at(2, 7, 30);
        CommuteBarPlugin preViewsPlugin = new CommuteBarPlugin(preViewsClock, false);
        preViewsPlugin.start(preViews, settings());
        assert preViews.subscribed.equals(Arrays.asList("screen.state", "device.network", "detection.person", "detection.presence", "detection.proximity", "dashboard.cards")) : preViews.subscribed;
        preViewsPlugin.tick();
        assert preViews.shown.containsKey("bar") : "an older host still gets the bar: " + preViews.calls;

        // In the window, with presence on (the default), the bar is a tab in the top corner that reserves nothing.
        clock.now = LogicTest.at(2, 7, 30);
        plugin.tick();
        OverlaySpec tab = host.shown.get("bar");
        assert OverlaySpec.TOP_RIGHT.equals(tab.anchor()) && tab.width() == OverlaySpec.WRAP && tab.height() == 32 && tab.inset() == 12;
        assert !tab.closeOnBack() && !tab.onTop() && tab.touchable();
        // The views layer: over the calendar, the Music Library and the other pages.
        assert OverlaySpec.LAYER_VIEWS.equals(tab.layer()) : tab.layer();
        assert Arrays.equals(host.insets, new int[] {0, 0, 0, 0});

        // Someone arrives: one line, expanded across the top, its depth kept clear.
        plugin.onEvent("ks.detection.person", payload("held", false));
        OverlaySpec bar = host.shown.get("bar");
        assert OverlaySpec.TOP.equals(bar.anchor()) && bar.width() == OverlaySpec.FILL && bar.height() == 40;
        assert Arrays.equals(host.insets, new int[] {0, 40, 0, 0});
        int calls = host.calls.size();
        clock.now += 30_000L;
        plugin.tick();
        assert host.calls.size() == calls : "the same frame changes nothing on the host: " + host.calls.subList(calls, host.calls.size());
        // Small tab until tapped: seeing someone does nothing, a tap expands it, and it goes back a minute after.
        Host tapped = new Host();
        Clock tapClock = new Clock();
        tapClock.now = LogicTest.at(2, 7, 30);
        CommuteBarPlugin tapOnly = new CommuteBarPlugin(tapClock, false);
        Map<String, Object> form = settings("barForm", "Small tab until tapped");
        tapOnly.start(tapped, form);
        tapOnly.tick();
        assert OverlaySpec.TOP_RIGHT.equals(tapped.shown.get("bar").anchor());
        tapOnly.onEvent("ks.detection.person", new HashMap<String, Object>());
        tapOnly.onEvent("ks.detection.proximity", new HashMap<String, Object>());
        tapOnly.onEvent("ks.detection.presence", payload("present", true));
        assert OverlaySpec.TOP_RIGHT.equals(tapped.shown.get("bar").anchor()) : "seen, not tapped";
        tapOnly.tabTapped();
        assert OverlaySpec.TOP.equals(tapped.shown.get("bar").anchor());
        tapClock.now += 61_000L;
        tapOnly.tick();
        assert OverlaySpec.TOP_RIGHT.equals(tapped.shown.get("bar").anchor()) && tapped.updates.isEmpty();

        // The old switch saved off: always expanded at once, and saved as that form, with the switch back on so it's said only once.
        Host old = new Host();
        CommuteBarPlugin upgraded = new CommuteBarPlugin(tapClock, false);
        upgraded.start(old, settings("presence", false));
        assert OverlaySpec.TOP.equals(old.shown.get("bar").anchor()) : "expanded";
        assert old.updates.size() == 1 && "Always expanded".equals(old.updates.get(0).get("barForm"))
            && Boolean.TRUE.equals(old.updates.get(0).get("presence")) && old.updates.get(0).size() == 2 : old.updates;
        upgraded.configure(settings("barForm", "Always expanded", "presence", true));
        assert old.updates.size() == 1 : "once";

        // A host that can't save it stays expanded, and starts.
        Host cannot = new Host() {
            @Override public void updateSettings(Map<String, Object> values) { throw new UnsupportedOperationException("older"); }
        };
        new CommuteBarPlugin(tapClock, false).start(cannot, settings("presence", false));
        assert OverlaySpec.TOP.equals(cannot.shown.get("bar").anchor());

        // A minute after the last sign of them, back to the tab.
        clock.now += 31_000L;
        plugin.tick();
        assert OverlaySpec.TOP_RIGHT.equals(host.shown.get("bar").anchor()) && host.insets[1] == 0;
        plugin.onEvent("ks.detection.presence", payload("present", false));
        assert OverlaySpec.TOP_RIGHT.equals(host.shown.get("bar").anchor()) : "someone leaving doesn't expand it";
        plugin.onEvent("ks.detection.presence", payload("present", true));
        assert OverlaySpec.TOP.equals(host.shown.get("bar").anchor());
        clock.now += 61_000L;
        plugin.tabTapped();
        assert OverlaySpec.TOP.equals(host.shown.get("bar").anchor()) : "a tap on the tab expands it";

        // The screen going off hides it and gives the space back.
        plugin.onEvent("ks.screen.state", payload("on", false));
        assert host.shown.isEmpty() && host.insets[1] == 0;
        plugin.onEvent("ks.screen.state", payload("on", true));
        assert host.shown.containsKey("bar");

        // Presence off, at the bottom, over the screensaver.
        plugin.configure(settings("barForm", "Always expanded", "edge", "Bottom", "overScreensaver", true));
        bar = host.shown.get("bar");
        assert OverlaySpec.BOTTOM.equals(bar.anchor()) && bar.height() == 40 && bar.onTop();
        assert OverlaySpec.LAYER_TOP.equals(bar.layer()) : "over the screensaver is the top layer, above the views";
        assert Arrays.equals(host.insets, new int[] {0, 0, 0, 40}) : Arrays.toString(host.insets);

        // A camera view takes the whole screen: the bar steps aside, its insets kept, and comes back after.
        Map<String, Object> camera = new HashMap<>();
        camera.put("mode", "classic");
        camera.put("view", "camera");
        camera.put("id", "front-door");
        plugin.onEvent("ks.navigation.view", camera);
        assert host.shown.isEmpty() : "hidden over a camera view";
        assert Arrays.equals(host.insets, new int[] {0, 0, 0, 40}) : "the dashboard under it doesn't move: " + Arrays.toString(host.insets);
        clock.now += 1_000L;
        plugin.tick();
        assert host.shown.isEmpty() : "stays hidden while the camera view is up";
        Map<String, Object> calendar = new HashMap<>();
        calendar.put("mode", "classic");
        calendar.put("view", "calendar");
        plugin.onEvent("ks.navigation.view", calendar);
        assert host.shown.containsKey("bar") && host.shown.get("bar").height() == 40 : "back once the camera view closes";

        // A native dashboard's popup, more info dialog or question: the same, until it closes.
        for (String kind : new String[] {"popup", "more_info", "confirmation"}) {
            plugin.onEvent("ks.navigation.view", view("dashboard", kind));
            assert host.shown.isEmpty() : "hidden under " + kind;
            assert Arrays.equals(host.insets, new int[] {0, 0, 0, 40}) : "the dashboard doesn't jump: " + Arrays.toString(host.insets);
            clock.now += 1_000L;
            plugin.tick();
            assert host.shown.isEmpty() : "stays hidden while it is open: " + kind;
            plugin.onEvent("ks.navigation.view", view("dashboard", null));
            assert host.shown.containsKey("bar") : "back once it closes: " + kind;
        }
        // A camera view opened from a popup, and closed again onto it: hidden throughout.
        plugin.onEvent("ks.navigation.view", view("dashboard", "popup"));
        plugin.onEvent("ks.navigation.view", view("camera", null));
        assert host.shown.isEmpty() : "the camera view over the popup";
        plugin.onEvent("ks.navigation.view", view("camera", "popup"));
        assert host.shown.isEmpty() : "both at once";
        plugin.onEvent("ks.navigation.view", view("dashboard", "popup"));
        assert host.shown.isEmpty() : "the popup again";
        // An app before 2026.12.8 has no dialog field: nothing is open.
        plugin.onEvent("ks.navigation.view", calendar);
        assert host.shown.containsKey("bar") : "no dialog field is no dialog";
        plugin.configure(settings("barForm", "Expand when someone is there", "edge", "Bottom"));
        clock.now += 61_000L;
        plugin.tick();
        assert OverlaySpec.BOTTOM_RIGHT.equals(host.shown.get("bar").anchor()) && !host.shown.get("bar").onTop();
        assert OverlaySpec.LAYER_VIEWS.equals(host.shown.get("bar").layer()) : "back in the views layer";

        // A tap runs the row's own action, and only when one was chosen.
        Map<String, Object> chosen = new HashMap<>();
        chosen.put("type", "anything");
        Map<String, Object> row = LogicTest.row("Work", "Mon–Fri", "07:00-08:00", 5, 2, 15);
        row.put("tap", chosen);
        Map<String, Object> withTap = settings();
        withTap.put("commutes", Arrays.asList(LogicTest.row("School", "Mon–Fri", "07:00-08:00", 5, 2, 15), row));
        plugin.configure(withTap);
        List<String> problems = new ArrayList<>();
        List<Commute> parsed = Commute.parse(withTap.get("commutes"), problems);
        plugin.tapped(parsed.get(0));
        plugin.tapped(parsed.get(1));
        assert host.actions.equals(Arrays.asList("commutes.1.tap")) : host.actions;

        // A condition keeps the commute off the bar until its entity is in the chosen state.
        Map<String, Object> conditional = LogicTest.row("Work", "Mon–Fri", "07:00-08:00", 5, 2, 15);
        conditional.put("condition", "binary_sensor.workday");
        conditional.put("conditionState", "on");
        Map<String, Object> withCondition = settings("barForm", "Always expanded");
        withCondition.put("commutes", Arrays.asList(conditional));
        plugin.configure(withCondition);
        assert host.subscribed.contains("ha.entity.binary_sensor.workday") : host.subscribed;
        assert host.shown.isEmpty() : "the condition's state isn't known yet";
        assert host.status.equals("Work: Mon–Fri, 07:00-08:00. Off until its Only when entity is on.\nThe bar is empty now: no commute's Only when holds.") : host.status;
        // Out of its window the condition isn't why it's off.
        long inWindow = clock.now;
        clock.now = LogicTest.at(2, 9, 0);
        plugin.tick();
        assert !host.status.contains("Off until") && host.status.endsWith("no commute is in its window.") : host.status;
        clock.now = inWindow;
        plugin.tick();
        Map<String, Object> on = payload("state", "on");
        on.put("status", "available");
        plugin.onEvent("ks.ha.entity.binary_sensor.workday", on);
        assert host.shown.containsKey("bar") : "a workday";
        on.put("state", "off");
        plugin.onEvent("ks.ha.entity.binary_sensor.workday", new HashMap<>(on));
        assert host.shown.isEmpty() : "a holiday";

        budget();
        lookupsAfterConfigure();
        directBudget();
        outputs();
        outputsUnit();
        outputsWhileHidden();

        // A window that doesn't parse skips its row and says which, once.
        Map<String, Object> bad = settings();
        bad.put("commutes", Arrays.asList(LogicTest.row("Work", "Mon–Fri", "7 to 8", 5, 2, 15)));
        plugin.configure(bad);
        assert host.statusError && host.status.equals("Skipped, Work: the window \"7 to 8\" isn't HH:MM-HH:MM.") : host.status;
        assert host.shown.isEmpty() : "no commute left to show";
        int statuses = host.calls.lastIndexOf("status");
        plugin.configure(bad);
        assert host.calls.lastIndexOf("status") == statuses : "an unchanged problem isn't repeated";
        plugin.configure(settings());
        assert !host.statusError && !host.status.contains("Skipped") : "fixing it clears the problem: " + host.status;

        // Kiosk Satellite removes the overlay at stop, so the plugin asks for nothing then or after.
        calls = host.calls.size();
        plugin.stop();
        plugin.tick();
        plugin.onEvent("ks.detection.person", payload("held", false));
        assert host.calls.size() == calls : host.calls.subList(calls, host.calls.size());

        // A Kiosk Satellite without native overlays gets one status line, not a crash.
        Host older = new Host();
        older.older = true;
        CommuteBarPlugin fallback = new CommuteBarPlugin(clock, false);
        fallback.start(older, settings("barForm", "Always expanded"));
        assert older.status.contains("newer Kiosk Satellite") && older.insets == null : older.calls;
        fallback.tick();
        assert older.calls.size() == 1 : older.calls;
        ticker();
        failuresPerSession();
        taps();
        DirectSourceTest.Unexpected.none();
        System.out.println("CommuteBarTest: ok");
    }
}
