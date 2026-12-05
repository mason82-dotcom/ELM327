package de.roman.obddashboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

/** Mehrere Anzeigen je PID: alle werden aktualisiert, nicht nur die zuletzt gebaute (Review PR #71). */
public class ViewsByPidTest {
    @Test
    public void twoWidgetsOfSamePidAreBothKept() {
        ViewsByPid<String> v = new ViewsByPid<>();
        v.put(0x0C, "Instrument");
        v.put(0x0C, "Kachel");
        v.put(0x0D, "Tempo");
        assertEquals(List.of("Instrument", "Kachel"), v.get(0x0C));
        assertEquals(List.of("Tempo"), v.get(0x0D));
    }

    @Test
    public void unknownPidIsEmptyAndClearRemovesAll() {
        ViewsByPid<String> v = new ViewsByPid<>();
        assertTrue(v.get(0x05).isEmpty());
        v.put(0x05, "Kühlmittel");
        v.clear();
        assertTrue(v.get(0x05).isEmpty());
    }

    @Test(expected = UnsupportedOperationException.class)
    public void listIsReadOnly() {
        ViewsByPid<String> v = new ViewsByPid<>();
        v.put(0x0C, "a");
        v.get(0x0C).add("b");
    }
}
