// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import me.jxl.kiosk.plugins.PluginHost;

/** The Home Assistant source against a host that answers like HA with the Swiss public transport integration. */
public final class HaSourceTest {
    static final String SENSOR = "sensor.bern_zurich_departure";
    static final long MIN = 60_000L;

    static final class Host implements PluginHost {
        final Set<String> subscribed = new LinkedHashSet<>();
        final List<String> calls = new ArrayList<>();
        final Map<String, Object> entities = new HashMap<>();
        Map<String, Object> lastService;
        Object serviceResult;
        boolean noHa, serviceFails;
        public void subscribe(String event) { subscribed.add(event); }
        public void unsubscribe(String event) { subscribed.remove(event); }
        public void haCall(Map<String, Object> message, CommandCallback callback) {
            if (noHa) throw new UnsupportedOperationException("Home Assistant access is unavailable");
            String type = (String) message.get("type");
            calls.add(type);
            switch (type) {
                case "config/entity_registry/get": {
                    Map<String, Object> entry = new HashMap<>();
                    entry.put("entity_id", message.get("entity_id"));
                    if (SENSOR.equals(message.get("entity_id"))) {
                        entry.put("config_entry_id", "entry1");
                        entry.put("unique_id", "Bern Zürich_departure");
                    } else {
                        entry.put("config_entry_id", "other");
                        entry.put("unique_id", "something_else");
                    }
                    callback.onResult(true, entry, null);
                    break;
                }
                case "search/related": {
                    assert "config_entry".equals(message.get("item_type")) && "entry1".equals(message.get("item_id"));
                    Map<String, Object> related = new HashMap<>();
                    related.put("entity", new ArrayList<>(entities.keySet()));
                    callback.onResult(true, related, null);
                    break;
                }
                case "config/entity_registry/get_entries": {
                    Map<String, Object> result = new HashMap<>();
                    for (Object id : (List<?>) message.get("entity_ids")) result.put((String) id, entities.get(id));
                    callback.onResult(true, result, null);
                    break;
                }
                case "call_service":
                    lastService = message;
                    if (serviceFails) callback.onResult(false, null, "home_assistant_error: cannot connect");
                    else callback.onResult(true, serviceResult, null);
                    break;
                default:
                    throw new AssertionError(type);
            }
        }
        public void executeCommand(String command, Map<String, Object> arguments, CommandCallback callback) {
            assert command.equals("getHaEntityState") : command;
            String id = (String) arguments.get("entityId");
            calls.add("read " + id);
            callback.onResult(true, state(id.endsWith("platform") ? "7" : "IC 1"), null);
        }
        public void showWindow(String title, String message, String buttonLabel) {}
        public void hideWindow() {}
        public void log(String message) {}
    }

    static int count(Host host) {
        int n = 0;
        for (String call : host.calls) if (call.equals("call_service")) n++;
        return n;
    }

    static Map<String, Object> entry(String unique) {
        Map<String, Object> e = new HashMap<>();
        e.put("unique_id", unique);
        return e;
    }

    static Map<String, Object> state(String value) {
        Map<String, Object> s = new HashMap<>();
        s.put("status", "available");
        s.put("state", value);
        return s;
    }

