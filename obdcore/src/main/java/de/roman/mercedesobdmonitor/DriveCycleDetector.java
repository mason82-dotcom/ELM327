package de.roman.mercedesobdmonitor;

import java.util.Locale;
import java.util.function.LongSupplier;

/**
 * Warmlauf seit Verbindungsaufbau (Android-frei, testbar). Wird ausschließlich mit den Live-Werten gefüttert, die die
 * Sitzung ohnehin pollt (Kühlmittel 01 05, Drehzahl 01 0C, Geschwindigkeit 01 0D, Kraftstoffsystem 01 03, falls das
 * Steuergerät ihn meldet) und sendet selbst nichts. Zweck: Im Mode-06-Bericht sagen, ob seit dem Verbinden ein
 * Warmlauf bis Betriebstemperatur stattgefunden hat – Katalysator- und Gemischmonitore laufen erst bei warmem Motor;
 * sonst stammen ihre Ergebnisse aus einem früheren Fahrzyklus oder fehlen.
 *
 * <p>Schwellen:
 * <ul>
 *   <li>{@link #WARM_C} 71 °C und {@link #WARMUP_RISE_K} 22 K: Definition des „warm-up cycle“ der OBD-II-Vorschriften
 *       (Kühlmittel steigt nach dem Start um mindestens 40 °F und erreicht mindestens 160 °F). Unterhalb davon gelten
 *       Monitore wie Katalysator oder Gemisch als nicht freigegeben.</li>
 *   <li>{@link #COLD_RESET_C} 66 °C: Hysterese von 5 K, damit Schwanken um die Schwelle (Auflösung 1 °C, kurze
 *       Abkühlung im Stand) nicht hin- und herschaltet.</li>
 *   <li>{@link #RUNNING_RPM} 400 U/min: über Anlasserdrehzahl, unter Leerlauf (M272 ~600–700 U/min).</li>
 *   <li>{@link #DRIVING_KMH} 5 km/h: wie {@link WarmupCheck} (Rollen, nicht Stand).</li>
 *   <li>{@link #MAX_GAP_MS} 10 s: größere Lücken (Diagnose, Reconnect) zählen nicht als Zeit.</li>
 * </ul>
 * Herstellergenaue Freigabebedingungen des ME9.7 sind nicht bekannt; die Aussage ist ein Hinweis, keine Garantie.
 * Thread-safe.
 */
public final class DriveCycleDetector {
    static final double WARM_C = 71;
    static final double WARMUP_RISE_K = 22;
    static final double COLD_RESET_C = 66;
    static final double RUNNING_RPM = 400;
    static final double DRIVING_KMH = 5;
    static final long MAX_GAP_MS = 10_000;

    public enum Phase {
        /** Noch keine Kühlmitteltemperatur. */
        NO_DATA,
        /** Unter Betriebstemperatur (bzw. nach Abkühlung unter {@link #COLD_RESET_C}). */
        COLD,
        /** Mindestens {@link #WARM_C}. */
        WARM
    }

    private final LongSupplier clock;
    private Phase phase = Phase.NO_DATA;
    private double firstCoolant = Double.NaN;
    private double minCoolant = Double.NaN;
    private double maxCoolant = Double.NaN;
    private double lastCoolant = Double.NaN;
    private boolean warmAtStart;
    private boolean warmupCycle;
    private double rpm = Double.NaN;
    private double speed = Double.NaN;
    private Boolean closedLoopSeen;
    private long lastTick = -1;
    private long warmRunningMs;
    private long warmDrivingMs;

    public DriveCycleDetector(LongSupplier clock) {
        this.clock = clock;
    }

    /** Neuer Verbindungsaufbau: alles vergessen. */
    public synchronized void reset() {
        phase = Phase.NO_DATA;
        firstCoolant = minCoolant = maxCoolant = lastCoolant = Double.NaN;
        warmAtStart = false;
        warmupCycle = false;
        rpm = speed = Double.NaN;
        closedLoopSeen = null;
        lastTick = -1;
        warmRunningMs = 0;
        warmDrivingMs = 0;
    }

    /** Ein gepollter Live-Wert; andere PIDs werden ignoriert. */
    public synchronized void onSample(int pid, double value) {
        if (Double.isNaN(value)) return;
        long now = clock.getAsLong();
        accumulate(now);
        switch (pid) {
            case 0x05 -> onCoolant(value);
            case 0x0C -> rpm = value;
            case 0x0D -> speed = value;
            case 0x03 -> {
                // SAE J1979: 2 = Lambdaregelung aktiv, 16 = geregelt mit Fehler im Rückführsystem
                int status = (int) value;
                boolean closed = status == 2 || status == 16;
                closedLoopSeen = Boolean.TRUE.equals(closedLoopSeen) || closed;
            }
            default -> { }
        }
    }

