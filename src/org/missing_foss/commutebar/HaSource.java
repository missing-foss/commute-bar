// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import me.jxl.kiosk.plugins.PluginHost;

/**
 * Departures from Home Assistant's Swiss public transport integration, and the
 * commutes' conditions.
 *
 * The user picks a connection's departure sensor. Its sibling sensors (the two
 * departures after it, and the first one's delay, platform and line) are found
 * through the entity registry, since their IDs follow the entities' names and
 * can't be guessed. The bar reads those sensors, which the integration
 * refreshes anyway. It calls the integration's fetch_connections, one more API
 * request each time, only inside a window, at most every two minutes, and only
 * when the sensors leave fewer than two departures in reach or the bar is
 * expanded and wants every departure's delay.
 *
 * Host callbacks run on the plugin's worker. State changes here happen under
 * this object's lock, and the plugin is told to redraw outside it.
 */
final class HaSource {
    /** The sensor keys, as the end of each entity's unique ID: departure, departure1, departure2, delay, platform, line. */
    static final String[] KEYS = {"departure", "departure1", "departure2", "delay", "platform", "line"};
    /** The sensors followed live; platform and line are read when the first departure changes. */
    static final List<String> FOLLOWED = Arrays.asList("departure", "departure1", "departure2", "delay");
    static final long FETCH_EVERY_MS = 120_000L;
    /**
     * How long past the two minutes an answer still counts: the next call goes out only then, and until
     * it answers the last answer is better than the sensors, which often disagree with it.
     */
    static final long FETCH_GRACE_MS = 30_000L;
    static final int FETCH_LIMIT = 6;

    interface Redraw { void redraw(); }

    private final Redraw redraw;
    private PluginHost host;
    /** Per departure sensor the user picked: its config entry and its siblings' entity IDs, by key. */
    private final Map<String, Connection> connections = new HashMap<>();
    /** The latest snapshot of every followed entity, as ha.entity events deliver them. */
    private final Map<String, Map<?, ?>> states = new HashMap<>();
    private final Set<String> subscribed = new HashSet<>();
    private final Map<String, String> platform = new HashMap<>(), line = new HashMap<>();
    /** The last answer from fetch_connections, per departure sensor. */
    private final Map<String, Fetched> fetched = new HashMap<>();
    /** When fetch_connections was last asked, per sensor, so a failed call still waits its two minutes. */
    private final Map<String, Long> lastAsked = new HashMap<>();
    /** When a snapshot was last fresh, per departure sensor, for "data N min old". */
    private final Map<String, Long> freshAt = new HashMap<>();
    private boolean canCall = true;

    HaSource(Redraw redraw) { this.redraw = redraw; }

    static final class Connection {
        String entryId;
        final Map<String, String> ids = new HashMap<>();
        boolean resolving, resolved;
    }

    static final class Fetched {
        final long at;
        final List<Departure> departures;
        Fetched(long at, List<Departure> departures) { this.at = at; this.departures = departures; }
    }

    synchronized void start(PluginHost host) { this.host = host; }

    synchronized void stop() {
        host = null;
        subscribed.clear();
    }

    /**
     * Follows what these commutes need, and stops following what they don't.
     * At most 16 entities per plugin: three commutes need at most five each.
     */
    void configure(List<Commute> commutes) {
        List<String> resolve = new ArrayList<>();
        synchronized (this) {
            if (host == null) return;
            Set<String> wanted = new LinkedHashSet<>();
            Set<String> sensors = new HashSet<>();
            for (Commute c : commutes) {
                if (!c.condition.isEmpty()) wanted.add(c.condition);
                if (c.haConnection.isEmpty()) continue;
                sensors.add(c.haConnection);
                Connection conn = connections.get(c.haConnection);
                if (conn == null) {
                    conn = new Connection();
                    conn.ids.put("departure", c.haConnection);
                    connections.put(c.haConnection, conn);
                }
                for (String key : FOLLOWED) if (conn.ids.containsKey(key)) wanted.add(conn.ids.get(key));
                if (!conn.resolved && !conn.resolving && canCall) {
                    conn.resolving = true;
                    resolve.add(c.haConnection);
                }
            }
            connections.keySet().retainAll(sensors);
            follow(wanted);
        }
        for (String sensor : resolve) resolve(sensor);
    }

