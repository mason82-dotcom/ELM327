package de.roman.obddashboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import de.roman.mercedesobdmonitor.ObdSession;
import org.junit.Test;

/** Statusanzeige der Verbindung und der Diagnosekarten ohne Gerät. */
public class StatusRulesTest {
    @Test
    public void opButtonsNeedAConnectionAndNoRunningJob() {
        assertTrue(StatusRules.opEnabled(true, false));
        assertFalse(StatusRules.opEnabled(true, true));
        assertFalse(StatusRules.opEnabled(false, false));
        assertFalse(StatusRules.opEnabled(false, true));
        assertEquals(1f, StatusRules.alpha(true), 0f);
        assertEquals(0.45f, StatusRules.alpha(false), 0f);
    }

    @Test
    public void dtcCancelOnlyWhileScanningAndNotAlreadyCancelling() {
        assertTrue(StatusRules.dtcCancelEnabled(true, true, false));
        assertFalse(StatusRules.dtcCancelEnabled(true, true, true));
        assertFalse(StatusRules.dtcCancelEnabled(true, false, false));
        assertFalse(StatusRules.dtcCancelEnabled(false, true, false));
    }

    @Test
    public void connectButtonAndStatsDefaults() {
        assertEquals("Trennen", StatusRules.connectButtonLabel(true));
        assertEquals("Verbinden", StatusRules.connectButtonLabel(false));
        assertEquals("Keine Diagnosedaten", StatusRules.statsText(""));
        assertEquals("Keine Diagnosedaten", StatusRules.statsText(null));
        assertEquals("12 Werte", StatusRules.statsText("12 Werte"));
    }

    @Test
    public void wifiHintOnlyAfterAFailedConnectionAndNamesTheAddress() {
        assertNull(StatusRules.wifiHint(null, "192.168.0.10"));
        assertNull(StatusRules.wifiHint("Verbunden · ELM327", "192.168.0.10"));
        assertNull(StatusRules.wifiHint("Verbinde mit TCP 192.168.0.10:35000 …", "192.168.0.10"));
        String hint = StatusRules.wifiHint("Verbindung fehlgeschlagen", "  192.168.0.10 ");
        assertTrue(hint, hint.contains("(Adresse 192.168.0.10)"));
        assertTrue(hint.contains("WLAN des ELM327-Adapters"));
    }

    @Test
    public void starterStatusOnlyWhileTheTestRuns() {
        assertEquals("Motor starten", StatusRules.starterStatus("Starttest: Motor starten", true));
        assertNull(StatusRules.starterStatus("Starttest: Motor starten", false));
        assertNull(StatusRules.starterStatus("Verbunden", true));
        assertNull(StatusRules.starterStatus(null, true));
        // ohne Text nach dem Doppelpunkt kein Absturz (früher substring über das Ende hinaus)
        assertNull(StatusRules.starterStatus("Starttest:", true));
        assertEquals("", StatusRules.starterStatus("Starttest: ", true));
    }

    @Test
    public void starterButtonAndBusyNotes() {
        assertEquals("Starttest", StatusRules.starterButtonLabel(false));
        assertEquals("Starttest abbrechen", StatusRules.starterButtonLabel(true));
        assertEquals("Starttest läuft …", StatusRules.busyNote(ObdSession.Op.STARTER));
        assertEquals("Lese Mode 06 (Aussetzer) …", StatusRules.busyNote(ObdSession.Op.MISFIRE));
        assertEquals("Lese Mode-06-Monitortests …", StatusRules.busyNote(ObdSession.Op.MONITOR_TESTS));
        assertEquals("HU/AU-Vorcheck läuft …", StatusRules.busyNote(ObdSession.Op.INSPECTION));
        assertNull(StatusRules.busyNote(ObdSession.Op.DTC));
    }

    @Test
    public void dtcCardFollowsTheBusyStateNotStatusTexts() {
        assertEquals(StatusRules.DTC_READING, StatusRules.dtcBusyText(true, false, "irgendwas"));
        assertEquals(StatusRules.DTC_CANCELLING, StatusRules.dtcBusyText(true, true, StatusRules.DTC_READING));
        // beendet ohne Ergebnis: Hinweis ersetzt „Lese …“ und „wird abgebrochen“
        assertEquals(StatusRules.DTC_ENDED_WITHOUT_RESULT, StatusRules.dtcBusyText(false, false, StatusRules.DTC_READING));
        assertEquals(StatusRules.DTC_ENDED_WITHOUT_RESULT, StatusRules.dtcBusyText(false, true, StatusRules.DTC_CANCELLING));
        // ein bereits angezeigtes Ergebnis bleibt stehen
        assertNull(StatusRules.dtcBusyText(false, false, "P0171 – System zu mager"));
        assertNull(StatusRules.dtcBusyText(false, false, ""));
    }

    @Test
    public void mode06CardJoinsBothReports() {
        assertNull(StatusRules.mode06Text(null, null));
        assertEquals("A", StatusRules.mode06Text("A", null));
        assertEquals("M", StatusRules.mode06Text(null, "M"));
        assertEquals("A\n\nM", StatusRules.mode06Text("A", "M"));
    }

    @Test
    public void busStateWarnsOnlyWhenCanIsExpectedButNotReported() {
        assertEquals(Palette.WARN, StatusRules.busStateColor(false, true));
        assertEquals(Palette.MUTED, StatusRules.busStateColor(true, true));
        assertEquals(Palette.MUTED, StatusRules.busStateColor(null, true));     // noch nicht verbunden
        assertEquals(Palette.MUTED, StatusRules.busStateColor(false, false));   // Profil erwartet kein CAN
    }

    @Test
    public void idleAndOperatingColors() {
        assertEquals(Palette.OK, StatusRules.idleColor("Leerlauf plausibel: 690 U/min"));
        assertEquals(Palette.WARN, StatusRules.idleColor("Leerlauf zu hoch: 1100 U/min"));
        assertEquals(Palette.MUTED, StatusRules.operatingColor("Betrieb: –", Palette.OK));
        assertEquals(Palette.OK, StatusRules.operatingColor("Betrieb: warm", Palette.OK));
    }
}
