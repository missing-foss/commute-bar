// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.util.Calendar;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the ISO 8601 times Home Assistant and transport.opendata.ch send, such
 * as 2026-10-30T21:08:00+01:00. java.time arrived in Android 8; a small parser
 * keeps the accepted forms explicit and tested.
 */
final class IsoTime {
    private static final Pattern ISO = Pattern.compile(
        "(\\d{4})-(\\d{2})-(\\d{2})[T ](\\d{2}):(\\d{2})(?::(\\d{2})(?:\\.\\d+)?)?(Z|[+-]\\d{2}:?\\d{2})");

    private IsoTime() {}

    /** Epoch milliseconds, or null for anything that isn't a full time with an offset. */
    static Long parse(Object value) {
        if (!(value instanceof String)) return null;
        Matcher m = ISO.matcher(((String) value).trim());
        if (!m.matches()) return null;
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.clear();
        c.set(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)) - 1, Integer.parseInt(m.group(3)),
            Integer.parseInt(m.group(4)), Integer.parseInt(m.group(5)), m.group(6) == null ? 0 : Integer.parseInt(m.group(6)));
        long at = c.getTimeInMillis();
        String zone = m.group(7);
        if (!zone.equals("Z")) {
            String digits = zone.replace(":", "");
            int minutes = Integer.parseInt(digits.substring(1, 3)) * 60 + Integer.parseInt(digits.substring(3, 5));
            at -= (zone.charAt(0) == '-' ? -1 : 1) * minutes * 60_000L;
        }
        return at;
    }
}
