package de.roman.mercedesobdmonitor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

/**
 * Kern gegen den echten ELM327-Simulator (Ircama ELM327-emulator 4.0.0, Szenario {@code car}, siehe
 * tools/elm327-emulator) – ohne Android und ohne Handy. Prüft, was die Fakes der übrigen Tests nicht können: echtes
 * Echo, „SEARCHING...“, Leerzeilen, Prompt-Takt und mehrteilige Antworten eines fremden ELM327-Nachbaus.
 *
 * Nur mit Umgebungsvariable {@code ELM_SIM=host:port}, sonst übersprungen (CI hat keinen Simulator):
 * <pre>
 *   python -m elm -n 35000 -i 127.0.0.1 -s car -b /dev/null &amp;
 *   ELM_SIM=127.0.0.1:35000 ./gradlew :obdcore:testDebugUnitTest --rerun --tests '*SimulatorIntegrationTest'
 * </pre>
 * Mit {@code proxy.py} davor und {@code ELM_SIM_MODES} (dieselben Modi, z. B. {@code dtc,atf}) prüft er zusätzlich
 * die Fehlercodes P0171/P0302 ({@code dtc}), Gang/ATF live aus der Getriebeantwort ({@code atf}, ADR-008) und echte
 * Antworten beider Steuergeräte des C350 ({@code c350}, Log vom 19.11.2026):
 * <pre>
 *   python3 tools/elm327-emulator/proxy.py dtc,atf,c350 --listen 127.0.0.1:35010 --upstream 127.0.0.1:35000 &amp;
 *   ELM_SIM=127.0.0.1:35010 ELM_SIM_MODES=dtc,atf,c350 ./gradlew :obdcore:testDebugUnitTest --rerun --tests '*Simulator*'
 * </pre>
 */
public class SimulatorIntegrationTest {
    private Elm327Client client;
    private DiagnosticJobsTest.FakeHost host;
    private java.util.function.LongSupplier savedClock;
    private String dpn;

    @Before
    public void setUp() throws IOException {
        String sim = System.getenv("ELM_SIM");
        Assume.assumeTrue("ELM_SIM=host:port nicht gesetzt – kein Simulator", sim != null && sim.contains(":"));
        savedClock = Elm327Client.clock;
        Elm327Client.clock = () -> System.nanoTime() / 1_000_000L;
        int colon = sim.lastIndexOf(':');
        client = new Elm327Client(sim.substring(0, colon), Integer.parseInt(sim.substring(colon + 1)), null);
        client.connect(3000);
        // Aufbau wie ObdSession: Reset, Echo aus, Protokoll automatisch, erste Anfrage mit langer Wartezeit
        assertTrue(client.sendCommand("ATZ", 3000).raw.contains("ELM327"));
        client.sendCommand("ATE0", 1500);
        client.sendCommand("ATSP0", 1500);
        Elm327Client.CommandResult first = client.sendCommand("0100", LinkPolicy.FIRST_REQUEST_TIMEOUT_MS);
        assertFalse(ObdParser.supportedPids(first.raw, 0x00).isEmpty());
        dpn = client.sendCommand("ATDPN", 1500).raw.trim();
        host = new DiagnosticJobsTest.FakeHost();
        host.protocolNumber = dpn;
    }

    @After
    public void tearDown() {
        if (client != null) client.close();
        if (savedClock != null) Elm327Client.clock = savedClock;
    }

    @Test
    public void protocolIsCan11BitWithLiveHeaders() throws IOException {
        assertEquals(Boolean.TRUE, ObdParser.isCanProtocol(dpn));
        assertTrue(dpn, LinkPolicy.isCan11Bit(dpn));
        client.sendCommand(LinkPolicy.liveHeaders(dpn), 1500);
        // Live-Abfrage wie im Poll-Loop: Antwort mit Header 7E8, als Wert vom Motorsteuergerät erkannt
        for (ObdPid pid : ObdPid.defaultPids()) {
            if (pid.pid != 0x0C && pid.pid != 0x05) continue;
            Elm327Client.CommandResult r = client.sendCommand(pid.command(), LinkPolicy.POLL_TIMEOUT_MS);
            PollOutcome.Result res = PollOutcome.classify(pid, r.raw);
            assertTrue(pid.command() + " → " + r.raw, res.outcome.isValue());
            assertTrue(r.raw, ObdParser.isEngineAnswer(r.raw, pid.pid));
        }
    }

