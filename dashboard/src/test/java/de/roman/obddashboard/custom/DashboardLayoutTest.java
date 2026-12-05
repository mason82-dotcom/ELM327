package de.roman.obddashboard.custom;

import static org.junit.Assert.assertArrayEquals;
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

    // ------------------------------------------------------------ Review PR #71

    @Test
    public void gaugeDecimalsAreClampedLikeTheEditor() {
        assertEquals(0, new DashboardLayout.GaugeWidgetConfig(-1, Double.NaN, Double.NaN, false).decimals);
        assertEquals(3, new DashboardLayout.GaugeWidgetConfig(9, Double.NaN, Double.NaN, false).decimals);
        assertEquals(2, new DashboardLayout.GaugeWidgetConfig(2, Double.NaN, Double.NaN, false).decimals);
    }

    @Test
    public void tileTextSizeIsClamped() {
        assertEquals(10, new DashboardLayout.TileWidgetConfig(Double.NaN, Double.NaN, 1).textSizeSp);
        assertEquals(48, new DashboardLayout.TileWidgetConfig(Double.NaN, Double.NaN, 500).textSizeSp);
        assertEquals(18, DashboardLayout.TileWidgetConfig.createDefault().textSizeSp);
    }

    @Test
    public void unknownWidgetTypeIsReportedNotThrown() {
        assertNull(DashboardLayout.Widget.typeOf("SPEEDOMETER"));
        assertNull(DashboardLayout.Widget.typeOf(null));
        assertNull(DashboardLayout.Widget.typeOf("gauge"));
        assertEquals(DashboardLayout.Widget.Type.TILE, DashboardLayout.Widget.typeOf("TILE"));
        String msg = DashboardLayout.Widget.unknownTypeMessage("SPEEDOMETER");
        assertEquals("Import fehlgeschlagen: unbekannter Widget-Typ „SPEEDOMETER“", DashboardLayout.importErrorText(msg));
        assertTrue(DashboardLayout.importErrorText("Unterminated object").startsWith("Import fehlgeschlagen (ungültiges"));
    }

    @Test
    public void graphRangeFallsBackWhenMaxNotAboveMin() {
        // nur Y-Min über dem Standard-Max (Kühlmittel −20…130) → vorher min 200 > max 130
        DashboardLayout.GraphOverlayConfig onlyMin = new DashboardLayout.GraphOverlayConfig(200, Double.NaN);
        assertFalse(onlyMin.rangeValid(-20, 130));
        assertArrayEquals(new double[] {-20, 130}, onlyMin.range(-20, 130), 0);
        DashboardLayout.GraphOverlayConfig equal = new DashboardLayout.GraphOverlayConfig(50, 50);
        assertArrayEquals(new double[] {-20, 130}, equal.range(-20, 130), 0);
        DashboardLayout.GraphOverlayConfig ok = new DashboardLayout.GraphOverlayConfig(60, Double.NaN);
        assertTrue(ok.rangeValid(-20, 130));
        assertArrayEquals(new double[] {60, 130}, ok.range(-20, 130), 0);
        assertArrayEquals(new double[] {-20, 130}, DashboardLayout.GraphOverlayConfig.createDefault().range(-20, 130), 0);
    }

    @Test
    public void graphShowsOnePid() {
        assertEquals("0C", DashboardLayout.singlePidRef("0C,0D,05"));
        assertEquals("05", DashboardLayout.singlePidRef(" 05 "));
        assertEquals("", DashboardLayout.singlePidRef(null));
    }
}