    private void follow(Set<String> wanted) {
        for (String id : new ArrayList<>(subscribed)) {
            if (wanted.contains(id)) continue;
            try { host.unsubscribe("ha.entity." + id); } catch (RuntimeException ignored) {}
            subscribed.remove(id);
            states.remove(id);
        }
        for (String id : wanted) {
            if (subscribed.contains(id)) continue;
            try {
                host.subscribe("ha.entity." + id);
                subscribed.add(id);
            } catch (RuntimeException refused) {
                host.log("Can't follow " + id + ": " + refused.getMessage());
            }
        }
    }

    /** Finds the sensor's config entry, then the integration's other sensors for that entry. */
    private void resolve(String sensor) {
        PluginHost h;
        synchronized (this) { h = host; }
        if (h == null) return;
        Map<String, Object> get = new HashMap<>();
        get.put("type", "config/entity_registry/get");
        get.put("entity_id", sensor);
        try {
            h.haCall(get, (ok, data, error) -> {
                if (!ok || !(data instanceof Map)) { unresolved(sensor, error); return; }
                Map<?, ?> entry = (Map<?, ?>) data;
                Object entryId = entry.get("config_entry_id");
                Object unique = entry.get("unique_id");
                if (!(entryId instanceof String) || !(unique instanceof String) || !((String) unique).endsWith("_departure")) {
                    unresolved(sensor, "not a Swiss public transport departure sensor");
                    return;
                }
                String prefix = ((String) unique).substring(0, ((String) unique).length() - "departure".length());
                siblings(sensor, (String) entryId, prefix);
            });
        } catch (UnsupportedOperationException noHa) {
            synchronized (this) { canCall = false; }
            unresolved(sensor, "Home Assistant commands are unavailable");
        }
    }

    private void siblings(String sensor, String entryId, String prefix) {
        PluginHost h;
        synchronized (this) { h = host; }
        if (h == null) return;
        Map<String, Object> search = new HashMap<>();
        search.put("type", "search/related");
        search.put("item_type", "config_entry");
        search.put("item_id", entryId);
        h.haCall(search, (ok, data, error) -> {
            Object related = ok && data instanceof Map ? ((Map<?, ?>) data).get("entity") : null;
            if (!(related instanceof List)) { unresolved(sensor, error); return; }
            Map<String, Object> entries = new HashMap<>();
            entries.put("type", "config/entity_registry/get_entries");
            entries.put("entity_ids", new ArrayList<>((List<?>) related));
            h.haCall(entries, (ok2, data2, error2) -> {
                if (!ok2 || !(data2 instanceof Map)) { unresolved(sensor, error2); return; }
                Map<String, String> ids = new HashMap<>();
                for (Map.Entry<?, ?> e : ((Map<?, ?>) data2).entrySet()) {
                    if (!(e.getValue() instanceof Map)) continue;
                    Object unique = ((Map<?, ?>) e.getValue()).get("unique_id");
                    if (!(unique instanceof String) || !((String) unique).startsWith(prefix)) continue;
                    String key = ((String) unique).substring(prefix.length());
                    if (Arrays.asList(KEYS).contains(key)) ids.put(key, String.valueOf(e.getKey()));
                }
                synchronized (this) {
                    Connection conn = connections.get(sensor);
                    if (conn == null || host == null) return;
                    conn.entryId = entryId;
                    conn.ids.putAll(ids);
                    conn.ids.put("departure", sensor);
                    conn.resolved = true;
                    conn.resolving = false;
                    Set<String> wanted = new LinkedHashSet<>(subscribed);
                    for (String key : FOLLOWED) if (conn.ids.containsKey(key)) wanted.add(conn.ids.get(key));
                    follow(wanted);
                }
                redraw.redraw();
            });
        });
    }

