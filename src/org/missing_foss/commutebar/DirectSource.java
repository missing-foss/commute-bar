// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import me.jxl.kiosk.plugins.PluginHost;

/**
 * Departures straight from a network, without Home Assistant: transport.opendata.ch,
 * described here, or another {@link Network}, which keeps the same rhythm.
 *
 * From and To are typed names. Each is looked up once with /locations, whose
 * first match gives the stop ID the requests use and the station name the status
 * reports, so the status and the bar can't disagree about which station it is.
 *
 * It asks only inside a window, with the screen on and the network up: every
 * 60 s while leaving is at most 20 minutes away, else every 3 minutes. Each ask
 * is one /connections request for four departures from the time the walk
 * reaches the stop, trimmed with fields[]. When /connections fails (an HTTP
 * error, no answer in 10 s, or no whole one in 30 s), it waits 2, 4, then 8 minutes before trying it
 * again, and asks the departure board at the from stop in between, keeping the
 * departures that pass the to stop: direct trains only, but live. An answer
 * older than 3 minutes is stale.
 *
 * Requests run on their own thread, never on the plugin's worker. Nothing a
 * request or its answer throws leaves that thread ({@link Guard}).
 */
final class DirectSource {
    static final String BASE = "https://transport.opendata.ch/v1/";
    /** The API answers in Swiss time and takes date and time in it too. */
    static final TimeZone SWISS = TimeZone.getTimeZone("Europe/Zurich");
    static final long SOON_MS = 60_000L, LATER_MS = 180_000L, SOON_WITHIN_MS = 20 * 60_000L;
    static final long STALE_MS = 180_000L;
    static final long[] BACKOFF_MS = {120_000L, 240_000L, 480_000L};
    static final int TIMEOUT_MS = 10_000;
    /** A whole request, from connecting to the answer's last byte. On the three networks the slowest measured took under a second. */
    static final int LIMIT_MS = 30_000;
    /** The longest answer read, unpacked. The longest one asked for, iRail's station list, is about 120 KB. */
    static final int MAX_ANSWER_BYTES = 2 * 1024 * 1024;
    /** Journeys kept for a commute, and asked for with a Lines filter, which leaves few of them: the API's most. */
    static final int SHOWN = 4, FILTERED = 16;
    static final String NO_ANSWER = "the transport API didn't answer";
    static final String USER_AGENT = "CommuteBar (+https://github.com/missing-foss/commute-bar)";
    static final String UNTRUSTED = "this Android doesn't trust the transport API's certificate";

    interface Http {
        /** The status code and body of a GET, or an IOException when nothing came back. */
        Answer get(String url) throws IOException;

        /** The same for a POST of a JSON body. Only the real client offers it; a test's fake says so if it's asked. */
        default Answer post(String url, String json) throws IOException {
            throw new IOException("no POST here");
        }
    }

    static final class Answer {
        final int code;
        final String body;
        Answer(int code, String body) { this.code = code; this.body = body; }
    }

    interface Redraw { void redraw(); }

    private final Http http;
    private final Executor runner;
    /** The networks, by the option that names each. Each keeps what it caches, such as iRail's station list. */
    private final Map<String, Network> networks = new HashMap<>();
    private final Redraw redraw;
    private PluginHost host;
    private boolean networkUp = true;
    /** Per route, network, from and to as typed, and lines: commutes with the same route share one. */
    private final Map<String, Route> routes = new HashMap<>();
    /** By network and the name as typed: the same name can be a station on two networks. */
    private final Map<String, Place> places = new HashMap<>();

    /** A name typed into From or To, and what /locations made of it. */
    private static final class Place {
        final Network network;
        final String text;
        String id, name;
        /** The API answered, with no station. It won't change its mind until the name does. */
        boolean none;
        /** Why the last lookup got no answer, or null if it did, and when the next may go out. */
        String failure;
        long retryAt;
        int failures;
        boolean inFlight;
        Place(Network network, String text) { this.network = network; this.text = text; }
        boolean settled() { return id != null || none; }
    }

    /** One line for the plugin's status. */
    static final class Report {
        final String text;
        final boolean problem;
        Report(String text, boolean problem) { this.text = text; this.problem = problem; }
    }

