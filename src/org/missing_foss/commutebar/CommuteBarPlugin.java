// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import me.jxl.kiosk.plugins.KioskPlugin;
import me.jxl.kiosk.plugins.OverlaySpec;
import me.jxl.kiosk.plugins.PluginHost;

/**
 * The commute bar: one long-lived overlay at the top or bottom edge, with the
 * dashboard kept clear of it. It shows only inside a commute's window, expands
 * when someone is in front of the kiosk and collapses to a tab after.
 * A ticker redraws it every second, since the minutes and the rotating line
 * move with the clock. The same departures go to the dashboard card as card data
 * ({@link Card}). Departures come from {@link HaSource} or {@link DirectSource}.
 */
public final class CommuteBarPlugin implements KioskPlugin {
    static final String BAR = "bar";
    /** The tab's distance from the edge and the corner, in dp. */
    static final int TAB_INSET = 12, TAB_DP = 32;

    interface Clock {
        long now();
        TimeZone zone();
    }

    private static final Clock SYSTEM = new Clock() {
        @Override public long now() { return System.currentTimeMillis(); }
        @Override public TimeZone zone() { return TimeZone.getDefault(); }
    };

    /** The most text the host's status takes. */
    private static final int MAX_STATUS = 1000;

    private final Clock clock;
    private final boolean ticks;
    private final BarView view = new BarView(this);
    private final HaSource ha = new HaSource(this::tick);
    private final DirectSource direct;
    private final Outputs outputs = new Outputs();
    /** The hide command: off the screen until no commute is open, then back for the next window. */
    private boolean dismissed;
    private PluginHost host;
    private ScheduledExecutorService ticker;
    private Frame.Options options = Frame.Options.of(Collections.<String, Object>emptyMap());
    private List<Commute> commutes = Collections.emptyList();
    private final Map<Integer, Snapshot> data = new HashMap<>();
    private boolean screenOn = true;
    /** A camera view is on screen (navigation.view): the bar steps aside. */
    private boolean cameraView;
    /** A native dashboard's popup, more info dialog or question is open (navigation.view): the same. */
    private boolean dialog;
    /** A native dashboard is on screen (navigation.view): Edge on Top moves to the bottom, clear of its title and close button. */
    private boolean nativeDashboard;
    /** Whether an event has said in this session what is on screen. */
    private boolean viewHeard;
    private long expandedUntil;
    /** How many of the plugin's dashboard cards are on screen now, and whether an event has said so in this session. */
    private int cardsShown;
    private boolean cardsHeard;
    /** The card data last published, so it is sent again only when it changes. */
    private Map<String, Object> cards;
    private boolean cardData = true;
    /** What the overlay was last shown with, so it is replaced only when its spec changes. */
    private String shownSpec = "";
    /** The insets last asked for, edge and depth, so they are sent again only when either changes. */
    private String reserved = "";
    /** The rows that didn't parse, for the status. */
    private List<String> skipped = Collections.emptyList();
    private String shownStatus = "";
    private boolean shownError;
    /** The last failure logged by {@link #failed}. */
    private String lastFailure = "";

    public CommuteBarPlugin() { this(SYSTEM, true); }

    CommuteBarPlugin(Clock clock, boolean ticks) {
        this.clock = clock;
        this.ticks = ticks;
        this.direct = new DirectSource(this::tick);
    }

    /** For tests: the direct source's requests go to http and run on runner. */
    CommuteBarPlugin(Clock clock, boolean ticks, DirectSource.Http http, java.util.concurrent.Executor runner) {
        this.clock = clock;
        this.ticks = ticks;
        this.direct = new DirectSource(this::tick, http, runner);
    }