    /** Without its siblings the bar still reads the chosen sensor: one departure, no delay. */
    private void unresolved(String sensor, String why) {
        synchronized (this) {
            Connection conn = connections.get(sensor);
            if (conn != null) { conn.resolving = false; conn.resolved = true; }
            if (host != null) host.log("Only the departure sensor itself for " + sensor + ": " + why);
        }
        redraw.redraw();
    }

    /** A refresh shortens the wait after a fetch_connections call to this, never less. */
    static final long REFRESH_FLOOR_MS = 60_000L;

    /**
     * The refresh command: the next redraw may call fetch_connections again
     * once a minute has passed since the last call, rather than two.
     */
    synchronized void refresh() { refreshed.addAll(lastAsked.keySet()); }

    /** The connections a refresh shortened the wait for, until their next call. */
    private final Set<String> refreshed = new HashSet<>();

    /** An ha.entity.* event. Returns whether it was one of ours. */
    boolean onEvent(String event, Map<String, Object> payload) {
        if (!event.startsWith("ks.ha.entity.")) return false;
        String id = event.substring("ks.ha.entity.".length());
        String readFor = null;
        synchronized (this) {
            if (!subscribed.contains(id)) return true;
            Map<?, ?> before = states.put(id, payload);
            if (connections.containsKey(id) && (before == null || !same(before.get("state"), payload.get("state")))) readFor = id;
        }
        if (readFor != null) readDetails(readFor);
        redraw.redraw();
        return true;
    }

    /** The platform and line sensors, read when the first departure changes rather than followed. */
    private void readDetails(String sensor) {
        PluginHost h;
        Connection conn;
        synchronized (this) { h = host; conn = connections.get(sensor); }
        if (h == null || conn == null) return;
        for (String key : new String[] {"platform", "line"}) {
            String id = conn.ids.get(key);
            if (id == null) continue;
            try {
                h.executeCommand("getHaEntityState", Collections.<String, Object>singletonMap("entityId", id), (ok, data, error) -> {
                    if (!ok || !(data instanceof Map)) return;
                    Object state = ((Map<?, ?>) data).get("state");
                    String value = "available".equals(((Map<?, ?>) data).get("status")) && state instanceof String ? (String) state : "";
                    synchronized (this) { (key.equals("platform") ? platform : line).put(sensor, value); }
                    redraw.redraw();
                });
            } catch (RuntimeException unavailable) {}
        }
    }

    /** Whether the commute's condition holds. With none, it does; until its state is known, it doesn't. */
    synchronized boolean conditionMet(Commute c) {
        if (c.condition.isEmpty()) return true;
        Map<?, ?> s = states.get(c.condition);
        if (s == null || !"available".equals(s.get("status"))) return false;
        Object state = s.get("state");
        return state instanceof String && ((String) state).trim().equalsIgnoreCase(c.conditionState.trim());
    }

    /**
     * What the sensors (or a recent fetch) say about this commute now, or null
     * before anything is known. Stale when the departure sensor is unavailable
     * or its departure has already gone: HA changes a state only when its value
     * does, so a sensor that hasn't changed isn't old.
     */
    synchronized Snapshot snapshot(Commute c, long now) { return snapshot(c, now, true); }

    private Snapshot snapshot(Commute c, long now, boolean useFetched) {
        Connection conn = connections.get(c.haConnection);
        if (conn == null) return null;
        Fetched f = useFetched ? fetched.get(c.haConnection) : null;
        if (f != null && now - f.at < FETCH_EVERY_MS + FETCH_GRACE_MS) {
            freshAt.put(c.haConnection, f.at);
            return new Snapshot(f.departures, f.at, false);
        }
        Map<?, ?> first = states.get(conn.ids.get("departure"));
        if (first == null) return null;
        List<Departure> departures = new ArrayList<>();
        Long at0 = available(first) ? IsoTime.parse(first.get("state")) : null;
        Integer delay = number(states.get(conn.ids.get("delay")));
        if (at0 != null) {
            departures.add(new Departure(at0, null, delay, platform.get(c.haConnection), line.get(c.haConnection)));
        }
        for (String key : new String[] {"departure1", "departure2"}) {
            Map<?, ?> s = states.get(conn.ids.get(key));
            Long at = s != null && available(s) ? IsoTime.parse(s.get("state")) : null;
            // The integration gives only the first departure's delay.
            if (at != null) departures.add(new Departure(at, null, null, "", ""));
        }
        boolean stale = at0 == null || new Departure(at0, null, delay, "", "").expected() < now;
        if (!stale) freshAt.put(c.haConnection, now);
        Long fresh = freshAt.get(c.haConnection);
        return new Snapshot(departures, fresh == null ? now : fresh, stale);
    }

