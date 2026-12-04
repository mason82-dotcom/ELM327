package de.roman.mercedesobdmonitor;

import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Katalysator-Wirkungsgrad-Überwachung basierend auf Mode 06 MID 81/82 (Cat Monitor Bank 1/2).
 * Erkennt Verschlechterung über Fahrten hinweg, löst Alarm bei Schwellenwert-Unterschreitung aus.
 */
public final class CatEfficiencyMonitor {

    private static final String TAG = "CatEfficiencyMonitor";

    // M272: Kat-Wirkungsgrad-Schwellen (aus TSB/Forum, konservativ)
    private static final double WARN_THRESHOLD = 0.75;   // 75% → Warnung
    private static final double ALARM_THRESHOLD = 0.65;  // 65% → Alarm (TSB-Bereich)
    private static final int MIN_SAMPLES_FOR_TREND = 5;  // Mindest-Samples für Trend

    private final Mode06Store store;
    private final List<Double> bank1History = new ArrayList<>();
    private final List<Double> bank2History = new ArrayList<>();
    private CatEfficiencyListener listener;

    public interface CatEfficiencyListener {
        void onEfficiencyUpdate(int bank, double efficiency, double min, double max, boolean warn, boolean alarm);
        void onTrendAlert(int bank, String message);
    }

    public void setListener(CatEfficiencyListener listener) {
        this.listener = listener;
    }

    /**
     * Verarbeitet neuen Mode-06-Wert für MID 81 (Bank 1) oder 82 (Bank 2).
     * @param mid 0x81 oder 0x82
     * @param value Kat-Wirkungsgrad (0.0 - 1.0+)
     * @param min Minimalwert der TID
     * @param max Maximalwert der TID
     */
    public void onMidValue(int mid, double value, double min, double max) {
        int bank = (mid == 0x81) ? 1 : (mid == 0x82 ? 2 : 0);
        if (bank == 0) return;

        List<Double> history = (bank == 1) ? bank1History : bank2History;
        history.add(value);

        // Historie begrenzen (letzte 100 Fahrten)
        if (history.size() > 100) history.remove(0);

        boolean warn = value < WARN_THRESHOLD;
        boolean alarm = value < ALARM_THRESHOLD;

        Log.i(TAG, String.format("Cat Bank %d: %.2f%% (min=%.2f, max=%.2f) %s%s",
                bank, value * 100, min * 100, max * 100,
                warn ? "⚠️ WARN " : "", alarm ? "🚨 ALARM " : ""));

        if (listener != null) {
            listener.onEfficiencyUpdate(bank, value, min, max, warn, alarm);
        }

        // Trend prüfen (letzte N Samples)
        if (history.size() >= MIN_SAMPLES_FOR_TREND) {
            checkTrend(bank, history);
        }
    }

    private void checkTrend(int bank, List<Double> history) {
        // Einfacher linearer Trend über letzte N Werte
        int n = Math.min(10, history.size());
        double sumX = 0, sumY = 0, sumXY = 0, sumXX = 0;
        for (int i = 0; i < n; i++) {
            double x = i;
            double y = history.get(history.size() - n + i);
            sumX += x;
            sumY += y;
            sumXY += x * y;
            sumXX += x * x;
        }
        double slope = (n * sumXY - sumX * sumY) / (n * sumXX - sumX * sumX);

        // Negativer Trend = Verschlechterung
        if (slope < -0.005) { // > 0.5% Abfall pro Sample
            double current = history.get(history.size() - 1);
            String msg = String.format("Bank %d: Kat-Wirkungsgrad fällt (Trend %.2f%%/Fahrt, aktuell %.1f%%)",
                    bank, slope * 100, current * 100);
            Log.w(TAG, msg);
            if (listener != null) {
                listener.onTrendAlert(bank, msg);
            }
        }
    }

    /** Liefert aktuellen Durchschnitt pro Bank. */
    public double getAverageEfficiency(int bank) {
        List<Double> history = (bank == 1) ? bank1History : bank2History;
        if (history.isEmpty()) return 1.0;
        double sum = 0;
        for (double v : history) sum += v;
        return sum / history.size();
    }

    /** Liefert komplette Historie für Graph. */
    public List<Double> getHistory(int bank) {
        return new ArrayList<>((bank == 1) ? bank1History : bank2History);
    }

    /** Reset (neue Session/Fahrt). */
    public void reset() {
        bank1History.clear();
        bank2History.clear();
    }
}
