package de.roman.mercedesobdmonitor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Betriebszustand aus der Drehzahl und Spannungsbewertung (aus ObdSession herausgelöst, vorher ohne Test). */
public class OperatingStateTest {
    @Test public void stateFromRpmWithBoundaries() {
        OperatingState none = OperatingState.of(null);
        assertFalse(none.koeo);
        assertFalse(none.koer);
        assertEquals("Betriebszustand: noch keine Drehzahlinformation", none.text);
        assertEquals(OperatingState.COLOR_UNKNOWN, none.color);

        assertTrue(OperatingState.of(0.0).koeo);
        assertTrue(OperatingState.of(99.9).koeo);
        assertEquals(OperatingState.COLOR_KOEO, OperatingState.of(0.0).color);

        OperatingState cranking = OperatingState.of(100.0);   // Grenze: nicht mehr KOEO, noch nicht KOER
        assertFalse(cranking.koeo);
        assertFalse(cranking.koer);
        assertEquals("Betriebszustand: Startphase / unklar", cranking.text);
        assertFalse(OperatingState.of(299.9).koer);

        OperatingState running = OperatingState.of(300.0);
        assertTrue(running.koer);
        assertEquals("Betriebszustand: KOER · Motor läuft", running.text);
        assertEquals(OperatingState.COLOR_KOER, running.color);

        assertFalse("NaN ist keine Drehzahl", OperatingState.of(Double.NaN).koeo);
    }

    @Test public void voltageWithEngineOff() {
        OperatingState koeo = OperatingState.of(0.0);
        assertEquals("Spannungsbewertung: 11,700 V · sehr niedrig unter Zündungslast · Batterie an den Polen prüfen",
                koeo.voltageText(11.7));
        assertEquals("Spannungsbewertung: 11,800 V · niedrig unter Zündungslast · Batteriezustand prüfen",
                koeo.voltageText(11.8));
        assertEquals("Spannungsbewertung: 12,200 V · mäßig unter Zündungslast", koeo.voltageText(12.2));
        assertEquals("Spannungsbewertung: 12,500 V · unter Zündungslast plausibel", koeo.voltageText(12.5));
    }

    @Test public void voltageWithEngineRunning() {
        OperatingState koer = OperatingState.of(750.0);
        assertEquals("Spannungsbewertung: 13,100 V · Ladespannung auffällig niedrig", koer.voltageText(13.1));
        assertEquals("Spannungsbewertung: 13,200 V · Ladespannung plausibel", koer.voltageText(13.2));
        assertEquals("Spannungsbewertung: " + String.format(java.util.Locale.GERMANY, "%.3f",
                EngineAnalysis.CHARGE_MAX_NORMAL) + " V · Ladespannung plausibel",
                koer.voltageText(EngineAnalysis.CHARGE_MAX_NORMAL));
        assertTrue(koer.voltageText(EngineAnalysis.CHARGE_MAX_NORMAL + 0.01).endsWith("Ladespannung auffällig hoch"));
    }

    @Test public void voltageWithoutValueOrClearState() {
        assertEquals("Spannungsbewertung: noch kein PID-0142-Wert", OperatingState.of(750.0).voltageText(null));
        assertEquals("Spannungsbewertung: noch kein PID-0142-Wert", OperatingState.of(0.0).voltageText(Double.NaN));
        assertEquals("Spannungsbewertung: 12,600 V · Betriebszustand noch unklar",
                OperatingState.of(200.0).voltageText(12.6));
        assertEquals("Spannungsbewertung: 12,600 V · Betriebszustand noch unklar",
                OperatingState.of(null).voltageText(12.6));
    }

    @Test public void protocolInPlainText() {
        assertEquals("ISO 15765-4 CAN 11 bit / 500 kbit/s (ELM 6)", LinkPolicy.describeProtocol("AUTO", "A6"));
        assertEquals("ISO 14230-4 KWP (fast init) (ELM 5)", LinkPolicy.describeProtocol(null, "5"));
        assertEquals("SAE J1850 PWM (ELM 1)", LinkPolicy.describeProtocol("", "a1"));
        assertEquals("USER1 CAN (B)", LinkPolicy.describeProtocol("USER1 CAN", "B"));
        assertEquals("ELM-Protokoll C", LinkPolicy.describeProtocol(" ", "C"));
        assertEquals("Unbekannt", LinkPolicy.describeProtocol(null, null));
    }
}