    @Test
    public void dtcReportRunsAgainstSimulator() throws IOException {
        client.sendCommand(LinkPolicy.DIAG_HEADERS, 1500);
        String report = new DiagnosticJobs(host).readDtcReport(client);
        assertNotNull(report);
        assertTrue(report, report.contains("03") || report.contains("Mode 03") || report.contains("Fehlercodes"));
        assertTrue("keine Verbindung verworfen: " + host.log, host.dropped.isEmpty());
        if (mode("dtc")) {
            assertTrue(report, report.contains("P0171"));
            assertTrue(report, report.contains("P0302"));
        }
    }

    @Test
    public void inspectionReadsVinFromMultiFrameAnswer() throws IOException {
        client.sendCommand(LinkPolicy.DIAG_HEADERS, 1500);
        String report = new DiagnosticJobs(host).readInspection(client);
        // Szenario car: 09 02 als ISO-TP über drei Segmente; der Simulator wechselt die FIN je Abfrage
        assertTrue(report, java.util.regex.Pattern.compile("FIN: [A-HJ-NPR-Z0-9]{17}\\n").matcher(report).find());
        assertTrue("keine Verbindung verworfen: " + host.log, host.dropped.isEmpty());
    }

    @Test
    public void atfRequestRestoresObdHeaderOnNoData() throws IOException {
        client.sendCommand(LinkPolicy.DIAG_HEADERS, 1500);
        String report = new DiagnosticJobs(host).readAtfTemperature(client);
        assertNotNull(report);
        // Simulator kennt 21 30 nicht (NO DATA): Header trotzdem zurück auf 7DF, Verbindung bleibt
        assertEquals(CommandSafety.DEFAULT_HEADER, client.header());
        assertTrue("keine Verbindung verworfen: " + host.log, host.dropped.isEmpty());
        Elm327Client.CommandResult r = client.sendCommand("010C", LinkPolicy.POLL_TIMEOUT_MS);
        assertTrue(r.raw, PollOutcome.classify(ObdPid.defaultPids().get(0), r.raw).outcome.isValue());
    }

    /** Modus von proxy.py laut {@code ELM_SIM_MODES} (z. B. „dtc,atf=135“ → „dtc“, „atf“). */
    private static boolean mode(String name) {
        String modes = System.getenv("ELM_SIM_MODES");
        if (modes == null) return false;
        for (String m : modes.split(",")) if (m.trim().split("=")[0].equals(name)) return true;
        return false;
    }

    @Test
    public void c350AnswersOfBothEcusAreReadFromTheEngine() throws IOException {
        Assume.assumeTrue("nur mit proxy.py c350", mode("c350"));
        client.sendCommand(LinkPolicy.liveHeaders(dpn), 1500);
        // erste Antwort 01 05 im Log vom 19.11.: Getriebe zuerst (7E9 5B = 51 °C), dann Motor (7E8 5C = 52 °C)
        ObdPid coolant = pidOf(0x05);
        Elm327Client.CommandResult r = client.sendCommand(coolant.command(), LinkPolicy.POLL_TIMEOUT_MS);
        assertTrue(r.raw, r.raw.indexOf("7E9") < r.raw.indexOf("7E8"));
        PollOutcome.Result res = PollOutcome.classify(coolant, r.raw);
        assertTrue(r.raw, res.outcome.isValue());
        assertEquals("Wert des Motorsteuergeräts, nicht der zuerst eingetroffene", 52.0, res.value, 0.001);
        // 01 42: Motor 14,135 V, Getriebe 13,775 V
        ObdPid volt = pidOf(0x42);
        r = client.sendCommand(volt.command(), LinkPolicy.POLL_TIMEOUT_MS);
        assertEquals(14.135, PollOutcome.classify(volt, r.raw).value, 0.0005);
        // jede aufgezeichnete PID einige Runden wie im Poll-Loop: immer ein Wert, immer vom Motor
        int[] recorded = {0x0C, 0x10, 0x06, 0x08, 0x0D, 0x44, 0x07, 0x09, 0x03, 0x04, 0x45, 0x05, 0x42, 0x1F};
        for (int round = 0; round < 5; round++) {
            for (int p : recorded) {
                ObdPid pid = pidOf(p);
                r = client.sendCommand(pid.command(), LinkPolicy.POLL_TIMEOUT_MS);
                assertTrue(pid.command() + " → " + r.raw, PollOutcome.classify(pid, r.raw).outcome.isValue());
                assertTrue(pid.command() + " → " + r.raw, ObdParser.isEngineAnswer(r.raw, p));
            }
        }
    }

