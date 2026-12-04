package de.roman.obddashboard.custom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Hilfen des Layout-Editors, die ohne Android laufen (JSON braucht das Gerät und bleibt hier außen vor). */
public class DashboardLayoutTest {
    @Test
    public void firstPidParsesHexReference() {
        assertEquals(0x0C, DashboardLayout.firstPid("0C"));
        assertEquals(0x06, DashboardLayout.firstPid(" 06 , 07,08"));
        assertEquals(0x0D, DashboardLayout.firstPid("0x0d"));
        assertEquals(-1, DashboardLayout.firstPid(""));
        assertEquals(-1, DashboardLayout.firstPid(null));
        assertEquals(-1, DashboardLayout.firstPid("XY"));
        assertEquals(-1, DashboardLayout.firstPid("010C"));   // kein Befehl, nur eine PID
    }

    @Test
    public void onlyPolledPidsAreKnown() {
        assertNotNull(DashboardLayout.knownPid(0x0C));
        assertNotNull(DashboardLayout.knownPid(0x42));
        assertNull(DashboardLayout.knownPid(-1));
        assertNull(DashboardLayout.knownPid(0xFF));
    }

    @Test
    public void gaugeScalesOnlyForStandardInstruments() {
        assertTrue(DashboardLayout.hasGaugeScale(0x0C));
        assertTrue(DashboardLayout.hasGaugeScale(0x0D));
        assertTrue(DashboardLayout.hasGaugeScale(0x05));
        assertFalse(DashboardLayout.hasGaugeScale(0x42));
    }

    @Test
    public void defaultGaugeConfigKeepsStandardThresholds() {
        DashboardLayout.GaugeWidgetConfig rpm = DashboardLayout.GaugeWidgetConfig.createDefault(0x0C);
        assertTrue(Double.isNaN(rpm.warnFrom));
        assertTrue(Double.isNaN(rpm.alarmFrom));
        assertTrue(rpm.showBadge);
        assertFalse(DashboardLayout.GaugeWidgetConfig.createDefault(0x05).showBadge);
    }

    @Test
    public void clampLimitsGrid() {
        assertEquals(0, DashboardLayout.clamp(-3, 0, DashboardLayout.GRID_MAX - 1));
        assertEquals(DashboardLayout.GRID_MAX, DashboardLayout.clamp(1000, 1, DashboardLayout.GRID_MAX));
    }
}