    private void accumulate(long now) {
        long dt = lastTick < 0 ? 0 : now - lastTick;
        lastTick = now;
        if (dt <= 0 || dt > MAX_GAP_MS || phase != Phase.WARM) return;
        if (!Double.isNaN(rpm) && rpm >= RUNNING_RPM) warmRunningMs += dt;
        if (!Double.isNaN(speed) && speed >= DRIVING_KMH) warmDrivingMs += dt;
    }

    private void onCoolant(double c) {
        if (Double.isNaN(firstCoolant)) {
            firstCoolant = c;
            warmAtStart = c >= WARM_C;
        }
        lastCoolant = c;
        minCoolant = Double.isNaN(minCoolant) ? c : Math.min(minCoolant, c);
        maxCoolant = Double.isNaN(maxCoolant) ? c : Math.max(maxCoolant, c);
        if (phase != Phase.WARM && c >= WARM_C) {
            phase = Phase.WARM;
        } else if (phase == Phase.WARM && c < COLD_RESET_C) {
            phase = Phase.COLD;
        } else if (phase == Phase.NO_DATA) {
            phase = Phase.COLD;
        }
        // Warm-up-Zyklus: ab dem tiefsten Wert um ≥ 22 K gestiegen und mindestens 71 °C erreicht
        if (c >= WARM_C && c - minCoolant >= WARMUP_RISE_K) warmupCycle = true;
    }

    public synchronized Phase phase() {
        return phase;
    }

    /** Ein vollständiger Warm-up-Zyklus nach OBD-II-Definition wurde seit Verbindungsaufbau beobachtet. */
    public synchronized boolean warmupCycleSeen() {
        return warmupCycle;
    }

    /** Der Motor war beim ersten Wert schon betriebswarm. */
    public synchronized boolean warmAtStart() {
        return warmAtStart;
    }

    public synchronized long warmRunningMs() {
        return warmRunningMs;
    }

    public synchronized long warmDrivingMs() {
        return warmDrivingMs;
    }

    /** Hinweiszeile für den Mode-06-Bericht; null ohne Kühlmittelwert. */
    public synchronized String summary() {
        if (phase == Phase.NO_DATA) return null;
        StringBuilder sb = new StringBuilder("Fahrzyklus seit Verbindungsaufbau (aus den Live-Werten): ");
        String range = String.format(Locale.GERMANY, "Kühlmittel %.0f → %.0f °C (max. %.0f °C)", firstCoolant,
                lastCoolant, maxCoolant);
        if (warmupCycle) {
            sb.append("Warmlauf bis Betriebstemperatur beobachtet");
        } else if (warmAtStart) {
            sb.append("Motor war beim Verbinden schon warm – Warmlauf nicht beobachtet");
        } else if (maxCoolant >= WARM_C) {
            sb.append("Betriebstemperatur erreicht, aber kein vollständiger Warmlauf (Anstieg unter ")
                    .append(String.format(Locale.GERMANY, "%.0f K)", WARMUP_RISE_K));
        } else {
            sb.append(String.format(Locale.GERMANY, "Betriebstemperatur (%.0f °C) noch nicht erreicht", WARM_C));
        }
        sb.append(" · ").append(range);
        if (maxCoolant >= WARM_C) {
            sb.append(String.format(Locale.GERMANY, " · warm mit laufendem Motor %d min, davon Fahrt %d min",
                    warmRunningMs / 60_000, warmDrivingMs / 60_000));
        }
        if (closedLoopSeen != null) {
            sb.append(closedLoopSeen ? " · Lambdaregelung aktiv gesehen" : " · Lambdaregelung nicht aktiv gesehen");
        }
        sb.append('\n');
        if (maxCoolant < WARM_C) {
            sb.append("Katalysator- und Gemischmonitore laufen erst bei betriebswarmem Motor; „nicht gelaufen“ oder "
                    + "Werte aus einem früheren Fahrzyklus sind daher zu erwarten.");
        } else if (!warmupCycle && warmAtStart) {
            sb.append("Die Monitorergebnisse können aus der Fahrt vor dem Verbinden stammen.");
        } else {
            sb.append("Ob die Monitore in diesem Zyklus schon gelaufen sind, zeigt „nicht gelaufen“ je Test.");
        }
        return sb.toString();
    }
}
