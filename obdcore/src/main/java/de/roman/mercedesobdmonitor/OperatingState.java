package de.roman.mercedesobdmonitor;

import java.util.Locale;

/**
 * Betriebszustand aus der Drehzahl (Zündung an/Motor aus, Motor läuft, Startphase) und die Bewertung der
 * Steuergerätespannung 01 42 dazu – Anzeige „Betriebszustand“ und „Spannungsbewertung“ beider Apps.
 * Android-unabhängig; aus {@link ObdSession} herausgelöst, damit es testbar ist (Refactoring 01.12.2026).
 */
public final class OperatingState {
    /** Farben als ARGB wie {@code android.graphics.Color}: Bernstein, Hellgrün, Hellgrau. */
    static final int COLOR_KOEO = 0xFFFFC107;
    static final int COLOR_KOER = 0xFF81C784;
    static final int COLOR_UNKNOWN = 0xFFCCCCCC;

    /** Unter dieser Drehzahl: Zündung an, Motor aus (KOEO). */
    static final double KOEO_BELOW_RPM = 100.0;
    /** Ab dieser Drehzahl: Motor läuft (KOER). Dazwischen Startphase. */
    static final double KOER_FROM_RPM = 300.0;

    public final boolean koeo;
    public final boolean koer;
    public final String text;
    public final int color;

    private OperatingState(boolean koeo, boolean koer, String text, int color) {
        this.koeo = koeo;
        this.koer = koer;
        this.text = text;
        this.color = color;
    }

    /** @param rpm frische Drehzahl oder null, wenn keine vorliegt */
    public static OperatingState of(Double rpm) {
        if (rpm == null || Double.isNaN(rpm)) {
            return new OperatingState(false, false, "Betriebszustand: noch keine Drehzahlinformation", COLOR_UNKNOWN);
        }
        if (rpm < KOEO_BELOW_RPM) {
            return new OperatingState(true, false, "Betriebszustand: KOEO · Zündung an / Motor aus", COLOR_KOEO);
        }
        if (rpm >= KOER_FROM_RPM) {
            return new OperatingState(false, true, "Betriebszustand: KOER · Motor läuft", COLOR_KOER);
        }
        return new OperatingState(false, false, "Betriebszustand: Startphase / unklar", COLOR_UNKNOWN);
    }

    /** Bewertung der Steuergerätespannung (01 42) in diesem Betriebszustand. */
    public String voltageText(Double voltage) {
        if (voltage == null || Double.isNaN(voltage)) {
            return "Spannungsbewertung: noch kein PID-0142-Wert";
        }
        String verdict;
        if (koeo) {
            if (voltage < 11.8) verdict = "sehr niedrig unter Zündungslast · Batterie an den Polen prüfen";
            else if (voltage < 12.2) verdict = "niedrig unter Zündungslast · Batteriezustand prüfen";
            else if (voltage < 12.5) verdict = "mäßig unter Zündungslast";
            else verdict = "unter Zündungslast plausibel";
        } else if (koer) {
            if (voltage < 13.2) verdict = "Ladespannung auffällig niedrig";
            else if (voltage <= EngineAnalysis.CHARGE_MAX_NORMAL) verdict = "Ladespannung plausibel";
            else verdict = "Ladespannung auffällig hoch";
        } else {
            verdict = "Betriebszustand noch unklar";
        }
        return String.format(Locale.GERMANY, "Spannungsbewertung: %.3f V · %s", voltage, verdict);
    }
}
