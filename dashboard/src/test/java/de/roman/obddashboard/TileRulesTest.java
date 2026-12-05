package de.roman.obddashboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import de.roman.mercedesobdmonitor.LiveWarnings;
import de.roman.mercedesobdmonitor.ObdSession;
import org.junit.Test;

/** Farben und Texte der Kacheln (LIVE-Seite und eigenes Layout) ohne Gerät. */
public class TileRulesTest {
    private static final double NAN = Double.NaN;

    @Test
    public void zoneColorsAreWarnAlarmOrNormal() {
        assertEquals(Palette.LIGHT, TileRules.stateColor(GaugeScale.Zone.NORMAL));
        assertEquals(Palette.WARN, TileRules.stateColor(GaugeScale.Zone.WARN));
        assertEquals(Palette.ALARM, TileRules.stateColor(GaugeScale.Zone.ALARM));
    }

    @Test
    public void tileColorSwitchesExactlyAtTheThresholds() {
        assertEquals(Palette.LIGHT, TileRules.tileColor(107.9, 108, 115));
        assertEquals(Palette.WARN, TileRules.tileColor(108, 108, 115));
        assertEquals(Palette.WARN, TileRules.tileColor(114.9, 108, 115));
        assertEquals(Palette.ALARM, TileRules.tileColor(115, 108, 115));
        assertEquals(Palette.ALARM, TileRules.tileColor(130, 108, 115));
    }

    @Test
    public void tileWithOnlyOneThreshold() {
        assertEquals(Palette.WARN, TileRules.tileColor(90, 80, NAN));
        assertEquals(Palette.WARN, TileRules.tileColor(500, 80, NAN));   // ohne Alarmschwelle nie Alarm
        assertEquals(Palette.ALARM, TileRules.tileColor(90, NAN, 85));
        assertEquals(Palette.LIGHT, TileRules.tileColor(80, NAN, 85));
    }

    @Test
    public void noValueIsNeverWarningOrAlarm() {
        assertEquals(Palette.LIGHT, TileRules.tileColor(NAN, 108, 115));
        assertEquals(Palette.LIGHT, TileRules.tileColor(NAN, NAN, NAN));
    }

    @Test
    public void thresholdsPresentWhenEitherIsSet() {
        assertFalse(TileRules.hasThresholds(NAN, NAN));
        assertTrue(TileRules.hasThresholds(80, NAN));
        assertTrue(TileRules.hasThresholds(NAN, 90));
        assertTrue(TileRules.hasThresholds(80, 90));
    }

    @Test
    public void atfColorFollowsTheWarningBarThresholds() {
        assertEquals(Palette.LIGHT, TileRules.atfColor(null));
        assertEquals(Palette.LIGHT, TileRules.atfColor(LiveWarnings.ATF_WARN - 0.1));
        assertEquals(Palette.WARN, TileRules.atfColor(LiveWarnings.ATF_WARN));
        assertEquals(Palette.WARN, TileRules.atfColor(LiveWarnings.ATF_ALARM - 0.1));
        assertEquals(Palette.ALARM, TileRules.atfColor(LiveWarnings.ATF_ALARM));
        // die Richtwerte aus ADR-008: 120 °C Warnung, 130 °C Alarm
        assertEquals(120, LiveWarnings.ATF_WARN, 0);
        assertEquals(130, LiveWarnings.ATF_ALARM, 0);
    }

    @Test
    public void atfTileShowsOffOnlyWhenTransmissionLiveIsOffAndTheValueIsInvalid() {
        String note = "aus – Fahrzeug fährt";
        assertEquals("aus", TileRules.atfTileText(ObdSession.INVALID_TEXT, note));
        assertEquals("98 °C", TileRules.atfTileText("98 °C", note));
        assertEquals(ObdSession.INVALID_TEXT, TileRules.atfTileText(ObdSession.INVALID_TEXT, null));
        assertEquals("98 °C", TileRules.atfTileText("98 °C", null));
    }

    @Test
    public void atfTileDescriptionNamesTheReasonWhenOff() {
        assertEquals("ATF Getriebe: aus – Fahrzeug fährt",
                TileRules.atfTileDescription("ATF Getriebe", ObdSession.INVALID_TEXT, "aus – Fahrzeug fährt"));
        assertEquals("ATF Getriebe: 98 °C", TileRules.atfTileDescription("ATF Getriebe", "98 °C", "aus – Fahrzeug fährt"));
        assertEquals("ATF Getriebe: " + ObdSession.INVALID_TEXT,
                TileRules.atfTileDescription("ATF Getriebe", ObdSession.INVALID_TEXT, null));
    }
}