    /**
     * Called each redraw for a commute inside its window. Asks the integration
     * for more departures when the sensors leave fewer than two in reach, or
     * when the bar is expanded and every departure's delay matters.
     */
    void maybeFetch(Commute c, boolean expanded, long now) {
        PluginHost h;
        String entryId;
        synchronized (this) {
            h = host;
            Connection conn = connections.get(c.haConnection);
            if (h == null || !canCall || conn == null || conn.entryId == null) return;
            Long asked = lastAsked.get(c.haConnection);
            long wait = refreshed.contains(c.haConnection) ? REFRESH_FLOOR_MS : FETCH_EVERY_MS;
            if (asked != null && now - asked < wait) return;
            Snapshot fromSensors = snapshot(c, now, false);
            int reachable = 0;
            if (fromSensors != null) for (Departure d : fromSensors.departures) {
                if (Hint.of(d, c.walk, c.buffer, c.show, now).kind != Hint.Kind.UNREACHABLE) reachable++;
            }
            if (reachable >= 2 && !expanded) return;
            entryId = conn.entryId;
            // Counted from the request, so a slow or failed answer doesn't bring the next one forward.
            lastAsked.put(c.haConnection, now);
            refreshed.remove(c.haConnection);
        }
        Map<String, Object> data = new HashMap<>();
        data.put("config_entry_id", entryId);
        data.put("limit", FETCH_LIMIT);
        Map<String, Object> call = new HashMap<>();
        call.put("type", "call_service");
        call.put("domain", "swiss_public_transport");
        call.put("service", "fetch_connections");
        call.put("service_data", data);
        call.put("return_response", true);
        h.haCall(call, (ok, result, error) -> {
            List<Departure> departures = ok ? connections(result) : null;
            synchronized (this) {
                if (departures == null) {
                    fetched.remove(c.haConnection);
                    if (host != null) host.log("fetch_connections for " + c.haConnection + ": " + error);
                } else {
                    fetched.put(c.haConnection, new Fetched(now, departures));
                }
            }
            redraw.redraw();
        });
    }

    /** The service's response: {response: {connections: [{departure, delay, platform, line, ...}]}}. */
    static List<Departure> connections(Object result) {
        Object response = result instanceof Map ? ((Map<?, ?>) result).get("response") : null;
        Object list = response instanceof Map ? ((Map<?, ?>) response).get("connections") : null;
        if (!(list instanceof List)) return null;
        List<Departure> departures = new ArrayList<>();
        for (Object item : (List<?>) list) {
            if (!(item instanceof Map)) continue;
            Map<?, ?> m = (Map<?, ?>) item;
            Long at = IsoTime.parse(m.get("departure"));
            if (at == null) continue;
            Object delay = m.get("delay");
            departures.add(new Departure(at, null, delay instanceof Number ? ((Number) delay).intValue() : null,
                m.get("platform") instanceof String ? (String) m.get("platform") : "",
                m.get("line") instanceof String ? (String) m.get("line") : ""));
        }
        return departures;
    }

    private static boolean available(Map<?, ?> s) {
        Object state = s.get("state");
        return "available".equals(s.get("status")) && state instanceof String
            && !"unavailable".equals(state) && !"unknown".equals(state);
    }

    private static Integer number(Map<?, ?> s) {
        if (s == null || !available(s)) return null;
        try { return (int) Math.round(Double.parseDouble((String) s.get("state"))); }
        catch (NumberFormatException notNumber) { return null; }
    }

    private static boolean same(Object a, Object b) { return a == null ? b == null : a.equals(b); }
}
