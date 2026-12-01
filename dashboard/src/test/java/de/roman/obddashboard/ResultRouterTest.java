package de.roman.obddashboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import de.roman.mercedesobdmonitor.ObdSession;
import org.junit.Test;

public class ResultRouterTest {
    @Test
    public void resultsGoToThePageOfTheirOperation() {
        assertEquals(ResultRouter.Target.DTC_DETAILS, ResultRouter.route(ObdSession.Op.DTC, "OBD-II Fehlercodes"));
        assertEquals(ResultRouter.Target.MODE06, ResultRouter.route(ObdSession.Op.MISFIRE, "Aussetzer-Analyse"));
        assertEquals(ResultRouter.Target.INSPECTION, ResultRouter.route(ObdSession.Op.INSPECTION, "HU/AU-Vorab-Check"));
        assertEquals(ResultRouter.Target.MONITOR_TESTS, ResultRouter.route(ObdSession.Op.MONITOR_TESTS, "Monitortests (Mode 06)"));
        assertEquals(ResultRouter.Target.STARTER, ResultRouter.route(ObdSession.Op.STARTER, "Starttest"));
        assertEquals(ResultRouter.Target.CAN_MONITOR, ResultRouter.route(ObdSession.Op.CAN_MONITOR, "Bus mitlesen"));
        assertEquals(ResultRouter.Target.KWP, ResultRouter.route(ObdSession.Op.KWP, "Kennung + Getriebe-Fehler (ADR-004)"));
    }

    @Test
    public void routingDoesNotDependOnTitlesOrTiming() {
        // A renamed result title or a result replayed after the activity was recreated still lands on its page.
        assertEquals(ResultRouter.Target.MODE06, ResultRouter.route(ObdSession.Op.MISFIRE, "irgendein Titel"));
        // A plain dialog is never taken for a stale diagnosis result.
        assertEquals(ResultRouter.Target.DIALOG, ResultRouter.route(null, "OBD-II Fehlercodes"));
        assertEquals(ResultRouter.Target.DIALOG, ResultRouter.route(null, "Hinweis"));
        assertEquals(ResultRouter.Target.DIALOG, ResultRouter.route(null, null));
    }

    @Test
    public void trimAndWarmupInstructionsGoToTrim() {
        for (String t : new String[]{"Fuel-Trim-Test gestartet", "Leerlaufmessung abgeschlossen", "Fuel-Trim-Auswertung",
                "Warmlauf-Check gestartet", "Motor noch nicht warm"})
            assertEquals(t, ResultRouter.Target.TRIM, ResultRouter.route(null, t));
    }

    @Test
    public void eachTargetShowsItsPageAsBefore() {
        // wie der frühere switch in DashboardActivity#handle (Refactoring 01.12.2026)
        assertEquals(Page.DTC_DETAILS, ResultRouter.Target.DTC_DETAILS.page());
        assertEquals(Page.MODE06, ResultRouter.Target.MODE06.page());
        assertEquals(Page.MODE06, ResultRouter.Target.MONITOR_TESTS.page());
        assertEquals(Page.INSPECTION, ResultRouter.Target.INSPECTION.page());
        assertEquals(Page.TRIM, ResultRouter.Target.STARTER.page());
        for (ResultRouter.Target t : new ResultRouter.Target[] {ResultRouter.Target.PROFILE, ResultRouter.Target.ATF,
                ResultRouter.Target.CAN_MONITOR, ResultRouter.Target.KWP}) {
            assertEquals(t.name(), Page.ANALYSIS, t.page());
            assertEquals("Seite hat eine Überschrift: nur die Meldung", "M", t.storedText("T", "M"));
        }
        assertNull(ResultRouter.Target.TRIM.page());
        assertNull(ResultRouter.Target.DIALOG.page());
    }

    @Test
    public void storageAndDialogs() {
        assertEquals("T\n\nM", ResultRouter.Target.DTC_DETAILS.storedText("T", "M"));
        assertEquals("M", ResultRouter.Target.STARTER.storedText("T", "M"));
        assertTrue(ResultRouter.Target.TRIM.stored());
        assertTrue("Anleitung verlangt eine Handlung", ResultRouter.Target.TRIM.dialog());
        assertFalse(ResultRouter.Target.DIALOG.stored());
        assertTrue(ResultRouter.Target.DIALOG.dialog());
        for (ResultRouter.Target t : ResultRouter.Target.values()) {
            if (t == ResultRouter.Target.TRIM || t == ResultRouter.Target.DIALOG) continue;
            assertTrue(t.name(), t.stored());
            assertFalse(t.name() + ": Ergebnis ohne Dialog", t.dialog());
        }
    }
}