    private static ObdPid pidOf(int pid) {
        for (ObdPid p : ObdPid.defaultPids()) if (p.pid == pid) return p;
        throw new AssertionError("PID " + Integer.toHexString(pid) + " nicht in defaultPids");
    }

    @Test
    public void transmissionLiveReadsGearAndAtfThroughProxy() throws IOException {
        Assume.assumeTrue("nur mit proxy.py atf", mode("atf"));
        client.sendCommand(LinkPolicy.liveHeaders(dpn), 1500);
        TransmissionLive.Sample s = TransmissionLive.poll(client, () -> fail("Header muss zurück sein"));
        assertTrue(s.problem, s.valid());
        assertEquals("D 2→3", s.gear);                 // Fahrt vom 21.11., Berichtigung ADR-003 vom 25.11.
        assertEquals(2, s.gearNumber);
        assertNotNull(s.celsius);
        assertTrue("ATF " + s.celsius, s.celsius >= 100 && s.celsius <= 150);
        assertEquals(CommandSafety.DEFAULT_HEADER, client.header());
    }

    @Test
    public void transmissionLiveSwitchesOffOnSimulatorWithoutGearbox() throws IOException {
        Assume.assumeFalse("proxy.py atf liefert eine Getriebeantwort", mode("atf"));
        client.sendCommand(LinkPolicy.liveHeaders(dpn), 1500);
        TransmissionLive.Schedule schedule = new TransmissionLive.Schedule();
        boolean off = false;
        for (int i = 0; i < 5 && !off; i++) {
            TransmissionLive.Sample s = TransmissionLive.poll(client, () -> fail("Header muss zurück sein"));
            assertFalse(s.valid());
            off = schedule.onResult(s.valid(), s.problem);
        }
        assertTrue("nach wiederholt ungültiger Antwort aus (ADR-008)", off);
        assertEquals(CommandSafety.DEFAULT_HEADER, client.header());
    }

    @Test
    public void monitorTestsAndMisfiresRunWithoutDroppingTheLink() throws IOException {
        client.sendCommand(LinkPolicy.DIAG_HEADERS, 1500);
        DiagnosticJobs jobs = new DiagnosticJobs(host);
        assertNotNull(jobs.readMonitorTests(client));
        assertNotNull(jobs.readMisfires(client));
        assertNotNull(jobs.readVehicleProfile(client));
        assertTrue("keine Verbindung verworfen: " + host.log, host.dropped.isEmpty());
        assertEquals(CommandSafety.DEFAULT_HEADER, client.header());
    }

    @Test
    public void blockedCommandsNeverLeaveTheClient() throws IOException {
        for (String cmd : new String[] {"04", "ATSH7E0", "2E0101", "3101", "1003", "ATMA"}) {
            try {
                client.sendCommand(cmd, 1500);
                fail(cmd + " darf nicht gesendet werden");
            } catch (Elm327Client.Refused expected) {
                assertTrue(expected.getMessage(), expected.getMessage().startsWith("Read-Only-Schutz"));
            }
        }
        // Verbindung danach unverändert brauchbar
        assertTrue(client.sendCommand("0100", 2500).raw.contains("41 00"));
    }
}
