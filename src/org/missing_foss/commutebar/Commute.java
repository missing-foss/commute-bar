// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** One row of the `commutes` setting, as configure receives it. */
final class Commute {
    /** The row's place in the list, which names its tap action: commutes.N.tap. */
    final int index;
    final String name, icon;
    final int walk, buffer, show;
    final Schedule schedule;
    /** Whether the user chose a tap action. Its contents are the app's, so they're not kept. */
    final boolean hasTap;
    static final String HOME_ASSISTANT = "Home Assistant", SWISS = "Swiss open transport";
    /** The source that follows the top-level Default network, and that setting's value while none is chosen. */
    static final String DEFAULT = "Default network", NONE_CHOSEN = "Choose a network";
    /** The networks a commute can ask directly, by the option that names each. */
    static final List<String> NETWORKS = java.util.Arrays.asList(SWISS, IrailNetwork.NAME, EnturNetwork.NAME);
    static final String CHOOSE = "Choose a network in the settings";
    /** The Home Assistant connection's departure sensor, or empty for a direct commute. */
    final String haConnection;
    /** The direct source's stations as typed, or empty for a Home Assistant commute. */
    final String from, to;
    /** The Lines setting as typed, and its lines to match, in order. Empty for no filter, and always for Home Assistant. */
    final String linesText;
    final List<String> lines;
    /** Whether the line shows the arrival. Direct commutes only: Home Assistant's sensors have none. */
    final boolean showArrival;
    /** The network a direct commute asks, one of NETWORKS, or empty for Home Assistant. */
    final String network;
    /** An entity whose state must equal conditionState for the commute to show, or empty for none. */
    final String condition, conditionState;

    private Commute(int index, String name, String icon, int walk, int buffer, int show, Schedule schedule, boolean hasTap,
                    String network, String haConnection, String from, String to, String linesText, boolean showArrival, String condition, String conditionState) {
        this.index = index;
        this.name = name;
        this.icon = icon;
        this.walk = walk;
        this.buffer = buffer;
        this.show = show;
        this.schedule = schedule;
        this.hasTap = hasTap;
        this.network = network;
        this.haConnection = haConnection;
        this.from = from;
        this.to = to;
        this.linesText = linesText;
        this.lines = lines(linesText);
        this.showArrival = showArrival;
        this.condition = condition;
        this.conditionState = conditionState;
    }

    String tapSetting() { return "commutes." + index + ".tap"; }

    /** Whether the row asks a network directly rather than Home Assistant. */
    boolean direct() { return !network.isEmpty(); }

    /** The rows that parse, in order, with no default network. */
    static List<Commute> parse(Object value, List<String> problems) { return parse(value, NONE_CHOSEN, problems); }

    /**
     * The rows that parse, in order. Each row that doesn't adds a message to problems:
     * a row on Default network while none is chosen among them, so it's never polled.
     */
    static List<Commute> parse(Object value, Object defaultNetwork, List<String> problems) {
        List<Commute> commutes = new ArrayList<>();
        if (!(value instanceof List)) return commutes;
        List<?> rows = (List<?>) value;
        for (int i = 0; i < rows.size(); i++) {
            if (!(rows.get(i) instanceof Map)) continue;
            Map<?, ?> row = (Map<?, ?>) rows.get(i);
            String name = text(row.get("name"));
            String label = name.isEmpty() ? "Commute " + (i + 1) : name;
            try {
                String network = network(row.get("source"), defaultNetwork);
                boolean direct = !network.isEmpty();
                Schedule schedule = Schedule.parse(text(row.get("days")), text(row.get("window")));
                if (direct && (text(row.get("from")).isEmpty() || text(row.get("to")).isEmpty())) throw new IllegalArgumentException("From and To are both needed");
                String icon = text(row.get("icon"));
                Object tap = row.get("tap");
                commutes.add(new Commute(i, label, icon.isEmpty() ? "mdi:train" : icon,
                    number(row.get("walk"), 5), number(row.get("buffer"), 2), number(row.get("minutes"), 15),
                    schedule, tap instanceof Map && !((Map<?, ?>) tap).isEmpty(),
                    // Hidden fields keep their values: read only the ones the row's source shows.
                    network, direct ? "" : text(row.get("haConnection")), direct ? text(row.get("from")) : "", direct ? text(row.get("to")) : "", direct ? text(row.get("lines")) : "", direct && Boolean.TRUE.equals(row.get("arrival")),
                    text(row.get("condition")), text(row.get("conditionState"))));
            } catch (IllegalArgumentException problem) {
                problems.add(label + ": " + problem.getMessage());
            }
        }
        return commutes;
    }

    /**
     * The network a row's source names, resolving Default network, or empty for Home Assistant.
     * A row without a source predates the choice, so it is a Home Assistant one, whatever the manifest's default for new rows.
     */
    static String network(Object source, Object defaultNetwork) {
        if (source == null || HOME_ASSISTANT.equals(source)) return "";
        if (NETWORKS.contains(source)) return (String) source;
        if (DEFAULT.equals(source)) {
            if (NETWORKS.contains(defaultNetwork)) return (String) defaultNetwork;
            throw new IllegalArgumentException(CHOOSE);
        }
        throw new IllegalArgumentException("no network called \"" + source + "\"");
    }

    private static List<String> lines(String text) {
        List<String> out = new ArrayList<>();
        for (String part : text.split(",")) {
            String line = normal(part);
            if (!line.isEmpty()) out.add(line);
        }
        return out;
    }

    private static String normal(String line) {
        return line.replaceAll("\\s", "").toUpperCase(java.util.Locale.ROOT);
    }

    /** Whether a vehicle such as "IC 1" is the wanted line, given as its number or as category and number. */
    static boolean matches(String vehicle, String wanted) {
        return normal(vehicle).equals(wanted) || normal(vehicle.substring(vehicle.indexOf(' ') + 1)).equals(wanted);
    }

    private static String text(Object value) {
        return value instanceof String ? ((String) value).trim() : "";
    }

    private static int number(Object value, int fallback) {
        return value instanceof Number ? (int) Math.round(((Number) value).doubleValue()) : fallback;
    }
}
