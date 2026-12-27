// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/** The bar's rules without a host: windows, the leave hint, the line and the frame. */
public final class LogicTest {
    static final TimeZone ZONE = TimeZone.getTimeZone("Europe/Zurich");
    static final long MIN = 60_000L;

    /** 2026-11-02 is a Monday. */
    static long at(int day, int hour, int minute) {
        Calendar c = Calendar.getInstance(ZONE);
        c.clear();
        c.set(2026, Calendar.NOVEMBER, day, hour, minute, 0);
        return c.getTimeInMillis();
    }

    /** An instant given in UTC, so it doesn't depend on the zone code under test. */
    static long utc(int month, int day, int hour, int minute) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.clear();
        c.set(2026, month, day, hour, minute, 0);
        return c.getTimeInMillis();
    }

    static Map<String, Object> row(String name, String days, String window, int walk, int buffer, int minutes) {
        Map<String, Object> row = new HashMap<>();
        row.put("name", name);
        row.put("icon", "mdi:bus");
        row.put("days", days);
        row.put("window", window);
        row.put("walk", walk);
        row.put("buffer", buffer);
        row.put("minutes", minutes);
        row.put("tap", new HashMap<String, Object>());
        return row;
    }

    static Commute commute(String days, String window, int walk, int buffer, int minutes) {
        List<String> problems = new ArrayList<>();
        List<Commute> parsed = Commute.parse(Arrays.asList(row("Work", days, window, walk, buffer, minutes)), problems);
        assert problems.isEmpty() : problems;
        return parsed.get(0);
    }

    /** One train listed twice, as /connections does for two ways on from it, isn't its own next departure. */
    static void repeats() {
        long now = at(2, 7, 30);
        Commute c = Commute.parse(Arrays.asList(row("Work", "Mon–Fri", "07:00-08:00", 5, 2, 15)), new ArrayList<String>()).get(0);
        Departure train = new Departure(now + 12 * MIN, null, null, "", ""), again = new Departure(now + 12 * MIN, null, null, "", ""), later = new Departure(now + 27 * MIN, null, null, "", "");
        assert Line.of(c, new Snapshot(Arrays.asList(train, again, later), now, false), now, ZONE).then.equals("then 07:57");
        assert Line.of(c, new Snapshot(Arrays.asList(train, again), now, false), now, ZONE).then.isEmpty();
    }

    /** The bar's words: the device's language, English for any other, the same meaning in each. */
    static void words() {
        java.util.Locale before = java.util.Locale.getDefault();
        long now = at(2, 7, 30);
        Commute c = Commute.parse(Arrays.asList(row("Work", "Mon–Fri", "07:00-08:00", 5, 2, 15)), new ArrayList<String>()).get(0);
        Snapshot data = new Snapshot(Arrays.asList(new Departure(now + 12 * MIN, null, 2, "7", ""), new Departure(now + 27 * MIN, null, null, "", "")), now, false);
        Snapshot soon = new Snapshot(Arrays.asList(new Departure(now + 7 * MIN, null, null, "", "")), now, false);
        Snapshot gone = new Snapshot(Arrays.asList(new Departure(now + MIN, null, null, "", "")), now, false);
        Snapshot old = new Snapshot(data.departures, now - 7 * MIN, true);
        String[][] languages = {
            {"fr", "dans 14 min", "voie 7", "puis 07:57", "partez dans 6", "partez", "en attente des départs", "aucun départ à temps", "données d'il y a 7 min"},
            {"de", "in 14 Min.", "Gl. 7", "dann 07:57", "Aufbruch in 6", "jetzt los", "warte auf Abfahrten", "keine Abfahrt erreichbar", "Daten 7 Min. alt"},
            {"it", "tra 14 min", "bin. 7", "poi 07:57", "esci tra 6", "esci ora", "in attesa delle partenze", "nessuna partenza utile", "dati di 7 min fa"},
            {"es", "in 14 min", "pl. 7", "then 07:57", "leave in 6", "leave now", "waiting for departures", "no departure in reach", "data 7 min old"},
        };
        try {
            for (String[] w : languages) {
                java.util.Locale.setDefault(new java.util.Locale(w[0], "CH"));
                Line line = Line.of(c, data, now, ZONE);
                assert line.in.equals(w[1]) && line.platform.equals(w[2]) && line.then.equals(w[3]) && line.hint.equals(w[4]) : line.hint + line.in + line.platform + line.then;
                Line leaving = Line.of(c, soon, now, ZONE);
                assert leaving.hint.equals(w[5]) && leaving.hintTone == Line.Tone.ALERT : "the sensor goes by the tone: " + leaving.hint;
                assert Line.of(c, null, now, ZONE).hint.equals(w[6]);
                assert Line.of(c, gone, now, ZONE).hint.equals(w[7]);
                assert Line.of(c, old, now, ZONE).hint.equals(w[8]);
            }
            // Asked each time, so a change of language shows at the next redraw. Swiss German reads written German.
            java.util.Locale.setDefault(new java.util.Locale("gsw", "CH"));
            assert Words.now().leaveNow.equals("jetzt los");
            java.util.Locale.setDefault(java.util.Locale.ENGLISH);
            assert Words.now().leaveNow.equals("leave now");

            // A train's platform and a bus or tram's stop have different words.
            java.util.Locale.setDefault(java.util.Locale.GERMAN);
            assert Words.now().place("12").equals("Gl. 12") && Words.now().place("12A").equals("Gl. 12A") && Words.now().place("C").equals("Kante C");
            Snapshot bus = new Snapshot(Arrays.asList(new Departure(now + 12 * MIN, null, null, "C", "")), now, false);
            assert Line.of(c, bus, now, ZONE).platform.equals("Kante C");
            assert Line.of(c, new Snapshot(Arrays.asList(new Departure(now + 12 * MIN, null, null, "", "")), now, false), now, ZONE).platform.isEmpty();

            // Each language has every word, with the same value to fill in, and the tile follows.
            for (java.util.Locale l : new java.util.Locale[] {java.util.Locale.ENGLISH, java.util.Locale.FRENCH, java.util.Locale.GERMAN, java.util.Locale.ITALIAN}) {
                Words w = Words.of(l);
                for (String number : new String[] {w.leaveIn, w.in, w.age, w.upToDate}) assert number.contains("%d") : number;
                for (String text : new String[] {w.then, w.arrives, w.platform, w.stop, w.credit}) assert text.contains("%s") : text;
                java.util.Locale.setDefault(l);
                assert Outputs.tile(new ArrayList<Commute>(), new ArrayList<Line>(), false)[1].equals(w.noCommutes);
                assert Outputs.tile(Arrays.asList(c), new ArrayList<Line>(), false)[1].equals(w.waitingWindow);
                assert Outputs.tile(Arrays.asList(c), Arrays.asList(Line.of(c, data, now, ZONE)), false)[1].equals(w.oneUpToDate);
                assert Outputs.tile(Arrays.asList(c), Arrays.asList(Line.of(c, data, now, ZONE), Line.of(c, data, now, ZONE)), false)[1].equals(Words.fill(w.upToDate, 2));
            }
        } finally {
            java.util.Locale.setDefault(before);
        }
    }

    public static void main(String[] args) {
        words();
        repeats();
        schedules();
        summerTime();
        hints();
        lines();
        frames();
        System.out.println("LogicTest: ok");
    }

    static void schedules() {
        Schedule weekdays = Schedule.parse("Mon–Fri", "06:45-08:15");
        assert weekdays.contains(at(2, 6, 45), ZONE) : "the window opens on its first minute";
        assert weekdays.contains(at(2, 8, 14), ZONE);
        assert !weekdays.contains(at(2, 8, 15), ZONE) : "and is closed at its end";
        assert !weekdays.contains(at(2, 6, 44), ZONE);
        assert !weekdays.contains(at(7, 7, 0), ZONE) : "Saturday is not Mon–Fri";
        assert weekdays.contains(at(6, 7, 0), ZONE) : "Friday is";

        // A window across midnight belongs to the day it starts on.
        Schedule late = Schedule.parse("Friday", "22:30-00:30");
        assert late.crossesMidnight();
        assert late.contains(at(6, 23, 0), ZONE) : "Friday evening";
        assert late.contains(at(7, 0, 15), ZONE) : "Saturday just after midnight still counts as Friday's";
        assert !late.contains(at(7, 23, 0), ZONE) : "Saturday evening doesn't";
        assert !late.contains(at(6, 0, 15), ZONE) : "Friday just after midnight belongs to Thursday";

        // Saturday night into Sunday: the week wraps from Sunday back to Saturday.
        Schedule saturday = Schedule.parse("Saturday", "23:00-01:00");
        assert saturday.contains(at(7, 23, 30), ZONE) : "Saturday 23:30";
        assert saturday.contains(at(8, 0, 30), ZONE) : "Sunday 00:30 still counts as Saturday's";
        assert !saturday.contains(at(8, 23, 30), ZONE) : "Sunday 23:30 doesn't";
        assert !saturday.contains(at(9, 0, 30), ZONE) : "nor Monday 00:30";
        assert Schedule.parse("Sat–Sun", "9:05 – 10:00").contains(at(8, 9, 30), ZONE) : "one-digit hours, spaces and a dash";
        assert Schedule.DAY_OPTIONS.length == 11;
        for (String bad : new String[] {"", "7:00", "25:00-26:00", "07:60-08:00", "07:00-07:00"}) {
            try {
                Schedule.parse("Every day", bad);
                assert false : bad + " parsed";
            } catch (IllegalArgumentException expected) {
                assert expected.getMessage().contains("window") : expected.getMessage();
            }
        }
        try {
            Schedule.parse("Weekdays", "07:00-08:00");
            assert false;
        } catch (IllegalArgumentException expected) {}

        List<String> problems = new ArrayList<>();
        List<Commute> parsed = Commute.parse(Arrays.asList(row("Work", "Mon–Fri", "7-8", 5, 2, 15), row("", "Mon–Fri", "07:00-08:00", 5, 2, 15)), problems);
        assert parsed.size() == 1 && parsed.get(0).index == 1 && parsed.get(0).name.equals("Commute 2") : "a bad row is skipped, the next keeps its index";
        assert problems.equals(Arrays.asList("Work: the window \"7-8\" isn't HH:MM-HH:MM")) : problems;
        Map<String, Object> half = row("Half", "Mon–Fri", "07:00-08:00", 5, 2, 15);
        half.put("source", Commute.SWISS);
        half.put("from", "Bern");
        half.put("to", " ");
        List<String> incomplete = new ArrayList<>();
        assert Commute.parse(Arrays.asList(half), incomplete).isEmpty() && incomplete.equals(Arrays.asList("Half: From and To are both needed")) : incomplete;
        assert parsed.get(0).tapSetting().equals("commutes.1.tap") && !parsed.get(0).hasTap;

        // Fields a row doesn't have take the manifest's defaults.
        Map<String, Object> bare = new HashMap<>();
        bare.put("days", "Every day");
        bare.put("window", "07:00-08:00");
        Commute plain = Commute.parse(Arrays.asList(bare), problems).get(0);
        assert plain.walk == 5 && plain.buffer == 2 && plain.show == 15 && plain.icon.equals("mdi:train") && !plain.hasTap;
    }

    /**
     * Zurich is UTC+2 from the last Sunday of March to the last Sunday of
     * October. A window or a clock that used the zone's fixed offset would be
     * an hour off for those seven months.
     */
    static void summerTime() {
        // Monday 6 July: 07:42 local is 05:42 UTC.
        assert Line.clock(utc(Calendar.JULY, 6, 5, 42), ZONE).equals("07:42");
        Schedule weekdays = Schedule.parse("Mon–Fri", "06:45-08:15");
        assert weekdays.contains(utc(Calendar.JULY, 6, 4, 50), ZONE) : "06:50 in summer";
        assert !weekdays.contains(utc(Calendar.JULY, 6, 4, 40), ZONE) : "06:40 in summer";
        assert !weekdays.contains(utc(Calendar.JULY, 6, 6, 20), ZONE) : "08:20 in summer";

        // Sunday 29 March 2026: 02:00 CET becomes 03:00 CEST at 01:00 UTC.
        assert Line.clock(utc(Calendar.MARCH, 29, 0, 30), ZONE).equals("01:30");
        assert Line.clock(utc(Calendar.MARCH, 29, 1, 30), ZONE).equals("03:30");
        Schedule spring = Schedule.parse("Sunday", "03:00-04:00");
        assert spring.contains(utc(Calendar.MARCH, 29, 1, 30), ZONE) : "03:30 CEST";
        assert !spring.contains(utc(Calendar.MARCH, 29, 0, 30), ZONE) : "01:30 CET";

        // Sunday 25 October 2026: 03:00 CEST becomes 02:00 CET at 01:00 UTC, so 02:30 happens twice.
        assert Line.clock(utc(Calendar.OCTOBER, 25, 0, 30), ZONE).equals("02:30");
        assert Line.clock(utc(Calendar.OCTOBER, 25, 1, 30), ZONE).equals("02:30");
        Schedule autumn = Schedule.parse("Sunday", "02:00-03:00");
        assert autumn.contains(utc(Calendar.OCTOBER, 25, 0, 30), ZONE) && autumn.contains(utc(Calendar.OCTOBER, 25, 1, 30), ZONE);
        assert !autumn.contains(utc(Calendar.OCTOBER, 25, 2, 0), ZONE) : "03:00 CET";

        // Minutes count real time across the change: 01:55 CET to 03:05 CEST is 10 minutes.
        Commute c = commute("Every day", "01:00-04:00", 0, 0, 30);
        Line line = Line.of(c, new Snapshot(Arrays.asList(new Departure(utc(Calendar.MARCH, 29, 1, 5), null, null, "", "")),
            utc(Calendar.MARCH, 29, 0, 55), false), utc(Calendar.MARCH, 29, 0, 55), ZONE);
        assert line.time.equals("03:05") && line.in.equals("in 10 min") && line.hint.equals("leave in 10") : line.time + " " + line.in + " " + line.hint;
    }

    static void hints() {
        long now = at(2, 7, 30);
        // Walk 5, buffer 2: leave at 7:35 for a 7:42.
        Departure d = new Departure(at(2, 7, 42), null, null, "4", "S1");
        Hint h = Hint.of(d, 5, 2, 15, now);
        assert h.kind == Hint.Kind.LEAVE_IN && h.minutes == 5 : h.kind + " " + h.minutes;
        assert Hint.of(d, 5, 2, 4, now).kind == Hint.Kind.NONE : "more minutes away than the row's hint shows";
        assert Hint.of(d, 5, 2, 5, now).kind == Hint.Kind.LEAVE_IN : "exactly the row's minutes away shows the hint";
        // Rounded down: 4 min 30 s to go is "leave in 4".
        assert Hint.of(d, 5, 2, 15, now + 30_000L).minutes == 4;
        // Under a minute is "leave now", and so is using up the buffer.
        assert Hint.of(d, 5, 2, 15, at(2, 7, 34) + 30_000L).kind == Hint.Kind.LEAVE_NOW;
        assert Hint.of(d, 5, 2, 15, at(2, 7, 36)).kind == Hint.Kind.LEAVE_NOW;
        assert Hint.of(d, 5, 2, 15, at(2, 7, 37)).kind == Hint.Kind.LEAVE_NOW : "exactly the walk left is still reachable";
        assert Hint.of(d, 5, 2, 15, at(2, 7, 37) + 1).kind == Hint.Kind.UNREACHABLE;

        // A delay counts one minute less: +3 plans as +2.
        Departure late = new Departure(at(2, 7, 42), null, 3, "", "");
        assert late.expected() == at(2, 7, 45) && late.delayMinutes() == 3;
        assert Hint.planned(late) == at(2, 7, 44);
        assert Hint.of(late, 5, 2, 15, now).minutes == 7;
        // A prognosis wins over the delay field.
        Departure prognosed = new Departure(at(2, 7, 42), at(2, 7, 44), 9, "", "");
        assert prognosed.expected() == at(2, 7, 44) && prognosed.delayMinutes() == 2 && Hint.planned(prognosed) == at(2, 7, 43);
        // One minute late or less plans on time; early plans early.
        assert Hint.planned(new Departure(at(2, 7, 42), null, 1, "", "")) == at(2, 7, 42);
        assert Hint.planned(new Departure(at(2, 7, 42), at(2, 7, 41), null, "", "")) == at(2, 7, 41);
        assert new Departure(at(2, 7, 42), at(2, 7, 41), null, "", "").delayMinutes() == 0;
    }

    static void lines() {
        Commute c = commute("Mon–Fri", "06:45-08:15", 5, 2, 15);
        long now = at(2, 7, 30);
        assert Line.of(c, null, now, ZONE).hint.equals("waiting for departures");

        // 7:33 can't be reached on a 5-minute walk, so 7:42 takes the slot and 7:57 is "then".
        Snapshot data = new Snapshot(Arrays.asList(
            new Departure(at(2, 7, 57), null, 0, "4", ""),
            new Departure(at(2, 7, 33), null, 0, "4", ""),
            new Departure(at(2, 7, 42), null, 2, "4", "")), now - MIN, false);
        Line line = Line.of(c, data, now, ZONE);
        assert line.time.equals("07:42") && line.delay.equals("+2") && line.in.equals("in 14 min") : line.time + line.delay + line.in;
        assert line.hint.equals("leave in 6") && line.hintTone == Line.Tone.PRIMARY : line.hint;
        assert line.platform.equals("pl. 4") && line.then.equals("then 07:57") && !line.stale;
        assert line.leaveAt == at(2, 7, 36);

        // Stale data greys the line and replaces the hint with its age.
        Line old = Line.of(c, new Snapshot(data.departures, now - 7 * MIN, true), now, ZONE);
        assert old.stale && old.hint.equals("data 7 min old") && old.hintTone == Line.Tone.MUTED && old.leaveAt == Long.MAX_VALUE;
        assert old.time.equals("07:42") : "the times still show, greyed";

        Line none = Line.of(c, new Snapshot(Arrays.asList(new Departure(at(2, 7, 33), null, null, "", "")), now, false), now, ZONE);
        assert none.hint.equals("no departure in reach") && none.time.isEmpty();
        Line leave = Line.of(c, new Snapshot(Arrays.asList(new Departure(at(2, 7, 37), null, null, "", "")), now, false), now, ZONE);
        assert leave.hint.equals("leave now") && leave.hintTone == Line.Tone.ALERT && leave.then.isEmpty() && leave.platform.isEmpty();
        assert Line.clock(at(2, 0, 5), ZONE).equals("00:05");
    }

    static void frames() {
        List<String> problems = new ArrayList<>();
        List<Commute> commutes = Commute.parse(Arrays.asList(
            row("Work", "Mon–Fri", "07:00-08:00", 5, 2, 15),
            row("School", "Mon–Fri", "07:15-08:00", 3, 2, 15),
            row("Music", "Wednesday", "16:00-17:00", 5, 2, 15)), problems);
        Map<Integer, Snapshot> data = new HashMap<>();
        long now = at(2, 7, 30);
        data.put(0, new Snapshot(Arrays.asList(new Departure(at(2, 7, 50), null, null, "", "")), now, false));
        data.put(1, new Snapshot(Arrays.asList(new Departure(at(2, 7, 40), null, null, "", "")), now, false));
        Frame.Options list = new Frame.Options(false, false, false, false, false);

        assert Frame.of(list, commutes, data, at(2, 6, 0), ZONE, true, 0).mode == Frame.Mode.HIDDEN : "outside every window";
        assert Frame.of(list, commutes, data, now, ZONE, false, 0) == Frame.HIDDEN : "screen off";
        Frame expanded = Frame.of(list, commutes, data, now, ZONE, true, 0);
        assert expanded.mode == Frame.Mode.EXPANDED && expanded.lines.size() == 2 : "Music isn't on Mondays";
        assert expanded.depth == 8 + 2 * 32;
        assert Frame.of(list, commutes, data, at(2, 7, 5), ZONE, true, 0).depth == 40 : "one line before School's window";

        // School leaves first (7:35 against Work's 7:43), so the tab shows it.
        Frame.Options presence = new Frame.Options(false, false, true, false, true);
        Frame tab = Frame.of(presence, commutes, data, now, ZONE, true, 0);
        assert tab.mode == Frame.Mode.COLLAPSED && tab.depth == 0 && tab.lines.get(0).commute.name.equals("School");
        assert Frame.of(presence, commutes, data, now, ZONE, true, now + 1).mode == Frame.Mode.EXPANDED : "someone was just seen";

        // The rotating line: 16 s of School, the most urgent, then 8 s of Work.
        Frame.Options rotating = new Frame.Options(true, false, false, false, false);
        long cycle = at(2, 7, 30) - at(2, 7, 30) % 24_000L;
        assert Frame.of(rotating, commutes, data, cycle, ZONE, true, 0).depth == 40;
        assert Frame.of(rotating, commutes, data, cycle + 1_000, ZONE, true, 0).lines.get(0).commute.name.equals("Work");
        assert Frame.of(rotating, commutes, data, cycle + 9_000, ZONE, true, 0).lines.get(0).commute.name.equals("School");
        assert Frame.of(rotating, commutes, data, cycle + 23_999, ZONE, true, 0).lines.get(0).commute.name.equals("School");
        // With the urgent line first, its second 8 s still belong to it.
        List<Line> urgentFirst = Arrays.asList(expanded.lines.get(1), expanded.lines.get(0));
        assert Frame.turn(urgentFirst, cycle + 12_000).commute.name.equals("School");
        assert Frame.turn(urgentFirst, cycle + 20_000).commute.name.equals("Work");

        Map<String, Object> settings = new HashMap<>();
        assert Frame.Options.of(settings).equals(new Frame.Options(false, false, true, false, true)) : "the manifest's defaults";
        settings.put("layout", "One rotating line");
        settings.put("edge", "Bottom");
        settings.put("barForm", "Always expanded");
        settings.put("overScreensaver", true);
        assert Frame.Options.of(settings).equals(new Frame.Options(true, true, false, true, false));
        settings.put("barForm", "Small tab until tapped");
        assert Frame.Options.of(settings).equals(new Frame.Options(true, true, true, true, false)) : "a tab, and nothing seen expands it";
        settings.put("barForm", "Expand when someone is there");
        assert Frame.Options.of(settings).equals(new Frame.Options(true, true, true, true, true));
        assert !new Frame.Options(true, true, true, true, true).equals(new Frame.Options(true, true, true, true, false));
        assert !new Frame.Options(true, true, true, true, false).equals(new Frame.Options(true, true, false, true, false));
        // The old switch: on is the default form whatever was saved, off is always expanded.
        settings.put("presence", true);
        assert Frame.Options.of(settings).sensing && !Frame.Options.switchedOff(settings);
        settings.put("presence", false);
        assert Frame.Options.of(settings).equals(new Frame.Options(true, true, false, true, false)) && Frame.Options.switchedOff(settings);
    }
}