    static String iso(long at) {
        Calendar c = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        c.setTimeInMillis(at);
        return String.format(java.util.Locale.ROOT, "%04d-%02d-%02dT%02d:%02d:%02d+00:00", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1,
            c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), c.get(Calendar.SECOND));
    }

    static Commute commute(String sensor, String condition) {
        Map<String, Object> row = LogicTest.row("Work", "Every day", "06:00-09:00", 5, 2, 15);
        row.put("haConnection", sensor);
        row.put("condition", condition);
        row.put("conditionState", "on");
        List<String> problems = new ArrayList<>();
        return Commute.parse(Arrays.asList(row), problems).get(0);
    }

    public static void main(String[] args) {
        isoTimes();
        sensors();
        fetching();
        fallbacks();
        System.out.println("HaSourceTest: ok");
    }

    static void isoTimes() {
        long at = LogicTest.utc(Calendar.OCTOBER, 30, 20, 8);
        assert IsoTime.parse("2026-10-30T20:08:00+00:00") == at;
        assert IsoTime.parse("2026-10-30T21:08:00+01:00") == at : "an offset is taken off";
        assert IsoTime.parse("2026-10-30T15:08:00-05:00") == at;
        assert IsoTime.parse("2026-10-30T20:08:00Z") == at;
        assert IsoTime.parse("2026-10-30T20:08:00.123456+00:00") == at : "fractions are dropped";
        assert IsoTime.parse("2026-10-30T22:08+0200") == at;
        for (Object bad : new Object[] {null, 5, "", "unavailable", "2026-10-30T20:08:00", "2026-10-30"}) {
            assert IsoTime.parse(bad) == null : bad;
        }
    }

    static void sensors() {
        Host host = new Host();
        host.entities.put(SENSOR, entry("Bern Zürich_departure"));
        host.entities.put("sensor.bern_zurich_departure_1", entry("Bern Zürich_departure1"));
        host.entities.put("sensor.bern_zurich_departure_2", entry("Bern Zürich_departure2"));
        host.entities.put("sensor.bern_zurich_delay", entry("Bern Zürich_delay"));
        host.entities.put("sensor.bern_zurich_platform", entry("Bern Zürich_platform"));
        host.entities.put("sensor.bern_zurich_line", entry("Bern Zürich_line"));
        host.entities.put("sensor.bern_zurich_duration", entry("Bern Zürich_duration"));
        host.entities.put("sensor.unrelated", entry("Basel Olten_departure1"));
        int[] redraws = {0};
        HaSource ha = new HaSource(() -> redraws[0]++);
        ha.start(host);
        Commute c = commute(SENSOR, "binary_sensor.workday");
        ha.configure(Arrays.asList(c));

        // The registry gives the entry, its related entities give the siblings, by their unique IDs.
        assert host.calls.equals(Arrays.asList("config/entity_registry/get", "search/related", "config/entity_registry/get_entries")) : host.calls;
        assert host.subscribed.equals(new LinkedHashSet<>(Arrays.asList("ha.entity.binary_sensor.workday", "ha.entity." + SENSOR,
            "ha.entity.sensor.bern_zurich_departure_1", "ha.entity.sensor.bern_zurich_departure_2", "ha.entity.sensor.bern_zurich_delay"))) : host.subscribed;
        assert ha.snapshot(c, 0) == null : "nothing known yet";

        // The condition holds only once its state is known and equal.
        assert !ha.conditionMet(c);
        ha.onEvent("ks.ha.entity.binary_sensor.workday", state("off"));
        assert !ha.conditionMet(c);
        ha.onEvent("ks.ha.entity.binary_sensor.workday", state("ON"));
        assert ha.conditionMet(c) : "states compare without case";
        assert ha.conditionMet(commute(SENSOR, "")) : "no condition always holds";

        long now = LogicTest.at(2, 7, 30);
        ha.onEvent("ks.ha.entity." + SENSOR, state(iso(now + 12 * MIN)));
        ha.onEvent("ks.ha.entity.sensor.bern_zurich_departure_1", state(iso(now + 27 * MIN)));
        ha.onEvent("ks.ha.entity.sensor.bern_zurich_departure_2", state(iso(now + 42 * MIN)));
        ha.onEvent("ks.ha.entity.sensor.bern_zurich_delay", state("3"));
        assert redraws[0] >= 5;
        // Platform and line are read when the first departure changes, not followed.
        assert host.calls.contains("read sensor.bern_zurich_platform") && host.calls.contains("read sensor.bern_zurich_line");
        Snapshot s = ha.snapshot(c, now);
        assert !s.stale && s.departures.size() == 3;
        Departure first = s.departures.get(0);
        assert first.planned == now + 12 * MIN && first.delay == 3 && first.platform.equals("7") && first.line.equals("IC 1");
        assert s.departures.get(1).delay == null : "the integration gives only the first delay";

        // Stale: the first departure has gone, or its sensor is unavailable. The age counts from the last fresh look.
        Snapshot gone = ha.snapshot(c, now + 16 * MIN);
        assert gone.stale && gone.receivedAt == now : gone.receivedAt;
        Map<String, Object> unavailable = state("unavailable");
        ha.onEvent("ks.ha.entity." + SENSOR, unavailable);
        assert ha.snapshot(c, now + MIN).stale;
        unavailable.put("status", "disconnected");
        assert ha.snapshot(c, now + MIN).stale;

        // Another sensor: the old ones are let go.
        ha.configure(Arrays.asList(commute("sensor.other_departure", "")));
        assert host.subscribed.equals(new LinkedHashSet<>(Arrays.asList("ha.entity.sensor.other_departure"))) : host.subscribed;
        ha.onEvent("ks.ha.entity.sensor.bern_zurich_delay", state("9"));
        assert ha.snapshot(c, now) == null : "events for entities no longer followed are ignored";
    }

    static void fetching() {
        Host host = new Host();
        host.entities.put(SENSOR, entry("Bern Zürich_departure"));
        host.entities.put("sensor.bern_zurich_departure_1", entry("Bern Zürich_departure1"));
        HaSource ha = new HaSource(() -> {});
        ha.start(host);
        Commute c = commute(SENSOR, "");
        ha.configure(Arrays.asList(c));
        long now = LogicTest.at(2, 7, 30);
        ha.onEvent("ks.ha.entity." + SENSOR, state(iso(now + 12 * MIN)));
        ha.onEvent("ks.ha.entity.sensor.bern_zurich_departure_1", state(iso(now + 27 * MIN)));

        // Two in reach and collapsed: the sensors are enough.
        ha.maybeFetch(c, false, now);
        assert host.lastService == null;

        // Expanded: fetch_connections, limit 6, for this entry, and its answer wins until the next one, due two minutes later.
        Map<String, Object> one = new HashMap<>();
        one.put("departure", iso(now + 12 * MIN));
        one.put("delay", 2);
        one.put("platform", "7");
        one.put("line", "IC 1");
        Map<String, Object> two = new HashMap<>();
        two.put("departure", iso(now + 27 * MIN));
        two.put("delay", 4);
        two.put("platform", "8");
        Map<String, Object> response = new HashMap<>();
        response.put("connections", Arrays.asList(one, two));
        host.serviceResult = new HashMap<>(java.util.Collections.singletonMap("response", response));
        ha.maybeFetch(c, true, now);
        assert host.lastService.get("domain").equals("swiss_public_transport") && host.lastService.get("service").equals("fetch_connections");
        assert Boolean.TRUE.equals(host.lastService.get("return_response"));
        Map<?, ?> data = (Map<?, ?>) host.lastService.get("service_data");
        assert data.get("config_entry_id").equals("entry1") && data.get("limit").equals(6);
        Snapshot s = ha.snapshot(c, now + MIN);
        assert s.departures.get(1).delay == 4 && s.departures.get(1).platform.equals("8") : "the second departure's delay now";

        // At most every two minutes, whatever the answer.
        host.lastService = null;
        ha.maybeFetch(c, true, now + MIN);
        assert host.lastService == null;
        ha.maybeFetch(c, true, now + 2 * MIN);
        assert host.lastService != null;
        assert ha.snapshot(c, now + 2 * MIN + 1).departures.get(1).delay == 4;
        assert ha.snapshot(c, now + 4 * MIN + 29_999L).departures.get(1).delay == 4 : "the next call may still be out";
        assert ha.snapshot(c, now + 4 * MIN + 30_000L).departures.get(1).delay == null : "an old answer gives way to the sensors";

        // The refresh command shortens the two minutes to one, however often it comes.
        int calls = count(host);
        for (int i = 1; i <= 10; i++) { ha.refresh(); ha.maybeFetch(c, true, now + 2 * MIN + i * 1_000L); }
        assert count(host) == calls : "ten refreshes in the minute after a call: " + (count(host) - calls);
        ha.refresh();
        ha.maybeFetch(c, true, now + 3 * MIN);
        assert count(host) == calls + 1 : "a minute after the last call";
        ha.maybeFetch(c, true, now + 4 * MIN);
        assert count(host) == calls + 1 : "and then two minutes again";
        ha.maybeFetch(c, true, now + 5 * MIN);
        assert count(host) == calls + 2;
        host.lastService = null;

        // A failed call is dropped, and still waits its two minutes.
        host.serviceFails = true;
        host.lastService = null;
        ha.maybeFetch(c, true, now + 7 * MIN);
        assert host.lastService != null && ha.snapshot(c, now + 7 * MIN).departures.get(1).delay == null;
        host.lastService = null;
        ha.maybeFetch(c, true, now + 8 * MIN);
        assert host.lastService == null;

        // Fewer than two in reach: a walk of 15 can't make the first.
        Commute far = commute(SENSOR, "");
        Map<String, Object> row = LogicTest.row("Far", "Every day", "06:00-09:00", 15, 2, 15);
        row.put("haConnection", SENSOR);
        far = Commute.parse(Arrays.asList(row), new ArrayList<String>()).get(0);
        host.serviceFails = false;
        host.lastService = null;
        ha.maybeFetch(far, false, now + 10 * MIN);
        assert host.lastService != null : "collapsed, but one departure in reach";

        assert HaSource.connections(null) == null && HaSource.connections(new HashMap<>()) == null;
    }

    static void fallbacks() {
        // A sensor of another integration: only the sensor itself, no fetch.
        Host host = new Host();
        HaSource ha = new HaSource(() -> {});
        ha.start(host);
        Commute c = commute("sensor.something", "");
        ha.configure(Arrays.asList(c));
        assert host.calls.equals(Arrays.asList("config/entity_registry/get")) && host.subscribed.equals(new LinkedHashSet<>(Arrays.asList("ha.entity.sensor.something")));
        long now = LogicTest.at(2, 7, 30);
        ha.onEvent("ks.ha.entity.sensor.something", state(iso(now + 12 * MIN)));
        assert ha.snapshot(c, now).departures.size() == 1;
        ha.maybeFetch(c, true, now);
        assert !host.calls.contains("call_service");

        // Siblings must share the chosen sensor's prefix: another connection's departure1 isn't this one's.
        Host shared = new Host();
        shared.entities.put(SENSOR, entry("Bern Zürich_departure"));
        shared.entities.put("sensor.basel_olten_departure_1", entry("Basel Olten_departure1"));
        HaSource strict = new HaSource(() -> {});
        strict.start(shared);
        strict.configure(Arrays.asList(commute(SENSOR, "")));
        assert shared.subscribed.equals(new LinkedHashSet<>(Arrays.asList("ha.entity." + SENSOR))) : shared.subscribed;

        // Without the ha capability, the chosen sensor still works.
        Host plain = new Host();
        plain.noHa = true;
        HaSource readOnly = new HaSource(() -> {});
        readOnly.start(plain);
        readOnly.configure(Arrays.asList(commute(SENSOR, "")));
        assert plain.subscribed.contains("ha.entity." + SENSOR);
        readOnly.onEvent("ks.ha.entity." + SENSOR, state(iso(now + 12 * MIN)));
        assert readOnly.snapshot(commute(SENSOR, ""), now).departures.size() == 1;

        // After stop, events change nothing.
        readOnly.stop();
        assert readOnly.onEvent("ks.ha.entity." + SENSOR, state("x")) && readOnly.snapshot(commute(SENSOR, ""), now).departures.size() == 1;
        assert !readOnly.onEvent("ks.screen.state", new HashMap<String, Object>()) : "not an entity event";
    }
}
