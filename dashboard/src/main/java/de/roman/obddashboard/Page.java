package de.roman.obddashboard;

/**
 * Seiten des Dashboards: vier Reiter (LIVE, GRAPH, DTC, INFO) und ihre Unterseiten. Legt fest, welcher Reiter
 * hervorgehoben ist und wohin ZURÜCK (Knopf, Geste, Taste) führt (aus DashboardActivity herausgelöst, Refactoring
 * 01.12.2026).
 */
enum Page {
    LIVE, GRAPH, DTC, INFO, VALUES, MODE06, INSPECTION, TRIM, DTC_DETAILS, ANALYSIS, TRIPS, PLAN;

    /** Reiter, unter dem diese Seite hervorgehoben wird. */
    Page tab() {
        switch (this) {
            case VALUES: case MODE06: case TRIM: case ANALYSIS: case TRIPS: return LIVE;
            case INSPECTION: case DTC_DETAILS: return DTC;
            case PLAN: return INFO;
            default: return this;
        }
    }

    /** Übergeordnete Seite (wie der ZURÜCK-Knopf), null für die Reiter selbst. */
    Page parent() {
        switch (this) {
            case VALUES: return LIVE;
            case MODE06: case TRIM: case ANALYSIS: case TRIPS: return VALUES;
            case INSPECTION: case DTC_DETAILS: return DTC;
            case PLAN: return INFO;
            default: return null;
        }
    }
}
