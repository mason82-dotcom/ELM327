package de.roman.mercedesobdmonitor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DriveCycleDetectorTest {
    private long now = 1_000_000;
    private final DriveCycleDetector d = new DriveCycleDetector(() -> now);

    /** Eine Live-Runde im Abstand {@code stepMs}: Kühlmittel, Drehzahl, Geschwindigkeit. */
    private void round(double coolant, double rpm, double speed, long stepMs) {
        now += stepMs;
        d.onSample(0x05, coolant);
        d.onSample(0x0C, rpm);
        d.onSample(0x0D, speed);
    }

    @Test
    public void noDataWithoutCoolant() {
        assertEquals(DriveCycleDetector.Phase.NO_DATA, d.phase());
        d.onSample(0x0C, 700);
        d.onSample(0x0D, 0);
        d.onSample(0x1301, 80);   // ATF-Schlüssel (Getriebe live) zählt nicht als Kühlmittel
        assertEquals(DriveCycleDetector.Phase.NO_DATA, d.phase());
        assertNull(d.summary());
    }

    @Test
    public void coldStartWarmsUpToOperatingTemperature() {
        round(20, 700, 0, 1000);
        assertEquals(DriveCycleDetector.Phase.COLD, d.phase());
        assertTrue(d.summary(), d.summary().contains("Betriebstemperatur (71 °C) noch nicht erreicht"));
        assertTrue(d.summary(), d.summary().contains("„nicht gelaufen“ oder Werte aus einem früheren Fahrzyklus"));
        for (double c = 21; c < 71; c++) round(c, 1800, 50, 2000);
        assertEquals(DriveCycleDetector.Phase.COLD, d.phase());
        assertFalse(d.warmupCycleSeen());
        round(71, 1800, 50, 2000);
        assertEquals(DriveCycleDetector.Phase.WARM, d.phase());
        assertTrue(d.warmupCycleSeen());
        assertFalse(d.warmAtStart());
        // 5 min warm, davon gut 3 min Fahrt
        for (int i = 0; i < 180; i++) round(85, 1800, 60, 1000);
        for (int i = 0; i < 120; i++) round(86, 700, 0, 1000);
        assertEquals(300_000, d.warmRunningMs());
        // Der Abstand bis zum nächsten Wert zählt zum vorigen Zustand: der erste Stand-Schritt war noch Fahrt
        assertEquals(181_000, d.warmDrivingMs());
        String s = d.summary();
        assertTrue(s, s.contains("Warmlauf bis Betriebstemperatur beobachtet"));
        assertTrue(s, s.contains("Kühlmittel 20 → 86 °C (max. 86 °C)"));
        assertTrue(s, s.contains("warm mit laufendem Motor 5 min, davon Fahrt 3 min"));
    }

    @Test
    public void hysteresisKeepsWarmUntilBelowResetThreshold() {
        round(80, 700, 0, 1000);
        assertEquals(DriveCycleDetector.Phase.WARM, d.phase());
        round(70, 700, 0, 1000);   // unter 71, über 66: bleibt warm
        assertEquals(DriveCycleDetector.Phase.WARM, d.phase());
        round(66, 700, 0, 1000);
        assertEquals(DriveCycleDetector.Phase.WARM, d.phase());
        round(65.9, 700, 0, 1000);
        assertEquals(DriveCycleDetector.Phase.COLD, d.phase());
        round(70, 700, 0, 1000);   // Wiedereintritt erst ab 71
        assertEquals(DriveCycleDetector.Phase.COLD, d.phase());
        round(71, 700, 0, 1000);
        assertEquals(DriveCycleDetector.Phase.WARM, d.phase());
    }

    @Test
    public void warmAtConnectIsNotAWarmupCycle() {
        round(88, 700, 0, 1000);
        round(90, 2000, 80, 1000);
        assertTrue(d.warmAtStart());
        assertFalse(d.warmupCycleSeen());
        String s = d.summary();
        assertTrue(s, s.contains("Motor war beim Verbinden schon warm"));
        assertTrue(s, s.contains("können aus der Fahrt vor dem Verbinden stammen"));
    }

    @Test
    public void warmWithoutFullRiseIsNamed() {
        round(55, 700, 0, 1000);   // Anstieg 55 → 72 = 17 K < 22 K
        round(72, 700, 0, 1000);
        assertEquals(DriveCycleDetector.Phase.WARM, d.phase());
        assertFalse(d.warmupCycleSeen());
        assertTrue(d.summary(), d.summary().contains("kein vollständiger Warmlauf (Anstieg unter 22 K)"));
    }

    @Test
    public void gapsAndStandstillAreNotCounted() {
        round(85, 700, 0, 1000);
        round(85, 700, 0, 60_000);    // Lücke (Diagnose/Reconnect)
        assertEquals(0, d.warmRunningMs());
        round(85, 0, 0, 1000);        // Motor aus
        round(85, 0, 0, 1000);
        assertEquals(1000, d.warmRunningMs());   // nur der eine Schritt mit Drehzahl vom Vorwert 700
        assertEquals(0, d.warmDrivingMs());
    }

    @Test
    public void closedLoopOnlyWhenPolled() {
        round(85, 700, 0, 1000);
        assertFalse(d.summary(), d.summary().contains("Lambdaregelung"));
        d.onSample(0x03, 1);
        assertTrue(d.summary(), d.summary().contains("Lambdaregelung nicht aktiv gesehen"));
        d.onSample(0x03, 2);
        d.onSample(0x03, 4);   // einmal gesehen bleibt gesehen
        assertTrue(d.summary(), d.summary().contains("Lambdaregelung aktiv gesehen"));
    }

    @Test
    public void resetForgetsEverything() {
        round(20, 700, 0, 1000);
        round(90, 700, 0, 1000);
        assertTrue(d.warmupCycleSeen());
        d.reset();
        assertEquals(DriveCycleDetector.Phase.NO_DATA, d.phase());
        assertFalse(d.warmupCycleSeen());
        assertEquals(0, d.warmRunningMs());
        assertNull(d.summary());
    }
}
