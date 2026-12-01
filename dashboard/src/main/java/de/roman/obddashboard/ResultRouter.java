package de.roman.obddashboard;

import de.roman.mercedesobdmonitor.ObdSession;

/**
 * Ordnet Meldungen der Sitzung einer Dashboard-Seite zu (Android-frei, testbar).
 * Diagnose-Ergebnisse kommen mit der Operation, die sie erzeugt hat ({@link ObdSession.Listener#onResult}),
 * und landen eindeutig auf ihrer Seite – ohne Zeitfenster oder Titelvergleich. Anleitungen des
 * Fuel-Trim-Tests und des Warmlauf-Checks bleiben Dialoge, weil sie eine Handlung verlangen.
 */
public final class ResultRouter {
    public enum Target {
        DTC_DETAILS(Page.DTC_DETAILS, true, false),
        MODE06(Page.MODE06, true, false),
        INSPECTION(Page.INSPECTION, true, false),
        MONITOR_TESTS(Page.MODE06, true, false),
        /** Anleitungen verlangen eine Handlung (z. B. Drehzahl anheben): gespeichert und als Dialog, Seite bleibt. */
        TRIM(null, true, true),
        PROFILE(Page.ANALYSIS, false, false),
        ATF(Page.ANALYSIS, false, false),
        STARTER(Page.TRIM, false, false),
        CAN_MONITOR(Page.ANALYSIS, false, false),
        KWP(Page.ANALYSIS, false, false),
        /** Gewöhnlicher Dialog: nichts gespeichert. */
        DIALOG(null, false, true);

        private final Page page;
        private final boolean withTitle;
        private final boolean dialog;

        Target(Page page, boolean withTitle, boolean dialog) {
            this.page = page;
            this.withTitle = withTitle;
            this.dialog = dialog;
        }

        /** Seite, die das Ergebnis zeigt, oder null (Seite bleibt). */
        Page page() {
            return page;
        }

        /** Ob das Ergebnis für seine Seite gespeichert wird (alle außer {@link #DIALOG}). */
        boolean stored() {
            return this != DIALOG;
        }

        /** Gespeicherter Text: mit Titel als Überschrift oder nur die Meldung (die Seite hat schon eine). */
        String storedText(String title, String message) {
            return withTitle ? title + "\n\n" + message : message;
        }

        /** Ob zusätzlich ein Dialog erscheint. */
        boolean dialog() {
            return dialog;
        }
    }

    private ResultRouter() { }

    /** @param op Operation des Ergebnisses oder {@code null} für einen gewöhnlichen Dialog */
    public static Target route(ObdSession.Op op, String title) {
        if (op != null) {
            switch (op) {
                case DTC: return Target.DTC_DETAILS;
                case MISFIRE: return Target.MODE06;
                case INSPECTION: return Target.INSPECTION;
                case MONITOR_TESTS: return Target.MONITOR_TESTS;
                case PROFILE: return Target.PROFILE;
                case ATF: return Target.ATF;
                case STARTER: return Target.STARTER;
                case CAN_MONITOR: return Target.CAN_MONITOR;
                case KWP: return Target.KWP;
                default: break;
            }
        }
        String t = title == null ? "" : title;
        if (t.startsWith("Fuel-Trim") || t.startsWith("Leerlaufmessung") || t.startsWith("Warmlauf")
                || t.startsWith("Motor noch nicht warm")) return Target.TRIM;
        return Target.DIALOG;
    }
}