    @Override
    public synchronized void start(PluginHost host, Map<String, Object> settings) {
        this.host = host;
        ha.start(host);
        direct.start(host);
        for (String event : new String[] {"screen.state", "device.network", "detection.person", "detection.presence", "detection.proximity", "navigation.view", "dashboard.cards"}) {
            // An older host may lack an event: before 2026.11.14 navigation.view is refused as unknown
            // (IllegalArgumentException), and the bar goes on without it.
            try { host.subscribe(event); } catch (UnsupportedOperationException | IllegalArgumentException olderHost) {}
        }
        configure(settings);
        askForCards();
        askForView();
        if (ticks && this.host != null) {
            ticker = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "commute-bar");
                t.setDaemon(true);
                return t;
            });
            // Guarded, since a tick that throws would be the last one: the bar would stand still.
            ticker.scheduleAtFixedRate(() -> guarded(this::tick), 1, 1, TimeUnit.SECONDS);
        }
    }

    /** Runs a task Kiosk Satellite doesn't guard: the ticker's, and what the bar's view does on the main thread. */
    void guarded(Runnable task) { Guard.run(task, this::failed); }

    /** Logs a failure once, not again each second while it lasts. */
    private synchronized void failed(Throwable failure) {
        String text = String.valueOf(failure);
        if (host == null || text.equals(lastFailure)) return;
        lastFailure = text;
        host.log("Commute Bar: " + text);
    }

    /** How many cards show already: the event only tells of changes, and wins if one came first. */
    private void askForCards() {
        if (host == null) return;
        try {
            host.executeCommand("getCardState", Collections.<String, Object>emptyMap(), (ok, data, error) -> {
                synchronized (this) {
                    if (!ok || cardsHeard || host == null || !(data instanceof Map)) return;
                    cardsShown = shown((Map<?, ?>) data);
                    if (cardsShown > 0) tick();
                }
            });
        } catch (UnsupportedOperationException | IllegalArgumentException olderHost) {}
    }

    /** What is on screen already, a native start dashboard for one: the event only tells of changes, and wins if one came first. */
    private void askForView() {
        if (host == null) return;
        try {
            host.executeCommand("getNavigationView", Collections.<String, Object>emptyMap(), (ok, data, error) -> {
                synchronized (this) {
                    if (!ok || viewHeard || host == null || !(data instanceof Map)) return;
                    navigated((Map<?, ?>) data);
                    tick();
                }
            });
        } catch (UnsupportedOperationException | IllegalArgumentException olderHost) {}
    }

    private void navigated(Map<?, ?> state) {
        // A camera view wants the whole screen: the bar steps aside until it closes.
        cameraView = "camera".equals(state.get("view"));
        // The bar's layer draws over a native dashboard's popups. An app before 2026.12.8 leaves this out.
        dialog = state.get("dialog") != null;
        // An app before 2026.12.41 leaves this out: the bar stays at the edge chosen.
        nativeDashboard = "native".equals(state.get("type"));
    }

    /** The edge the bar is drawn at. The room it reserves stays at the edge chosen, so the page under a native dashboard doesn't jump. */
    private boolean atBottom() { return options.bottom || nativeDashboard; }

    private static int shown(Map<?, ?> state) {
        Object shown = state.get("shown");
        return shown instanceof Number ? ((Number) shown).intValue() : 0;
    }

    /** Departures are asked for while someone could see them: the bar is on, or a card is on screen. */
    private boolean watched() { return !options.off || cardsShown > 0; }

    private void publishCards(java.util.Set<Integer> unmet, long now) {
        if (!cardData) return;
        Map<String, Object> next = Card.all(commutes, data, unmet, now, clock.zone());
        if (next.equals(cards)) return;
        try {
            host.publishCardData(Card.DATA, next);
            cards = next;
        } catch (UnsupportedOperationException olderHost) {
            cardData = false;
        } catch (IllegalStateException tooOften) {
            // Left as it was; the next redraw tries again.
        } catch (IllegalArgumentException refused) {
            host.log("Card: " + refused.getMessage());
            cards = next;
        }
    }

    /** Saves the old switch's off as its form, once. Until a host can save it, Options.of goes on reading the switch. */
    private void carryOver(Map<String, Object> settings) {
        if (!Frame.Options.switchedOff(settings)) return;
        Map<String, Object> values = new java.util.HashMap<>();
        values.put("barForm", Frame.Options.ALWAYS);
        values.put("presence", true);
        try {
            host.updateSettings(values);
        } catch (UnsupportedOperationException | LinkageError olderHost) {}
    }

    @Override
    public synchronized void configure(Map<String, Object> settings) {
        if (host == null) return;
        options = Frame.Options.of(settings);
        carryOver(settings);
        List<String> found = new ArrayList<>();
        commutes = Commute.parse(settings.get("commutes"), settings.get("defaultNetwork"), found);
        ha.configure(commutes);
        direct.configure(commutes, clock.now());
        skipped = found;
        // A new spec is needed when the edge or onTop changes.
        shownSpec = "";
        tick();
    }

    /** The commands the user can put in the drawer, on a gesture or on an ESPHome button. */
    @Override
    public synchronized void execute(String command, Map<String, Object> arguments) {
        if (host == null) return;
        switch (command) {
            case "show":
                dismissed = false;
                seen(clock.now());
                break;
            case "hide":
                dismissed = true;
                break;
            case "refresh":
                ha.refresh();
                direct.refresh();
                break;
            default:
                return;
        }
        tick();
    }

    @Override
    public synchronized void onEvent(String event, Map<String, Object> payload) {
        if (host == null) return;
        long now = clock.now();
        switch (event) {
            case "ks.screen.state":
                screenOn = !Boolean.FALSE.equals(payload.get("on"));
                break;
            case "ks.device.network":
                direct.network(!Boolean.FALSE.equals(payload.get("up")));
                break;
            case "ks.detection.person":
            case "ks.detection.proximity":
                if (options.sensing) seen(now);
                break;
            case "ks.detection.presence":
                if (options.sensing && Boolean.TRUE.equals(payload.get("present"))) seen(now);
                break;
            case "ks.navigation.view":
                viewHeard = true;
                navigated(payload);
                break;
            case "ks.dashboard.cards":
                cardsHeard = true;
                cardsShown = shown(payload);
                break;
            default:
                // HaSource redraws when one of its entities changes.
                ha.onEvent(event, payload);
                return;
        }
        tick();
    }

    /**
     * Skipped rows, a line for each commute with its stations and when it shows,
     * and why the bar is empty if it is. Sent only when it changes.
     */
    private void updateStatus(boolean empty, java.util.Set<Integer> unmet, long now) {
        StringBuilder text = new StringBuilder();
        for (String problem : skipped) text.append(text.length() == 0 ? "Skipped, " : "; ").append(problem);
        if (text.length() > 0) text.append('.');
        boolean error = !skipped.isEmpty(), inWindow = false;
        for (Commute c : commutes) {
            boolean open = c.schedule.contains(now, clock.zone());
            inWindow |= open;
            String line = c.name + ":";
            if (c.direct()) {
                DirectSource.Report report = direct.report(c, open && watched());
                line = report.text;
                error |= report.problem;
            }
            line += " " + c.schedule.label + ".";
            if (open && unmet.contains(c.index)) line += " Off until its Only when entity is " + c.conditionState + ".";
            text.append(text.length() == 0 ? "" : "\n").append(line);
        }
        if (options.off && !commutes.isEmpty()) text.append("\nThe bar is off: departures are asked for only while a card is on screen.");
        else if (empty && !commutes.isEmpty()) text.append("\nThe bar is empty now: ").append(inWindow ? "no commute's Only when holds." : "no commute is in its window.");
        else if (dismissed) text.append("\nHidden until the next window.");
        String status = text.length() > MAX_STATUS ? text.substring(0, MAX_STATUS) : text.toString();
        if (status.equals(shownStatus) && error == shownError) return;
        try { host.status(status, error); } catch (UnsupportedOperationException olderHost) {}
        shownStatus = status;
        shownError = error;
    }

    /** Someone is in front of the kiosk: stay expanded until a minute after the last sign of them. */
    private void seen(long now) {
        expandedUntil = Math.max(expandedUntil, now + Frame.PRESENCE_MS);
    }

    /** Redraws the bar for now: replaces the overlay only when its spec changes, and the insets only when its depth does. */
    synchronized void tick() {
        if (host == null) return;
        long now = clock.now();
        direct.retry(now);
        java.util.Set<Integer> unmet = new java.util.HashSet<>();
        data.clear();
        for (Commute c : commutes) {
            if (!ha.conditionMet(c)) unmet.add(c.index);
            if (!c.haConnection.isEmpty()) data.put(c.index, ha.snapshot(c, now));
            else if (c.direct()) data.put(c.index, direct.snapshot(c, now));
        }
        // Every open commute, drawn or not: for the sensors, the tile and the hide command.
        Frame all = Frame.of(new Frame.Options(false, false, false, false, false), commutes, data, unmet, now, clock.zone(), true, 0);
        if (all.mode == Frame.Mode.HIDDEN) dismissed = false;
        Frame frame = dismissed ? Frame.HIDDEN : Frame.of(options, commutes, data, unmet, now, clock.zone(), screenOn, expandedUntil);
        // A network that isn't asked has nothing to say: its commutes read as they do outside their window.
        List<Line> known = all.lines;
        if (!watched()) {
            known = new ArrayList<>();
            for (Line l : all.lines) if (!l.commute.direct()) known.add(l);
        }
        String[] verdict = Outputs.tile(commutes, known, !all.lines.isEmpty());
        try {
            outputs.publish(host, commutes, known, verdict[0], verdict[1], now);
        } catch (RuntimeException refused) {
            host.log("Readings: " + refused.getMessage());
        }
        publishCards(unmet, now);
        for (Commute c : commutes) {
            if (unmet.contains(c.index) || !screenOn || !watched() || !c.schedule.contains(now, clock.zone())) continue;
            if (!c.haConnection.isEmpty()) ha.maybeFetch(c, frame.mode == Frame.Mode.EXPANDED || cardsShown > 0, now);
            else if (c.direct()) direct.poll(c, now);
        }
        // Over a camera view or a popup the bar is hidden but its insets stay: the dashboard under it doesn't move.
        boolean drawn = frame.mode != Frame.Mode.HIDDEN && !cameraView && !dialog;
        String spec = !drawn ? "hidden" : frame.mode + "/" + frame.depth + "/" + atBottom() + "/" + options.overScreensaver;
        try {
            if (!spec.equals(shownSpec)) {
                if (!drawn) host.hideOverlay(BAR);
                else host.showOverlay(BAR, spec(frame), view);
                shownSpec = spec;
            }
            String insets = (options.bottom ? "bottom " : "top ") + frame.depth;
            if (!insets.equals(reserved)) {
                // Home Assistant pads the dashboard by this much, so its first or last cards stay clear of the bar.
                if (options.bottom) host.setContentInsets(0, 0, 0, frame.depth);
                else host.setContentInsets(0, frame.depth, 0, 0);
                reserved = insets;
            }
        } catch (UnsupportedOperationException olderHost) {
            // Said once, then the bar stays away: without overlays there is nothing to draw.
            host.status("Commute Bar needs a newer Kiosk Satellite.", true);
            stopTicker();
            host = null;
            return;
        }
        updateStatus(all.mode == Frame.Mode.HIDDEN, unmet, now);
        view.show(frame);
    }

    OverlaySpec spec(Frame frame) {
        OverlaySpec spec;
        if (frame.mode == Frame.Mode.COLLAPSED) {
            spec = OverlaySpec.at(atBottom() ? OverlaySpec.BOTTOM_RIGHT : OverlaySpec.TOP_RIGHT)
                .size(OverlaySpec.WRAP, TAB_DP).inset(TAB_INSET);
        } else {
            spec = OverlaySpec.at(atBottom() ? OverlaySpec.BOTTOM : OverlaySpec.TOP).size(OverlaySpec.FILL, frame.depth);
        }
        spec.closeOnBack(false).onTop(options.overScreensaver);
        if (!options.overScreensaver) {
            // The views layer keeps the bar over the calendar, the Music Library and the other pages
            // (Kiosk Satellite 2026.11.14 and later). An older host has no layer(): the bar stays in
            // the dashboard layer, as it always was there.
            try { spec.layer(OverlaySpec.LAYER_VIEWS); } catch (NoSuchMethodError olderHost) {}
        }
        return spec;
    }

    /**
     * A tap on the bar's line for a commute, or on its tab. Outside Kiosk Satellite's guards: a
     * session that ended between the tap and the call must not end the app.
     */
    void clicked(Commute commute, boolean tab) {
        guarded(() -> { if (tab) tabTapped(); else tapped(commute); });
    }

    /** A tap on a line runs the action the user chose for that commute, if any. */
    void tapped(Commute commute) {
        PluginHost h;
        synchronized (this) { h = host; }
        if (h == null || !commute.hasTap) return;
        h.runAction(commute.tapSetting(), (ok, result, error) -> {
            if (!ok) h.log("Tap action for " + commute.name + ": " + error);
        });
    }

    /** A tap on the tab expands the bar for a minute. */
    synchronized void tabTapped() {
        if (host == null) return;
        seen(clock.now());
        tick();
    }

    @Override
    public synchronized void stop() {
        // Kiosk Satellite removes the overlay and the insets when the session ends.
        stopTicker();
        ha.stop();
        direct.stop();
        // A new session starts with no status on the host's side, so the next one is sent.
        shownStatus = "";
        shownError = false;
        lastFailure = "";
        // The card data ended with the session, and the next one hears of its cards anew.
        cards = null;
        cardsShown = 0;
        cardsHeard = false;
        // What is on screen is asked anew too.
        cameraView = false;
        dialog = false;
        nativeDashboard = false;
        viewHeard = false;
        host = null;
    }

    private void stopTicker() {
        if (ticker != null) ticker.shutdownNow();
        ticker = null;
    }
}
