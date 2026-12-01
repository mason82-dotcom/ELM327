package de.roman.obddashboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

public class TrendSpecTest {
    @Test public void pidsAreUniqueAndRangesValid() {
        Set<Integer> pids = new HashSet<>();
        for (TrendSpec t : TrendSpec.ALL) {
            assertTrue("doppelte PID " + t.pid, pids.add(t.pid));
            assertTrue(t.label, t.max > t.min);
        }
    }

    @Test public void lookupFallsBackToFirstCurve() {
        assertEquals("Kühlmittel", TrendSpec.of(0x05).label);
        assertEquals(TrendSpec.ALL.get(0), TrendSpec.of(0x42));
    }

    @Test public void gaugeCurvesShareTheGaugeScale() {
        assertEquals(GaugeScale.RPM.max, TrendSpec.of(0x0C).max, 0);
        assertEquals(GaugeScale.COOLANT.min, TrendSpec.of(0x05).min, 0);
    }
}
