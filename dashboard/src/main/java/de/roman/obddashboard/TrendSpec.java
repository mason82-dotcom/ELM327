package de.roman.obddashboard;

import java.util.List;

/** Eine Verlaufskurve der GRAPH-Seite: PID, Beschriftung und Achsbereich (aus DashboardActivity herausgelöst). */
public final class TrendSpec {
    final int pid;
    final String label;
    final String unit;
    public final double min;
    public final double max;

    TrendSpec(int pid, String label, String unit, double min, double max) {
        this.pid = pid;
        this.label = label;
        this.unit = unit;
        this.min = min;
        this.max = max;
    }

    /** Alle Kurven in Knopf-Reihenfolge; die erste ist die Vorauswahl. */
    static final List<TrendSpec> ALL = List.of(
            // Same ranges as the gauges (GaugeScale is the single source).
            new TrendSpec(0x0C, "Drehzahl", "U/min", GaugeScale.RPM.min, GaugeScale.RPM.max),
            new TrendSpec(0x0D, "Tempo", "km/h", GaugeScale.SPEED.min, GaugeScale.SPEED.max),
            new TrendSpec(0x05, "Kühlmittel", "°C", GaugeScale.COOLANT.min, GaugeScale.COOLANT.max),
            new TrendSpec(0x04, "Last", "%", 0, 100),
            new TrendSpec(0x06, "STFT B1", "%", -25, 25),
            new TrendSpec(0x08, "STFT B2", "%", -25, 25),
            new TrendSpec(0x07, "LTFT B1", "%", -25, 25),
            new TrendSpec(0x09, "LTFT B2", "%", -25, 25));

    /** Kurve zu dieser PID, sonst die erste. */
    public static TrendSpec of(int pid) {
        for (TrendSpec t : ALL) if (t.pid == pid) return t;
        return ALL.get(0);
    }
}
