package de.roman.mercedesobdmonitor;

import android.util.Log;

import java.util.EnumMap;
import java.util.Map;

/**
 * Fahrzyklus-Erkennung (State-Machine) für Mode-06-Auswertung.
 * Phasen: COLD_START → WARM_UP → OPERATING → COOL_DOWN
 * Transitionen basieren auf ECT (0x05), Closed Loop (0x03), RPM (0x0C), Speed (0x0D).
 */
public final class DriveCycleDetector {
    private static DriveCycleDetector INSTANCE;
    public static DriveCycleDetector getInstance() { return INSTANCE; }
    public static void setInstance(DriveCycleDetector instance) { INSTANCE = instance; }

    private static final String TAG = "DriveCycleDetector";

    public enum Phase {
        COLD_START,   // Motor kalt: ECT < 70°C, Open Loop
        WARM_UP,      // Warmlauf: ECT 70-80°C, Closed Loop erreicht
        OPERATING,    // Normalbetrieb: ECT >= 80°C, Closed Loop, Last vorhanden
        COOL_DOWN     // Abkühlung: Motor aus, ECT fällt
    }

    // Schwellenwerte (M272-spezifisch, konfigurierbar)
    private static final double ECT_COLD_MAX = 70.0;      // °C
    private static final double ECT_WARM_MIN = 80.0;      // °C
    private static final int RPM_IDLE_MIN = 600;          // U/min
    private static final int RPM_IDLE_MAX = 900;          // U/min
    private static final double SPEED_DRIVING_MIN = 5.0;  // km/h

    private Phase currentPhase = Phase.COLD_START;
    private long phaseStartTime = System.currentTimeMillis();
    private long lastUpdateTime = 0;

    // Letzte bekannten Werte für Hysterese
    private Double lastEct = null;
    private Boolean lastClosedLoop = null;
    private Integer lastRpm = null;
    private Double lastSpeed = null;

    // Callbacks für Phasenwechsel
    private PhaseChangeListener listener;

    public interface PhaseChangeListener {
        void onPhaseChange(Phase oldPhase, Phase newPhase, long durationMs);
    }

    public void setPhaseChangeListener(PhaseChangeListener listener) {
        this.listener = listener;
    }

    public Phase getCurrentPhase() {
        return currentPhase;
    }

    public long getPhaseDurationMs() {
        return System.currentTimeMillis() - phaseStartTime;
    }

    /**
     * Aktualisiert den Zustand basierend auf aktuellen PID-Werten.
     * @param ect Kühlmitteltemperatur °C (PID 0x05)
     * @param closedLoop Closed-Loop-Status (PID 0x03, Bit 3-4 für Bank 1/2)
     * @param rpm Drehzahl (PID 0x0C)
     * @param speed Geschwindigkeit km/h (PID 0x0D)
     * @param ignitionOn true wenn Zündung AN (Klemme 15)
     * @return true wenn Phasenwechsel stattfand
     */
    public boolean update(Double ect, Boolean closedLoop, Integer rpm, Double speed, boolean ignitionOn) {
        if (!ignitionOn) {
            // Zündung aus → COOL_DOWN wenn nicht schon dort
            if (currentPhase != Phase.COOL_DOWN) {
                return transitionTo(Phase.COOL_DOWN);
            }
            return false;
        }

        // Zündung AN: Motor läuft oder startet
        Phase newPhase = determinePhase(ect, closedLoop, rpm, speed);
        if (newPhase != currentPhase) {
            return transitionTo(newPhase);
        }
        return false;
    }

    private Phase determinePhase(Double ect, Boolean closedLoop, Integer rpm, Double speed) {
        // COLD_START: ECT < 70°C ODER Open Loop
        if (ect != null && ect < ECT_COLD_MAX) {
            return Phase.COLD_START;
        }
        if (closedLoop != null && !closedLoop) {
            return Phase.COLD_START;
        }

        // WARM_UP: ECT 70-80°C UND Closed Loop erreicht
        if (ect != null && ect >= ECT_COLD_MAX && ect < ECT_WARM_MIN) {
            return Phase.WARM_UP;
        }

        // OPERATING: ECT >= 80°C UND Closed Loop UND (Fahrt oder Last)
        if (ect != null && ect >= ECT_WARM_MIN && closedLoop != null && closedLoop) {
            boolean driving = speed != null && speed >= SPEED_DRIVING_MIN;
            boolean underLoad = rpm != null && rpm > RPM_IDLE_MAX;
            if (driving || underLoad) {
                return Phase.OPERATING;
            }
            // Im Leerlauf bei Betriebstemperatur → noch OPERATING (bereit)
            return Phase.OPERATING;
        }

        // Default: basierend auf letzter bekannter Phase
        return currentPhase;
    }

    private boolean transitionTo(Phase newPhase) {
        Phase oldPhase = currentPhase;
        long duration = System.currentTimeMillis() - phaseStartTime;

        Log.i(TAG, String.format("Fahrzyklus: %s → %s (Dauer: %ds)", oldPhase, newPhase, duration / 1000));

        currentPhase = newPhase;
        phaseStartTime = System.currentTimeMillis();

        if (listener != null) {
            listener.onPhaseChange(oldPhase, newPhase, duration);
        }
        return true;
    }

    /** Liefert alle Phasen mit Dauer seit Start (für Logging/Export). */
    public Map<Phase, Long> getPhaseDurations() {
        Map<Phase, Long> result = new EnumMap<>(Phase.class);
        long now = System.currentTimeMillis();
        for (Phase p : Phase.values()) {
            result.put(p, 0L);
        }
        // Vereinfacht: nur aktuelle Phase hat Dauer
        result.put(currentPhase, now - phaseStartTime);
        return result;
    }

    /** Reset für neue Fahrt. */
    public void reset() {
        currentPhase = Phase.COLD_START;
        phaseStartTime = System.currentTimeMillis();
        lastEct = null;
        lastClosedLoop = null;
        lastRpm = null;
        lastSpeed = null;
    }
}
