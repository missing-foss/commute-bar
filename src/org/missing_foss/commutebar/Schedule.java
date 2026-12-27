// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.util.Calendar;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * When a commute shows: a set of weekdays and a daily window. A window that
 * ends before it starts crosses midnight, and belongs to the day it starts on.
 * Uses Calendar, since java.time arrived in Android 8 and the plugin runs on 7.
 */
final class Schedule {
    /** The `days` setting's options, in the manifest's order. */
    static final String[] DAY_OPTIONS = {
        "Every day", "Mon–Fri", "Mon–Sat", "Sat–Sun",
        "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday",
    };
    private static final Pattern WINDOW = Pattern.compile("\\s*([01]?\\d|2[0-3]):([0-5]\\d)\\s*[-–]\\s*([01]?\\d|2[0-3]):([0-5]\\d)\\s*");

    /** Indexed by Calendar.SUNDAY (1) to Calendar.SATURDAY (7). */
    private final boolean[] days;
    final int start, end;
    /** The days and the window as the user would read them, such as "Mon–Fri, 06:45-08:15". */
    final String label;

    private Schedule(boolean[] days, int start, int end, String label) {
        this.days = days;
        this.start = start;
        this.end = end;
        this.label = label;
    }

    /** Throws IllegalArgumentException, with a message for the user, if either value doesn't parse. */
    static Schedule parse(String daysOption, String window) {
        boolean[] days = days(daysOption);
        Matcher m = WINDOW.matcher(window == null ? "" : window);
        if (!m.matches()) throw new IllegalArgumentException("the window \"" + window + "\" isn't HH:MM-HH:MM");
        int start = Integer.parseInt(m.group(1)) * 60 + Integer.parseInt(m.group(2));
        int end = Integer.parseInt(m.group(3)) * 60 + Integer.parseInt(m.group(4));
        if (start == end) throw new IllegalArgumentException("the window \"" + window + "\" is empty");
        return new Schedule(days, start, end, daysOption + ", " + clock(start) + "-" + clock(end));
    }

    private static String clock(int minutes) {
        return String.format(java.util.Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60);
    }

    private static boolean[] days(String option) {
        boolean[] d = new boolean[8];
        int[] week = {Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY};
        int index = -1;
        for (int i = 0; i < DAY_OPTIONS.length; i++) if (DAY_OPTIONS[i].equals(option)) index = i;
        switch (index) {
            case 0: for (int day : week) d[day] = true; break;
            case 1: for (int i = 0; i < 5; i++) d[week[i]] = true; break;
            case 2: for (int i = 0; i < 6; i++) d[week[i]] = true; break;
            case 3: d[Calendar.SATURDAY] = d[Calendar.SUNDAY] = true; break;
            case -1: throw new IllegalArgumentException("the days \"" + option + "\" aren't an option");
            default: d[week[index - 4]] = true;
        }
        return d;
    }

    /** When the window next opens. */
    static final class Opening {
        /** 0 for later today, up to 7 for the same weekday next week. */
        final int daysAhead;
        /** Calendar.SUNDAY to Calendar.SATURDAY. */
        final int day;
        /** Minutes since midnight. */
        final int start;

        Opening(int daysAhead, int day, int start) {
            this.daysAhead = daysAhead;
            this.day = day;
            this.start = start;
        }

        boolean before(Opening other) {
            return daysAhead != other.daysAhead ? daysAhead < other.daysAhead : start < other.start;
        }
    }

    /** The next opening after this instant. A window open now counts from its next day. */
    Opening next(long now, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone);
        c.setTimeInMillis(now);
        int minute = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        int today = c.get(Calendar.DAY_OF_WEEK);
        for (int ahead = 0; ahead < 7; ahead++) {
            int day = (today - 1 + ahead) % 7 + 1;
            if (days[day] && (ahead > 0 || minute < start)) return new Opening(ahead, day, start);
        }
        // Only today's weekday, and its window has opened already.
        return new Opening(7, today, start);
    }

    String startClock() { return clock(start); }

    String endClock() { return clock(end); }

    boolean crossesMidnight() { return end < start; }

    /** Whether the window is open at this instant, in this time zone. */
    boolean contains(long now, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone);
        c.setTimeInMillis(now);
        int minute = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        int today = c.get(Calendar.DAY_OF_WEEK);
        int yesterday = today == Calendar.SUNDAY ? Calendar.SATURDAY : today - 1;
        if (!crossesMidnight()) return days[today] && minute >= start && minute < end;
        return (days[today] && minute >= start) || (days[yesterday] && minute < end);
    }
}
