// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * What the dashboard card says about each commute, as card data. Every text is
 * ready made here, in the device's language: the template in
 * assets/cards/commute.json only places them. A card doesn't go away as the bar
 * does, so outside its window a commute says when it is next shown.
 */
final class Card {
    /** The key the template reads the data under. */
    static final String DATA = "commutes";
    /** The values of the card's Commute setting: the most urgent, then each place in the plugin's list. */
    static final String URGENT = "urgent";
    static final String[] PLACES = {"first", "second", "third"};
    /** The small card's main line, in the template's text sizes: as drawn with room, and never smaller than. */
    static final int FULL_SIZE = 22, LEAST_SIZE = 15;
    /** The width a small card has for its words on the narrowest dashboards, in dp, and a letter's share of the text size. */
    private static final double ROOM = 120, LETTER = 0.49;
    /** Where a departure would stand while there is none. */
    static final String NONE = "–";

    private Card() {}

    /** One face for each value of the Commute setting. unmet holds the commutes whose condition doesn't hold now. */
    static Map<String, Object> all(List<Commute> commutes, Map<Integer, Snapshot> data, Set<Integer> unmet, long now, TimeZone zone) {
        Words words = Words.now();
        Map<String, Object> out = new HashMap<>();
        for (String place : PLACES) out.put(place, missing(commutes.isEmpty() ? words.noCommutes : words.notSetUp));
        List<Line> open = new ArrayList<>();
        Commute soonest = null;
        Schedule.Opening first = null;
        for (Commute c : commutes) {
            Map<String, Object> face;
            Schedule.Opening opening = c.schedule.next(now, zone);
            if (!unmet.contains(c.index) && c.schedule.contains(now, zone)) {
                Line line = Line.of(c, data.get(c.index), now, zone);
                open.add(line);
                face = open(line, words);
            } else {
                face = closed(c, opening, words);
            }
            if (first == null || opening.before(first)) {
                first = opening;
                soonest = c;
            }
            if (c.index < PLACES.length) out.put(PLACES[c.index], face);
        }
        out.put(URGENT, !open.isEmpty() ? open(Frame.mostUrgent(open), words)
            : soonest != null ? closed(soonest, first, words) : missing(words.noCommutes));
        return out;
    }

    /** A commute in its window: what to do leads, or the departure itself while there is plenty of time. */
    private static Map<String, Object> open(Line l, Words words) {
        boolean calm = l.stale || l.time.isEmpty(), hint = !calm && !l.hint.isEmpty();
        Map<String, Object> f = face(l.commute.name, l.commute.icon, calm,
            hint ? l.hint : l.time.isEmpty() ? NONE : l.time,
            calm ? "muted" : l.hintTone == Line.Tone.ALERT ? "alert" : l.hintTone == Line.Tone.PRIMARY ? "primary" : "normal");
        f.put("time", hint ? l.time : "");
        // Old data keeps its departure and says its age: a delay or a platform could be wrong by now.
        f.put("late", calm ? "" : l.delay);
        f.put("away", calm ? "" : l.in);
        f.put("platform", calm ? "" : l.platform);
        f.put("note", calm ? l.hint : "");
        f.put("small", calm ? l.hint : hint ? l.platform : joined(l.in, l.platform));
        f.put("cancelled", l.cancelled);
        f.put("after", l.stale ? l.then : joined(l.then, l.arrival));
        if (!Frame.credits(Collections.singletonList(l)).isEmpty()) f.put("credit", Words.fill(words.credit, "Entur"));
        return f;
    }

    /** A commute outside its window, or whose condition doesn't hold: when its window next opens. */
    private static Map<String, Object> closed(Commute c, Schedule.Opening opening, Words words) {
        Map<String, Object> f = face(c.name, c.icon, true, words.day(opening.daysAhead, opening.day), "muted");
        String window = String.format(java.util.Locale.ROOT, words.fromTo, c.schedule.startClock(), c.schedule.endClock());
        f.put("note", window);
        f.put("small", window);
        return f;
    }

    /** A place in the list with no commute that can be shown. */
    private static Map<String, Object> missing(String why) {
        Map<String, Object> f = face("Commute Bar", "mdi:train", true, NONE, "muted");
        f.put("note", why);
        f.put("small", why);
        return f;
    }

    /** Every key is always there, so the template never meets a missing one. */
    private static Map<String, Object> face(String name, String icon, boolean calm, String big, String tone) {
        Map<String, Object> f = new HashMap<>();
        for (String key : new String[] {"time", "late", "away", "platform", "note", "small", "cancelled", "after", "credit"}) f.put(key, "");
        f.put("name", name);
        f.put("icon", icon);
        f.put("calm", calm);
        f.put("big", big);
        f.put("tone", tone);
        f.put("fit", fit(big));
        return f;
    }

    /**
     * The text size at which the small card's main line fits, whatever the
     * dashboard. A template can't measure, and a cut line would lose its end:
     * the minutes in "partez dans 14".
     */
    static int fit(String big) {
        return big.isEmpty() ? FULL_SIZE : (int) Math.max(LEAST_SIZE, Math.min(FULL_SIZE, ROOM / (LETTER * big.length())));
    }

    private static String joined(String a, String b) {
        return a.isEmpty() ? b : b.isEmpty() ? a : a + " · " + b;
    }
}
