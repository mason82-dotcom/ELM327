package de.roman.obddashboard;

import de.roman.mercedesobdmonitor.LiveWarnings;
import de.roman.mercedesobdmonitor.ObdSession;

/**
 * Regeln für die Kacheln der LIVE-Seite, getrennt von den Views, damit sie ohne Gerät getestet werden (Android-frei):
 * Farbe nach Schwellen, Anzeigetext der ATF-Kachel bei abgeschaltetem Getriebe-live. Die Farbe kommt immer
 * zusätzlich zu Text und Vorlesetext ({@link A11yText}), nie allein.
 */
public final class TileRules {
    private TileRules() { }

    /** Schriftfarbe der Kachel für eine Zone: Warn- bzw. Alarmfarbe, sonst die normale Schriftfarbe. */
    public static int stateColor(GaugeScale.Zone zone) {
        return zone == GaugeScale.Zone.ALARM ? Palette.ALARM : zone == GaugeScale.Zone.WARN ? Palette.WARN : Palette.LIGHT;
    }

    /** Schriftfarbe einer Kachel mit Schwellen; {@code NaN} als Wert oder als Schwelle = nicht ausgelöst. */
    public static int tileColor(double value, double warnFrom, double alarmFrom) {
        return stateColor(GaugeScale.zone(value, warnFrom, alarmFrom));
    }

    /** true, wenn die Kachel mindestens eine Schwelle hat (sonst bleibt sie unverändert). */
    public static boolean hasThresholds(double warnFrom, double alarmFrom) {
        return !(Double.isNaN(warnFrom) && Double.isNaN(alarmFrom));
    }

    /** ATF-Kachel: Warn-/Alarmfarbe ab den Schwellen der Warnleiste; ohne Wert die normale Farbe. */
    public static int atfColor(Double celsius) {
        if (celsius == null) return Palette.LIGHT;
        return celsius >= LiveWarnings.ATF_ALARM ? Palette.ALARM : celsius >= LiveWarnings.ATF_WARN ? Palette.WARN : Palette.LIGHT;
    }

    /** Ist Getriebe live aus (Grund bekannt) und der Wert ungültig, zeigt die ATF-Kachel „aus“ statt „–“. */
    public static boolean atfOff(String valueText, String transmissionNote) {
        return transmissionNote != null && ObdSession.INVALID_TEXT.equals(valueText);
    }

    /** Sichtbarer Text der ATF-Kachel. */
    public static String atfTileText(String valueText, String transmissionNote) {
        return atfOff(valueText, transmissionNote) ? "aus" : valueText;
    }

    /** Vorlesetext der ATF-Kachel: bei „aus“ der Grund, sonst der Wert. */
    public static String atfTileDescription(String title, String valueText, String transmissionNote) {
        return title + ": " + (atfOff(valueText, transmissionNote) ? transmissionNote : valueText);
    }
}
