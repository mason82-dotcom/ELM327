package de.roman.obddashboard;

import java.util.Locale;

/** Vorlesetexte für Kacheln und Verläufe (Android-frei, testbar). */
public final class A11yText {
    private A11yText() { }

    /** Sichtbarer Kurztext des Zustands einer Kachel; leer im Normalbereich. */
    public static String tileStateLabel(GaugeScale.Zone zone) {
        switch (zone) {
            case ALARM: return "ALARM";
            case WARN: return "WARNUNG";
            default: return "";
        }
    }

    /** „Titel: Wert, Warnbereich“; ohne Wert „kein Messwert“. */
    public static String tile(String title, String valueText, GaugeScale.Zone zone) {
        boolean none = valueText == null || valueText.trim().isEmpty() || de.roman.mercedesobdmonitor.ObdSession.INVALID_TEXT.equals(valueText.trim());
        String state = zone == GaugeScale.Zone.ALARM ? "Alarmbereich" : zone == GaugeScale.Zone.WARN ? "Warnbereich" : "";
        return title + ": " + (none ? "kein Messwert" : valueText.trim()) + (none || state.isEmpty() ? "" : ", " + state);
    }

    /** „Verlauf Titel, 0 bis 7000 U/min, zuletzt 850“ (ohne gültigen Wert „noch kein Wert“). */
    public static String trend(String title, double min, double max, String unit, double last) {
        String u = unit == null || unit.isEmpty() ? "" : " " + unit;
        return "Verlauf " + title + ", " + number(min) + " bis " + number(max) + u + ", "
                + (Double.isNaN(last) ? "noch kein Wert" : "zuletzt " + number(last) + u);
    }

    /** Zahl mit höchstens einer Nachkommastelle, deutsches Komma, ohne „,0“. */
    static String number(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9) return String.valueOf((long) Math.rint(v));
        return String.format(Locale.GERMANY, "%.1f", v);
    }
}
