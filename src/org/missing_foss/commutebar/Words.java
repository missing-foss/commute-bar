// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import java.util.Locale;

/**
 * The bar's own words, in the device's language, with English for any other.
 * The status on the plugin's page stays in English with its settings.
 * Nothing may read these to decide anything: Outputs goes by Line.Tone.
 */
final class Words {
    private static final Words
        EN = new Words(0, "leave now", "leave in %d", "in %d min", "then %s", "arrives %s", "pl. %s", "pl. %s",
            "waiting for departures", "no departure in reach", "data %d min old",
            "No commutes set up", "Waiting for a commute's window", "1 commute, up to date", "%d commutes, up to date", "Data from %s"),
        FR = new Words(60, "partez", "partez dans %d", "dans %d min", "puis %s", "arrivée %s", "voie %s", "quai %s",
            "en attente des départs", "aucun départ à temps", "données d'il y a %d min",
            "Aucun trajet configuré", "En attente de la plage horaire d'un trajet", "1 trajet, à jour", "%d trajets, à jour", "Données\u00a0: %s"),
        DE = new Words(60, "jetzt los", "Aufbruch in %d", "in %d Min.", "dann %s", "Ankunft %s", "Gl. %s", "Kante %s",
            "warte auf Abfahrten", "keine Abfahrt erreichbar", "Daten %d Min. alt",
            "Keine Fahrten eingerichtet", "Wartet auf das Zeitfenster einer Fahrt", "1 Fahrt, aktuell", "%d Fahrten, aktuell", "Daten: %s"),
        IT = new Words(20, "esci ora", "esci tra %d", "tra %d min", "poi %s", "arrivo %s", "bin. %s", "corsia %s",
            "in attesa delle partenze", "nessuna partenza utile", "dati di %d min fa",
            "Nessun tragitto configurato", "In attesa della fascia oraria di un tragitto", "1 tragitto, aggiornato", "%d tragitti, aggiornati", "Dati: %s");

    /** How much wider, in dp, this language needs a screen to be than English does, for each thing the bar drops by width. */
    final int wider;
    final String leaveNow, leaveIn, in, then, arrives, platform, stop, waiting, noDeparture, age, noCommutes, waitingWindow, oneUpToDate, upToDate, credit;

    private Words(int wider, String leaveNow, String leaveIn, String in, String then, String arrives, String platform, String stop, String waiting,
                  String noDeparture, String age, String noCommutes, String waitingWindow, String oneUpToDate, String upToDate, String credit) {
        this.wider = wider;
        this.leaveNow = leaveNow;
        this.leaveIn = leaveIn;
        this.in = in;
        this.then = then;
        this.arrives = arrives;
        this.platform = platform;
        this.stop = stop;
        this.waiting = waiting;
        this.noDeparture = noDeparture;
        this.age = age;
        this.noCommutes = noCommutes;
        this.waitingWindow = waitingWindow;
        this.oneUpToDate = oneUpToDate;
        this.upToDate = upToDate;
        this.credit = credit;
    }

    /** Asked for each time: the device's language can change while the plugin runs. */
    static Words now() { return of(Locale.getDefault()); }

    static Words of(Locale locale) {
        switch (locale.getLanguage()) {
            case "fr": return FR;
            // Swiss German has its own code, and written German is what a Swiss reader expects on a screen.
            case "de": case "gsw": return DE;
            case "it": return IT;
            default: return EN;
        }
    }

    /** A number is a train's platform, a letter a bus or tram stop's: the API doesn't say which. */
    String place(String platform) {
        return fill(Character.isDigit(platform.charAt(0)) ? this.platform : stop, platform);
    }

    static String fill(String text, Object value) { return String.format(Locale.ROOT, text, value); }
}
