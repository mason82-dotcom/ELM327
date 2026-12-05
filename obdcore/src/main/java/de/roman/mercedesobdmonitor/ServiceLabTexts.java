package de.roman.mercedesobdmonitor;

import java.util.List;

/**
 * Texte des Service-Labors (Android-frei, testbar). Das Labor zeigt nur an und simuliert: Es gibt hier keinen
 * Weg zu ELM327 oder Fahrzeug ({@link ServiceActionLab}, {@link RoofLab}).
 */
public final class ServiceLabTexts {
    private ServiceLabTexts() { }

    public static final String TITLE = "SERVICE-LABOR · NUR ANZEIGE UND SIMULATION";
    public static final String ROOF_MENU = "Schiebedach öffnen/schließen – nur Simulation";
    public static final String RESEARCH_MENU = "Serviceaktionen – Forschungsstand";
    public static final String NO_VEHICLE_COMMAND = "KEIN Befehl an ELM327 oder Fahrzeug.";

    /** Aktionen der Dach-Simulation; die Reihenfolge entspricht {@link RoofLab.Action} plus Hindernis. */
    public static String[] roofActionLabels() {
        return new String[] {"ÖFFNEN (SIMULATION)", "SCHLIESSEN (SIMULATION)", "KIPPEN (SIMULATION)",
                "STOPP (SIMULATION)", "Hindernis simulieren / entfernen"};
    }

    public static String roofResult(String result) {
        return result + "\n\n" + NO_VEHICLE_COMMAND;
    }

    public static String obstacleResult(boolean blocked) {
        return "SIMULATION: Hindernis " + (blocked ? "gesetzt – Schließen und Kippen werden verweigert"
                : "entfernt");
    }

    public static String readinessLabel(ServiceActionLab.Readiness r) {
        return r == ServiceActionLab.Readiness.RESEARCH_ONLY ? "Nur Recherche" : "Am Fahrzeug zu verifizieren";
    }

    /** Eintrag der Liste: Name der Aktion und Stand. */
    public static String[] catalogLabels(List<ServiceActionLab.Proposal> catalog) {
        String[] out = new String[catalog.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = catalog.get(i).label + " – " + readinessLabel(catalog.get(i).readiness);
        }
        return out;
    }

    /** Detailtext einer Aktion: Stand, Voraussetzungen, Grenze und der Hinweis, dass nichts ausgeführt wird. */
    public static String detail(ServiceActionLab.Proposal p) {
        StringBuilder b = new StringBuilder();
        b.append("Stand: ").append(readinessLabel(p.readiness)).append("\n\nVoraussetzungen:");
        for (String s : p.prerequisites) b.append("\n• ").append(s);
        b.append("\n\nGrenze: ").append(p.limitation);
        b.append("\n\nKeine Fahrzeugaktion: Diese App sendet dafür nichts, ").append("auch nicht nach Bestätigung.");
        return b.toString();
    }
}