    static final class Route {
        List<Departure> departures;
        /** Those the same answer marked as cancelled. */
        List<Departure> cancelled = java.util.Collections.emptyList();
        long answeredAt;
        long nextDue;
        /** When /connections may be tried again after failing, and how often it has failed in a row. */
        long connectionsAfter;
        /** When the last request went out. */
        long askedAt = Long.MIN_VALUE / 2;
        int failures, boardFailures;
        boolean inFlight;
        /** What the status says about the last request, or null if it brought departures. */
        String problem;
    }

    DirectSource(Redraw redraw) { this(redraw, new Http() {
        public Answer get(String url) throws IOException { return fetch(url, null); }
        public Answer post(String url, String json) throws IOException { return fetch(url, json); }
    }, Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "commute-bar-http");
        t.setDaemon(true);
        return t;
    })); }

    DirectSource(Redraw redraw, Http http, Executor runner) {
        this.redraw = redraw;
        this.http = http;
        this.runner = task -> runner.execute(() -> Guard.run(task, this::failed));
        for (Network n : new Network[] {new Swiss(), new IrailNetwork(), new EnturNetwork()}) networks.put(n.name(), n);
    }

    /** A task's own failures end in its status; this is for one that couldn't even get there. */
    private synchronized void failed(Throwable failure) {
        if (host != null) host.log("Departures: " + failure);
    }

    synchronized void start(PluginHost host) { this.host = host; }

    synchronized void stop() { host = null; }

    synchronized void network(boolean up) {
        networkUp = up;
        // Back on the network, the next tick looks up what it couldn't reach.
        if (up) for (Place p : places.values()) p.retryAt = 0;
    }

    /** Keeps the routes and the names these commutes use, and looks up the new names. A save tries failed lookups again at once. */
    void configure(List<Commute> commutes, long now) {
        Set<String> routeKeys = new HashSet<>(), names = new HashSet<>();
        for (Commute c : commutes) {
            if (!c.direct()) continue;
            routeKeys.add(key(c));
            names.add(place(c, c.from));
            names.add(place(c, c.to));
        }
        List<Place> due;
        synchronized (this) {
            routes.keySet().retainAll(routeKeys);
            places.keySet().retainAll(names);
            due = due(names, Long.MAX_VALUE);
        }
        lookUp(due, now);
    }

    /** Called each tick, so a lookup that got no answer tries again even outside a window, after 2, 4, then every 8 minutes. */
    void retry(long now) {
        List<Place> due;
        synchronized (this) { due = due(new ArrayList<>(places.keySet()), now); }
        lookUp(due, now);
    }

    private List<Place> due(Iterable<String> names, long now) {
        List<Place> due = new ArrayList<>();
        if (host == null) return due;
        for (String name : names) {
            String text = name.substring(name.indexOf('|') + 1);
            Network network = networks.get(name.substring(0, name.indexOf('|')));
            if (text.isEmpty() || network == null) continue;
            // Known even offline, so the retry finds it once the network is back.
            Place p = places.get(name);
            if (p == null) { p = new Place(network, text); places.put(name, p); }
            if (!networkUp || p.settled() || p.inFlight || now < p.retryAt) continue;
            p.inFlight = true;
            due.add(p);
        }
        return due;
    }

    private void lookUp(List<Place> due, long now) {
        for (Place p : due) runner.execute(() -> lookUp(p, now));
    }

    private void lookUp(Place p, long asked) {
        String[] station = null;
        boolean answered = false;
        String problem = null, why = null;
        try {
            station = p.network.lookUp(http, p.text, asked);
            answered = true;
        } catch (Network.Failed failed) {
            problem = failed.getMessage();
            why = NO_ANSWER;
        } catch (Throwable failed) {
            // An Error too: an answer can use up the memory or the stack, and the name must not stay in flight.
            problem = failed.getClass().getSimpleName() + ": " + failed.getMessage();
            why = why(failed);
        }
        synchronized (this) {
            p.inFlight = false;
            p.failure = why;
            if (station != null) { p.id = station[0]; p.name = station[1]; }
            else if (answered) p.none = true;
            else p.retryAt = asked + BACKOFF_MS[Math.min(p.failures++, BACKOFF_MS.length - 1)];
            if (problem != null && host != null) host.log("Looking up \"" + p.text + "\": " + problem);
        }
        redraw.redraw();
    }

    /**
     * The words for the status. Android 7.0 lacks the root the API's certificate chains to, which only a newer
     * Android cures: a handshake refused because the path didn't validate. Any other TLS failure is just no answer.
     */
    static String why(Throwable failed) {
        if (!(failed instanceof javax.net.ssl.SSLHandshakeException)) return NO_ANSWER;
        for (Throwable t = failed.getCause(); t != null; t = t.getCause()) {
            if (t instanceof java.security.cert.CertPathValidatorException) return UNTRUSTED;
        }
        return NO_ANSWER;
    }

    /** /locations: {stations: [{id, name}]}, best match first. The ID and name of the first, or null for none. */
    static String[] firstStation(String body) {
        Object list = Json.at(Json.parse(body), "stations");
        if (!(list instanceof List)) throw new IllegalArgumentException("no stations in the answer");
        for (Object item : (List<?>) list) {
            Object id = Json.at(item, "id"), name = Json.at(item, "name");
            if (id instanceof String && name instanceof String && !((String) id).isEmpty()) return new String[] {(String) id, (String) name};
        }
        return null;
    }

    /**
     * What the status says about a direct commute's stations and, while it's open
     * (polls stop outside its window, so a last answer would go stale), its departures.
     */
    synchronized Report report(Commute c, boolean open) {
        Place from = places.get(place(c, c.from)), to = places.get(place(c, c.to));
        if (from == null || to == null) return new Report(c.name + ": looking up the stations.", false);
        List<String> none = new ArrayList<>();
        if (from.none) none.add(from.text);
        if (to.none && !to.text.equals(from.text)) none.add(to.text);
        if (!none.isEmpty()) {
            String names = none.size() == 1 ? "\"" + none.get(0) + "\"" : "\"" + none.get(0) + "\" or \"" + none.get(1) + "\"";
            return new Report(c.name + ": no station found for " + names + ".", true);
        }
        boolean unknown = !from.settled() || !to.settled();
        if (!networkUp && unknown) return new Report(c.name + ": stations not checked yet, no network.", true);
        String failure = from.failure != null ? from.failure : to.failure;
        if (failure != null) return new Report(c.name + ": stations not checked yet, " + failure + ".", true);
        if (unknown) return new Report(c.name + ": looking up the stations.", false);
        if (from.id.equals(to.id)) return new Report(c.name + ": From and To are the same station, " + from.name + ".", true);
        // The network named, so a name found on the wrong one shows at once.
        String route = c.name + ": " + from.name + " \u2192 " + to.name + (c.lines.isEmpty() ? "" : ", lines " + c.linesText) + ", found on " + c.network + ".";
        Route r = routes.get(key(c));
        if (r == null || !open) return new Report(route, false);
        if (!networkUp) return new Report(route + " No departures now: no network.", true);
        return r.problem == null ? new Report(route, false) : new Report(route + " " + r.problem, true);
    }

    /** Commutes with the same stops but different lines want different answers. */
    static String key(Commute c) { return c.network + "|" + c.from + "|" + c.to + "|" + c.lines; }

    /** A typed name on the commute's network. */
    static String place(Commute c, String text) { return c.network + "|" + text; }

    /**
     * The refresh command: every route is due now, but never sooner than a
     * minute after its last request, so a button pressed again and again, or an
     * automation, stays within one request a minute. A failing /connections
     * still waits its backoff.
     */
    synchronized void refresh() {
        for (Route r : routes.values()) r.nextDue = Math.min(r.nextDue, r.askedAt + SOON_MS);
    }

    /** What the last answer says now, or null before any. */
    synchronized Snapshot snapshot(Commute c, long now) {
        Route r = routes.get(key(c));
        if (r == null || r.departures == null) return null;
        return new Snapshot(r.departures, r.cancelled, r.answeredAt, now - r.answeredAt > STALE_MS);
    }

    /** Called each redraw for a commute that is open on the bar. Asks if an answer is due. */
    void poll(Commute c, long now) {
        final boolean board;
        final Route r;
        final String from, to;
        final Network network = networks.get(c.network);
        synchronized (this) {
            if (host == null || !networkUp || network == null) return;
            Place start = places.get(place(c, c.from)), end = places.get(place(c, c.to));
            if (start == null || end == null || start.id == null || end.id == null || start.id.equals(end.id)) return;
            from = start.id;
            to = end.id;
            String key = key(c);
            Route existing = routes.get(key);
            if (existing == null) { existing = new Route(); routes.put(key, existing); }
            r = existing;
            if (r.inFlight || now < r.nextDue) return;
            r.inFlight = true;
            r.askedAt = now;
            board = now < r.connectionsAfter;
            // A network without a board waits out the backoff instead: answer() sets nextDue to its end.
            if (board && network.boardUrl(from) == null) { r.inFlight = false; return; }
        }
        String url = board ? network.boardUrl(from) : network.connectionsUrl(c, from, to, now);
        String body = board ? null : network.connectionsBody(c, from, to, now);
        runner.execute(() -> answer(c, network, to, r, board, url, body, now));
    }

    private void answer(Commute c, Network network, String to, Route r, boolean board, String url, String body, long asked) {
        List<Departure> departures = null, cancelled = java.util.Collections.emptyList();
        String problem = null, why = NO_ANSWER;
        try {
            Answer a = body == null ? http.get(url) : http.post(url, body);
            if (a.code == 200) {
                if (!board) cancelled = network.cancelled(a.body, c.lines);
                departures = board ? network.board(a.body, to, c.lines) : network.connections(a.body, c.lines);
            }
            else problem = "HTTP " + a.code;
        } catch (Throwable failed) {
            // Whatever goes wrong, an Error too, the route asks again later rather than staying in flight.
            problem = failed.getClass().getSimpleName() + ": " + failed.getMessage();
            why = why(failed);
        }
        synchronized (this) {
            r.inFlight = false;
            // An empty board says nothing about the route: it holds direct trains only, so the failed search's reason stands.
            if (departures == null) r.problem = "No departures now: " + why + ".";
            else if (!departures.isEmpty()) r.problem = null;
            else if (!board) r.problem = c.lines.isEmpty() ? "No connections found between them." : "No journey found on lines " + c.linesText + ".";
            if (departures != null) {
                r.departures = departures;
                r.cancelled = cancelled;
                r.answeredAt = asked;
                if (board) r.boardFailures = 0;
                else { r.failures = 0; r.connectionsAfter = 0; }
                r.nextDue = asked + (soon(c, departures, asked) ? SOON_MS : LATER_MS);
            } else if (board) {
                r.nextDue = asked + BACKOFF_MS[Math.min(r.boardFailures++, BACKOFF_MS.length - 1)];
            } else {
                r.connectionsAfter = asked + BACKOFF_MS[Math.min(r.failures++, BACKOFF_MS.length - 1)];
                // The departure board fills in at the usual pace while /connections waits; without one, the route waits too.
                r.nextDue = network.boardUrl(from(c)) != null ? asked + SOON_MS : r.connectionsAfter;
            }
            if (problem != null && host != null) host.log((board ? "Departure board" : "Connections") + " for " + c.name + ": " + problem);
        }
        redraw.redraw();
    }

    /** Whether leaving for the first departure in reach is at most 20 minutes away. */
    static boolean soon(Commute c, List<Departure> departures, long now) {
        for (Departure d : departures) {
            if (Hint.of(d, c.walk, c.buffer, c.show, now).kind == Hint.Kind.UNREACHABLE) continue;
            return Hint.leaveAt(d, c.walk, c.buffer) - now <= SOON_WITHIN_MS;
        }
        return false;
    }

    static String connectionsUrl(Commute c, String from, String to, long now) {
        Calendar at = Calendar.getInstance(SWISS);
        at.setTimeInMillis(now + c.walk * 60_000L);
        return BASE + "connections?from=" + enc(from) + "&to=" + enc(to) + "&limit=" + (c.lines.isEmpty() ? SHOWN : FILTERED)
            + String.format(Locale.ROOT, "&date=%04d-%02d-%02d&time=%02d:%02d", at.get(Calendar.YEAR), at.get(Calendar.MONTH) + 1,
                at.get(Calendar.DAY_OF_MONTH), at.get(Calendar.HOUR_OF_DAY), at.get(Calendar.MINUTE))
            + fields("connections/from/departure", "connections/from/delay", "connections/from/platform",
                "connections/from/prognosis/departure", "connections/from/prognosis/platform", "connections/products",
                "connections/to/arrival", "connections/to/prognosis/arrival",
                "connections/sections/journey/category", "connections/sections/journey/number",
                "connections/sections/departure/departure", "connections/sections/departure/delay", "connections/sections/departure/platform",
                "connections/sections/departure/prognosis/departure", "connections/sections/departure/prognosis/platform");
    }

    static String boardUrl(String from) {
        return BASE + "stationboard?id=" + enc(from) + "&limit=30"
            + fields("stationboard/stop/departure", "stationboard/stop/delay", "stationboard/stop/platform",
                "stationboard/stop/prognosis/departure", "stationboard/category", "stationboard/number",
                "stationboard/passList/station/id");
    }

    private static String fields(String... names) {
        StringBuilder out = new StringBuilder();
        for (String n : names) out.append("&fields%5B%5D=").append(enc(n));
        return out.toString();
    }

    /**
     * /connections, keeping the journeys on the wanted lines. At most four. A journey departs
     * with its first vehicle: it may start with a walk, which has no journey and isn't a departure.
     * A journey without sections departs from its top-level from.
     */
    static List<Departure> connections(String body, List<String> lines) {
        Object list = Json.at(Json.parse(body), "connections");
        if (!(list instanceof List)) throw new IllegalArgumentException("no connections in the answer");
        List<Departure> out = new ArrayList<>();
        for (Object item : (List<?>) list) {
            Object first = null;
            List<String> vehicles = new ArrayList<>();
            Object sections = Json.at(item, "sections");
            if (sections instanceof List) for (Object section : (List<?>) sections) {
                String label = label(Json.at(section, "journey", "category"), Json.at(section, "journey", "number"));
                if (label.isEmpty()) continue;
                if (first == null) first = section;
                vehicles.add(label);
            }
            if (!uses(vehicles, lines)) continue;
            Object from = first != null ? Json.at(first, "departure") : Json.at(item, "from");
            Long planned = IsoTime.parse(Json.at(from, "departure"));
            if (planned == null) continue;
            Object platform = Json.at(from, "prognosis", "platform");
            if (!(platform instanceof String)) platform = Json.at(from, "platform");
            Object product = Json.at(item, "products", 0);
            String line = first != null ? vehicles.get(0) : product instanceof String ? (String) product : "";
            out.add(new Departure(planned, IsoTime.parse(Json.at(from, "prognosis", "departure")), minutes(Json.at(from, "delay")),
                platform instanceof String ? (String) platform : "", line,
                IsoTime.parse(Json.at(item, "to", "arrival")), IsoTime.parse(Json.at(item, "to", "prognosis", "arrival"))));
            if (out.size() == SHOWN) break;
        }
        return out;
    }

    /** A vehicle's category and number, such as "IR 16". Empty for a walk. */
    private static String label(Object category, Object number) {
        return ((category instanceof String ? (String) category : "") + " " + (number instanceof String ? (String) number : "")).trim();
    }

    /** Whether the vehicles include the wanted lines in that order, other vehicles around them or not. */
    static boolean uses(List<String> vehicles, List<String> lines) {
        int wanted = 0;
        for (String vehicle : vehicles) {
            if (wanted == lines.size()) break;
            if (Commute.matches(vehicle, lines.get(wanted))) wanted++;
        }
        return wanted == lines.size();
    }

    /** /stationboard, keeping the departures whose stops include the to stop, on the wanted lines. At most four. */
    static List<Departure> board(String body, String to, List<String> lines) {
        Object list = Json.at(Json.parse(body), "stationboard");
        if (!(list instanceof List)) throw new IllegalArgumentException("no stationboard in the answer");
        List<Departure> out = new ArrayList<>();
        for (Object item : (List<?>) list) {
            Object pass = Json.at(item, "passList");
            boolean reaches = false;
            if (pass instanceof List) for (Object p : (List<?>) pass) if (to.equals(Json.at(p, "station", "id"))) reaches = true;
            if (!reaches) continue;
            Object stop = Json.at(item, "stop");
            Long planned = IsoTime.parse(Json.at(stop, "departure"));
            if (planned == null) continue;
            Object platform = Json.at(stop, "platform");
            String line = label(Json.at(item, "category"), Json.at(item, "number"));
            if (!uses(java.util.Collections.singletonList(line), lines)) continue;
            out.add(new Departure(planned, IsoTime.parse(Json.at(stop, "prognosis", "departure")), minutes(Json.at(stop, "delay")),
                platform instanceof String ? (String) platform : "", line));
            if (out.size() == SHOWN) break;
        }
        return out;
    }

    private static Integer minutes(Object value) {
        return value instanceof Number ? (int) Math.round(((Number) value).doubleValue()) : null;
    }

    static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); }
        catch (UnsupportedEncodingException impossible) { throw new IllegalStateException(impossible); }
    }

    /**
     * The headers of a request to url. Every request names the app and where its
     * source lives, as iRail asks; Entur asks for its own header as well.
     */
    static Map<String, String> headers(String url) {
        Map<String, String> h = new java.util.LinkedHashMap<>();
        h.put("Accept", "application/json");
        h.put("User-Agent", USER_AGENT);
        if (url.startsWith("https://api.entur.io/")) h.put("ET-Client-Name", EnturNetwork.CLIENT_NAME);
        return h;
    }

    /**
     * The real request: a GET, or a POST of json, with 10 s to connect, 10 s for each wait
     * and 30 s in all. An answer over a limit, in size or in time, is an IOException.
     */
    static Answer fetch(String url, String json) throws IOException { return fetch(url, json, LIMIT_MS); }

    static Answer fetch(String url, String json, long limitMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(TIMEOUT_MS);
        for (Map.Entry<String, String> h : headers(url).entrySet()) c.setRequestProperty(h.getKey(), h.getValue());
        // The read timeout starts again with each byte, so an answer that trickles in needs a limit of
        // its own. Disconnecting from another thread ends a wait for the headers too.
        java.util.concurrent.atomic.AtomicBoolean late = new java.util.concurrent.atomic.AtomicBoolean();
        Thread limit = new Thread(() -> Guard.run(() -> {
            try { Thread.sleep(limitMs); } catch (InterruptedException done) { return; }
            late.set(true);
            c.disconnect();
        }, failure -> {}), "commute-bar-http-limit");
        limit.setDaemon(true);
        limit.start();
        try {
            if (json != null) {
                byte[] bytes = json.getBytes("UTF-8");
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                c.setFixedLengthStreamingMode(bytes.length);
                java.io.OutputStream out = c.getOutputStream();
                out.write(bytes);
                out.close();
            }
            int code = c.getResponseCode();
            InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (in != null) {
                byte[] buffer = new byte[8192];
                for (int n; (n = in.read(buffer)) > 0; ) {
                    if (late.get()) throw new IOException("cut off");
                    if (out.size() + n > MAX_ANSWER_BYTES) throw new IOException("the answer is over " + MAX_ANSWER_BYTES + " bytes");
                    out.write(buffer, 0, n);
                }
                in.close();
            }
            return new Answer(code, out.toString("UTF-8"));
        } catch (IOException | RuntimeException failure) {
            if (late.get()) throw new IOException("no whole answer in " + limitMs / 1000 + " s", failure);
            throw failure;
        } finally {
            limit.interrupt();
            c.disconnect();
        }
    }

    /** The stop ID a commute's from name found, for a network's board, or null before it's known. */
    private synchronized String from(Commute c) {
        Place p = places.get(place(c, c.from));
        return p == null ? null : p.id;
    }

    /** transport.opendata.ch, through the requests and readers above. */
    static final class Swiss implements Network {
        public String name() { return Commute.SWISS; }

        public String[] lookUp(Http http, String text, long now) throws IOException {
            Answer a = http.get(BASE + "locations?type=station&query=" + enc(text));
            if (a.code != 200) throw new Network.Failed(a.code);
            return firstStation(a.body);
        }

        public String connectionsUrl(Commute c, String from, String to, long now) { return DirectSource.connectionsUrl(c, from, to, now); }

        public List<Departure> connections(String body, List<String> lines) { return DirectSource.connections(body, lines); }

        public String boardUrl(String from) { return DirectSource.boardUrl(from); }

        public List<Departure> board(String body, String to, List<String> lines) { return DirectSource.board(body, to, lines); }
    }
}
