package de.roman.obddashboard;

import de.roman.mercedesobdmonitor.ObdSession;

/**
 * Entscheidungen der Statusanzeige (Verbindung, Knöpfe, Diagnosekarten) ohne Views, damit sie ohne Gerät getestet
 * werden (Android-frei). {@link DashboardActivity} setzt nur noch das Ergebnis ein.
 */
public final class StatusRules {
    private StatusRules() { }

    public static final String STARTER_IDLE = "Starttest";
    public static final String STARTER_RUNNING = "Starttest abbrechen";
    public static final String DTC_READING = "Lese Fehlercodes 03 / 07 / 0A …";
    public static final String DTC_CANCELLING = "DTC-Scan wird abgebrochen …";
    public static final String DTC_ENDED_WITHOUT_RESULT = "DTC-Scan ohne Ergebnis beendet. Zum Lesen erneut LESEN wählen.";
    public static final String NO_STATS = "Keine Diagnosedaten";
    static final float DISABLED_ALPHA = 0.45f;
    private static final String STARTER_PREFIX = "Starttest: ";

    /** Knopf eines Diagnoseauftrags: nur verbunden und nicht schon laufend. */
    public static boolean opEnabled(boolean connected, boolean busy) {
        return connected && !busy;
    }

    /** STOP des DTC-Scans: nur während des Scans und solange der Abbruch nicht schon läuft. */
    public static boolean dtcCancelEnabled(boolean connected, boolean dtcBusy, boolean cancellationPending) {
        return connected && dtcBusy && !cancellationPending;
    }

    public static float alpha(boolean enabled) {
        return enabled ? 1f : DISABLED_ALPHA;
    }

    public static String connectButtonLabel(boolean active) {
        return active ? "Trennen" : "Verbinden";
    }

    public static String statsText(String stats) {
        return stats == null || stats.isEmpty() ? NO_STATS : stats;
    }

    /**
     * Tipp nach fehlgeschlagener Verbindung (häufigster Grund: Handy im Heimnetz statt im WLAN des Adapters);
     * {@code null}, wenn der Status keinen Fehlschlag meldet.
     */
    public static String wifiHint(String statusText, String host) {
        if (statusText == null || !statusText.contains("fehlgeschlagen")) return null;
        return "Tipp: Das Handy muss mit dem WLAN des ELM327-Adapters verbunden sein (Adresse " + host.trim()
                + "). Mobile Daten dürfen an bleiben.";
    }

    /** Text des Starttests aus der Statuszeile „Starttest: …“, nur solange der Test läuft; sonst {@code null}. */
    public static String starterStatus(String status, boolean starterRunning) {
        if (!starterRunning || status == null || !status.startsWith(STARTER_PREFIX)) return null;
        return status.substring(STARTER_PREFIX.length());
    }

    public static String starterButtonLabel(boolean busy) {
        return busy ? STARTER_RUNNING : STARTER_IDLE;
    }

    /** Hinweis in der Karte eines Auftrags, solange er läuft; {@code null}, wenn die Karte nichts zeigt. */
    public static String busyNote(ObdSession.Op op) {
        switch (op) {
            case STARTER: return "Starttest läuft …";
            case MISFIRE: return "Lese Mode 06 (Aussetzer) …";
            case MONITOR_TESTS: return "Lese Mode-06-Monitortests …";
            case INSPECTION: return "HU/AU-Vorcheck läuft …";
            default: return null;
        }
    }

    /**
     * DTC-Karte folgt dem Busy-Zustand statt Statustexten (Review #35–#37): STOP, Trennen und Neuverbinden enden alle
     * mit „nicht mehr beschäftigt“; ein danach eintreffendes Ergebnis überschreibt den Hinweis. {@code null} = Karte
     * bleibt unverändert (zeigt schon ein Ergebnis).
     */
    public static String dtcBusyText(boolean busy, boolean cancellationPending, String shown) {
        if (busy) return cancellationPending ? DTC_CANCELLING : DTC_READING;
        if (DTC_READING.equals(shown) || DTC_CANCELLING.equals(shown)) return DTC_ENDED_WITHOUT_RESULT;
        return null;
    }

    /** Mode-06-Karte: Aussetzer und Monitortests untereinander; {@code null}, wenn beide fehlen. */
    public static String mode06Text(String misfire, String monitorTests) {
        if (misfire == null && monitorTests == null) return null;
        return (misfire != null ? misfire : "") + (misfire != null && monitorTests != null ? "\n\n" : "")
                + (monitorTests != null ? monitorTests : "");
    }

    /** Bus-Prüfung: Warnfarbe, wenn das Fahrzeugprofil CAN erwartet und der Adapter etwas anderes meldet. */
    public static int busStateColor(Boolean can, boolean expectCan) {
        return can != null && expectCan && !can ? Palette.WARN : Palette.MUTED;
    }

    /** Leerlauf-Zeile: grün nur bei plausiblem Leerlauf, sonst Warnfarbe. */
    public static int idleColor(String idleText) {
        return idleText.startsWith("Leerlauf plausibel") ? Palette.OK : Palette.WARN;
    }

    /** Betriebszustand: ohne Angabe (Text endet auf „–“) gedämpft, sonst in der Farbe der Sitzung. */
    public static int operatingColor(String operatingText, int stateColor) {
        return operatingText.endsWith("–") ? Palette.MUTED : stateColor;
    }
}
