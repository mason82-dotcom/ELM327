package de.roman.mercedesobdmonitor;

/**
 * Reines Offline-Modell für die Aktuator-Bedienung (Schiebe-/Hebedach). Keine ELM327-Referenz, kein CAN-Header,
 * keine Fahrzeugansteuerung. Für das Dach des C350 (SA 414, N70, Motor M12m1; kein Panoramadach A98) fehlen
 * variantenspezifisch verifizierte Kommandos, siehe ADR-010 und ADR-011.
 */
public final class RoofLab {
    public enum Position { GESCHLOSSEN, GEKIPPT, OFFEN }
    public enum Action { OEFFNEN, SCHLIESSEN, KIPPEN, STOPP }
    private Position position = Position.GESCHLOSSEN;
    private boolean blocked;

    public Position position() { return position; }
    public boolean isBlocked() { return blocked; }
    public void setObstacle(boolean obstacle) { blocked = obstacle; }

    public String execute(Action action) {
        if (action == null) return "SIMULATION: unbekannte Aktion";
        if (blocked && (action == Action.SCHLIESSEN || action == Action.KIPPEN)) {
            return "SIMULATION: Einklemmschutz/Blockade – Bewegung verweigert";
        }
        switch (action) {
            case OEFFNEN -> position = Position.OFFEN;
            case SCHLIESSEN -> position = Position.GESCHLOSSEN;
            case KIPPEN -> position = Position.GEKIPPT;
            case STOPP -> { return "SIMULATION: Stopp – keine Fahrzeuganforderung"; }
        }
        return "SIMULATION: Schiebedach " + position + " · ausschließlich lokaler Modellzustand";
    }

    /** Bewusst kein Fahrzeug-Backend; später nur mit belegten Befehlen und eigener ADR. */
    public boolean supportsVehicleActuation() { return false; }
}
