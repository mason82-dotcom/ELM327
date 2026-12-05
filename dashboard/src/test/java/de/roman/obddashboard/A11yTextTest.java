package de.roman.obddashboard;

import static org.junit.Assert.assertEquals;

import de.roman.mercedesobdmonitor.ObdSession;
import org.junit.Test;

public class A11yTextTest {
    @Test
    public void tileNamesStateNotOnlyColor() {
        assertEquals("Spannung: 14,1 V", A11yText.tile("Spannung", "14,1 V", GaugeScale.Zone.NORMAL));
        assertEquals("Spannung: 15,2 V, Warnbereich", A11yText.tile("Spannung", "15,2 V", GaugeScale.Zone.WARN));
        assertEquals("Öl: 140 °C, Alarmbereich", A11yText.tile("Öl", "140 °C", GaugeScale.Zone.ALARM));
        assertEquals("Spannung: kein Messwert", A11yText.tile("Spannung", "–", GaugeScale.Zone.WARN));
        assertEquals("WARNUNG", A11yText.tileStateLabel(GaugeScale.Zone.WARN));
        assertEquals("ALARM", A11yText.tileStateLabel(GaugeScale.Zone.ALARM));
        assertEquals("", A11yText.tileStateLabel(GaugeScale.Zone.NORMAL));
    }

    @Test
    public void trendDescription() {
        assertEquals("Verlauf Drehzahl, 0 bis 7000 U/min, zuletzt 850 U/min",
                A11yText.trend("Drehzahl", 0, 7000, "U/min", 850));
        assertEquals("Verlauf STFT B1, -25 bis 25 %, zuletzt 2,3 %", A11yText.trend("STFT B1", -25, 25, "%", 2.34));
        assertEquals("Verlauf Last, 0 bis 100 %, noch kein Wert", A11yText.trend("Last", 0, 100, "%", Double.NaN));
    }

    @Test
    public void tileWithoutAValueNeverNamesAZone() {
        assertEquals("Spannung: kein Messwert", A11yText.tile("Spannung", ObdSession.INVALID_TEXT, GaugeScale.Zone.ALARM));
        assertEquals("Spannung: kein Messwert", A11yText.tile("Spannung", "", GaugeScale.Zone.WARN));
        assertEquals("Spannung: kein Messwert", A11yText.tile("Spannung", null, GaugeScale.Zone.WARN));
        assertEquals("Spannung: 13,9 V", A11yText.tile("Spannung", "  13,9 V  ", GaugeScale.Zone.NORMAL));
    }

    @Test
    public void numbersUseAGermanCommaAndNoTrailingZero() {
        assertEquals("850", A11yText.number(850.0));
        assertEquals("10,9", A11yText.number(10.94));
        assertEquals("0,5", A11yText.number(0.5));
        assertEquals("-3", A11yText.number(-3.0));
    }
}
