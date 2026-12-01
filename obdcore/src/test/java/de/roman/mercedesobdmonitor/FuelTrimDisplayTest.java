package de.roman.mercedesobdmonitor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** Statuszeile des Fuel-Trim-Tests (aus ObdSession#updatePassiveDiagnostics herausgelöst). */
public class FuelTrimDisplayTest {
    /** Der frühere Code aus ObdSession, wörtlich: Knopf und Status nach einem Takt. */
    private static String[] before(String button, boolean koeo, boolean showTest, FuelTrimTest.Update u) {
        String status;
        if (koeo) {
            status = "Fuel-Trim-Test: Motor aus · STFT/Soll-Lambda derzeit nicht bewerten";
        } else if (showTest) {
            status = "Fuel-Trim-Test: " + u.status;
        } else {
            status = FuelTrimTest.READY;
        }
        if (u.failed) {
            button = FuelTrimTest.BUTTON;
            status = "Fuel-Trim-Test: " + u.status;
        }
        if (u.completed && u.report != null) {
            button = FuelTrimTest.BUTTON;
            status = "Fuel-Trim-Test: abgeschlossen";
        }
        return new String[] {button, status};
    }

    @Test public void sameAsBeforeForEveryCombination() {
        String running = "Fuel-Trim-Test beenden";
        for (boolean koeo : new boolean[] {false, true})
            for (boolean show : new boolean[] {false, true})
                for (boolean completed : new boolean[] {false, true})
                    for (String report : new String[] {null, "Bericht"})
                        for (boolean failed : new boolean[] {false, true}) {
                            FuelTrimTest.Update u = new FuelTrimTest.Update("Leerlauf 12 s", false, completed, report, failed);
                            String[] old = before(running, koeo, show, u);
                            FuelTrimTest.Display d = FuelTrimTest.display(koeo, show, u);
                            String what = koeo + "/" + show + "/" + completed + "/" + report + "/" + failed;
                            assertEquals(what, old[0], d.button == null ? running : d.button);
                            assertEquals(what, old[1], d.status);
                        }
    }

    @Test public void typicalLines() {
        FuelTrimTest.Update idle = new FuelTrimTest.Update("Leerlauf 12 s", false, false, null);
        assertEquals(FuelTrimTest.READY, FuelTrimTest.display(false, false, idle).status);
        assertNull("Knopf bleibt, solange der Test läuft", FuelTrimTest.display(false, true, idle).button);
        assertEquals("Fuel-Trim-Test: Leerlauf 12 s", FuelTrimTest.display(false, true, idle).status);
    }
}
