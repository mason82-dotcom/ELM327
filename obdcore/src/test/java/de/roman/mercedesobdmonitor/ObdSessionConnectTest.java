package de.roman.mercedesobdmonitor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * Die Sitzung ({@link ObdSession}) gegen den ELM327-Nachbau, ohne Android: feste Uhr und sofortiger Poster
 * ({@link SessionRuntime}), Verbindung über {@code startForTest}. Prüft die Verdrahtung, die bisher nur im Emulator
 * lief: Verbinden, Befehlsfolge der Initialisierung, Statusmeldungen, Trennen und Sitzungswechsel.
 */
public class ObdSessionConnectTest {
    /** Uhr von Hand, Poster führt sofort aus (Aufrufe kommen aus den IO-Threads der Sitzung). */
    private static final class TestRuntime implements SessionRuntime {
        final AtomicLong now = new AtomicLong(1_000);
        final List<Runnable> delayed = new CopyOnWriteArrayList<>();
        @Override public long now() { return now.get(); }
        @Override public void post(Runnable r) { r.run(); }
        @Override public void postDelayed(Runnable r, long delayMs) { delayed.add(r); }
        @Override public void cancel(Runnable r) { delayed.remove(r); }
    }

    /** Merkt Status und Konsole; alles Übrige ist für diese Tests ohne Belang. */
    private static final class Recorder implements ObdSession.Listener {
        final List<String> status = new CopyOnWriteArrayList<>();
        final List<String> console = new CopyOnWriteArrayList<>();
        final List<Double> speedSamples = new CopyOnWriteArrayList<>();   // PID 0D in km/h
        @Override public void onPidSample(int pid, double value) { if (pid == 0x0D) speedSamples.add(value); }
        @Override public void render(ObdSession.State s) { }
        @Override public void onStatus(String text) { status.add(text); }
        @Override public void onConsole(String text) { console.add(text); }
        @Override public void onPidValue(int pid, String text) { }
        @Override public void onLatency(long ms) { }
        @Override public void onStats(String text) { }
        @Override public void onPassive(ObdSession.State state) { }
        @Override public void onFuelTest(String button, String status) { }
        @Override public void onBusy(ObdSession.Op op, boolean busy) { }
        @Override public void onDialog(String title, String message) { }
        @Override public void onToast(String message) { }
        boolean statusStartsWith(String prefix) {
            for (String s : status) if (s.startsWith(prefix)) return true;
            return false;
        }
    }

    private java.util.function.LongSupplier savedClock;
    private ElmFake fake;
    private ElmFake second;
    private ObdSession session;
    private Recorder ui;

    @Before
    public void setUp() throws Exception {
        savedClock = Elm327Client.clock;
        Elm327Client.clock = () -> System.nanoTime() / 1_000_000L;
        fake = new ElmFake();
        fake.answers = ObdSessionConnectTest::answer;
        session = new ObdSession(new TestRuntime());
        ui = new Recorder();
        session.setUiListener(ui);
    }

    @After
    public void tearDown() throws Exception {
        session.disconnect();
        fake.close();
        if (second != null) second.close();
        Elm327Client.clock = savedClock;
    }

    /** Ein Adapter an einem CAN-Fahrzeug, das nur PID 01 meldet. */
    private static String answer(String cmd) {
        switch (cmd) {
            case "ATZ": case "ATI": return "ELM327 v1.5";
            case "ATRV": return "12.4V";
            case "ATDP": return "ISO 15765-4 (CAN 11/500)";
            case "ATDPN": return "A6";
            case "0100": return "41 00 80 00 00 00";
            case "AT@1": return "?";
            default: return cmd.startsWith("AT") ? "OK" : "NO DATA";
        }
    }

    /** Wie {@link #answer}, aber meldet PID 0D (Geschwindigkeit) und antwortet darauf mit {@code speedAnswer}. */
    private static java.util.function.Function<String, String> withSpeed(String speedAnswer) {
        return cmd -> {
            if (cmd.equals("0100")) return "41 00 00 08 00 00";   // nur PID 0D
            if (cmd.equals("010D")) return speedAnswer;
            return answer(cmd);
        };
    }

    private static void await(String what, BooleanSupplier ok) throws InterruptedException {
        long end = System.currentTimeMillis() + 10_000;
        while (!ok.getAsBoolean()) {
            if (System.currentTimeMillis() > end) throw new AssertionError("Timeout: " + what);
            Thread.sleep(20);
        }
    }

    private void connect() throws InterruptedException {
        assertTrue(session.startForTest("127.0.0.1", fake.port(), ElmLink.Tcp.opener("127.0.0.1", fake.port(), null)));
        await("Status „Verbunden“", () -> ui.statusStartsWith("Verbunden"));
    }

    @Test
    public void connectRunsTheInitSequenceAndReportsConnected() throws Exception {
        connect();
        assertTrue(ui.statusStartsWith("Verbinde mit"));
        // Reihenfolge der Initialisierung: Reset, Echo/Linefeed/Leerzeichen/Header aus, Protokoll automatisch
        List<String> sent = new java.util.ArrayList<>(fake.received);
        assertEquals("ATZ", sent.get(0));
        assertTrue(sent.indexOf("ATE0") > sent.indexOf("ATZ"));
        assertTrue(sent.indexOf("ATSP0") > sent.indexOf("ATE0"));
        assertTrue(sent.contains("0100"));
        assertTrue(sent.contains("ATDPN"));
        // Kein Schreib- oder Löschdienst in der ganzen Sitzung (nur lesen)
        for (String c : sent) assertFalse("gesperrter Befehl gesendet: " + c, c.startsWith("04"));
        assertTrue(ui.console.stream().anyMatch(l -> l.contains("Protokoll:")));
    }

    @Test
    public void disconnectEndsTheSessionAndChangesTheSessionId() throws Exception {
        connect();
        int id = session.sessionId();
        session.disconnect();
        assertTrue(session.sessionId() != id);
        assertTrue(session.wasUserDisconnect());
        await("Status „Getrennt“", () -> ui.statusStartsWith("Getrennt"));
        assertEquals("Getrennt", ui.status.get(ui.status.size() - 1));
    }

    /**
     * Der Fall aus dem Review von 1.17.1: Die alte Verbindung hat eine Antwort angefordert, die erst nach dem
     * Wechsel eintrifft. Ihr Wert (5 km/h) darf in der neuen Sitzung nie erscheinen; dort gilt nur, was die neue
     * Verbindung liefert (50 km/h).
     */
    @Test
    public void lateAnswerOfThePreviousConnectionNeverShowsInTheNewSession() throws Exception {
        fake.answers = withSpeed("@delay=1500;7E803410D05");      // alt: 5 km/h, aber 1,5 s zu spät
        connect();
        await("Abfrage von PID 0D an der alten Verbindung", () -> fake.received.contains("010D"));
        assertTrue("vor dem Wechsel darf noch nichts angekommen sein", ui.speedSamples.isEmpty());

        second = new ElmFake();
        second.answers = withSpeed("7E803410D32");                // neu: 50 km/h, sofort
        int oldId = session.sessionId();
        assertTrue(session.startForTest("127.0.0.1", second.port(), ElmLink.Tcp.opener("127.0.0.1", second.port(), null)));
        assertTrue("neue Sitzungskennung", session.sessionId() != oldId);
        try {
            await("Messwert der neuen Verbindung", () -> ui.speedSamples.contains(50.0));
        } catch (AssertionError e) {
            throw new AssertionError(e.getMessage() + " | status=" + ui.status + " | console=" + ui.console + " | gesendet=" + second.received + " | samples=" + ui.speedSamples);
        }

        Thread.sleep(2000);   // die Zeit, in der die späte Antwort der alten Verbindung eintreffen würde
        assertFalse("später Wert der alten Verbindung ist aufgetaucht: " + ui.speedSamples, ui.speedSamples.contains(5.0));
        assertEquals(50.0, ui.speedSamples.get(ui.speedSamples.size() - 1), 0.0);
    }

    /**
     * Die Schutzprüfung selbst, ohne Zeitabhängigkeit: Ein Wert, der mit der Kennung der alten Sitzung veröffentlicht
     * wird (späte Antwort), wird abgewiesen und erscheint weder im Cache noch in der Anzeige; mit der aktuellen
     * Kennung kommt er an.
     */
    @Test
    public void valueWithAStaleSessionIdIsRejected() throws Exception {
        connect();
        int oldId = session.sessionId();
        second = new ElmFake();
        second.answers = ObdSessionConnectTest::answer;
        assertTrue(session.startForTest("127.0.0.1", second.port(), ElmLink.Tcp.opener("127.0.0.1", second.port(), null)));
        int newId = session.sessionId();
        assertTrue(newId != oldId);

        ObdPid speed = null;
        for (ObdPid p : ObdPid.defaultPids()) if (p.pid == 0x0D) speed = p;
        assertTrue("PID 0D bekannt", speed != null);

        assertFalse("alte Sitzung muss abgewiesen werden",
                session.publishLive(oldId, speed, 5.0, "5 km/h", 10, "7E803410D05", true));
        assertFalse("kein Wert der alten Sitzung in der Anzeige", ui.speedSamples.contains(5.0));
        assertTrue("aktuelle Sitzung wird angenommen",
                session.publishLive(newId, speed, 50.0, "50 km/h", 10, "7E803410D32", true));
        assertTrue(ui.speedSamples.contains(50.0));
        assertFalse(ui.speedSamples.contains(5.0));
    }

    /** Ordner kommen über {@link SessionHost}: das CSV-Log landet im Logordner der Umgebung, im Format der Doku. */
    @Test
    public void csvLogIsWrittenToTheLogDirectoryOfTheHost() throws Exception {
        final java.io.File dir = java.nio.file.Files.createTempDirectory("obd-log").toFile();
        SessionHost env = new SessionHost() {
            @Override public android.net.ConnectivityManager connectivity() { return null; }
            @Override public java.io.File logDirectory() { return dir; }
            @Override public java.io.File filesDir() { return dir; }
        };
        try {
            fake.answers = withSpeed("7E803410D32");
            assertTrue(session.startForTest(env, "127.0.0.1", fake.port(),
                    ElmLink.Tcp.opener("127.0.0.1", fake.port(), null)));
            await("Messwert", () -> ui.speedSamples.contains(50.0));
            session.disconnect();   // schreibt den Puffer auf die Platte

            java.io.File[] logs = dir.listFiles((d, n) -> n.startsWith("Mercedes_OBD2_Monitor_") && n.endsWith(".csv"));
            assertTrue("eine CSV-Datei erwartet", logs != null && logs.length == 1);
            List<String> lines = java.nio.file.Files.readAllLines(logs[0].toPath(), java.nio.charset.StandardCharsets.UTF_8);
            assertEquals("timestamp;pid;name;value;unit;latency_ms;raw", lines.get(0));
            assertTrue("Zeile für PID 0D mit Rohantwort: " + lines,
                    lines.stream().skip(1).anyMatch(l -> l.contains(";0D;") && l.contains("50.000000") && l.endsWith("\"7E803410D32\"")));
        } finally {
            java.io.File[] all = dir.listFiles();
            if (all != null) for (java.io.File f : all) f.delete();
            dir.delete();
        }
    }

    /**
     * Log 18.12.2026: Lücken bis 15 s ohne Erklärung, weil das CSV nur gültige Werte enthielt. Jetzt stehen NO DATA und
     * Zeitüberschreitung als Ereigniszeilen (value leer, raw „#…“) im Log, mit der verstrichenen Zeit.
     */
    @Test
    public void failedPollsAreLoggedAsEventRows() throws Exception {
        final java.io.File dir = java.nio.file.Files.createTempDirectory("obd-log").toFile();
        SessionHost env = new SessionHost() {
            @Override public android.net.ConnectivityManager connectivity() { return null; }
            @Override public java.io.File logDirectory() { return dir; }
            @Override public java.io.File filesDir() { return dir; }
        };
        java.util.concurrent.atomic.AtomicInteger speedPolls = new java.util.concurrent.atomic.AtomicInteger();
        try {
            fake.answers = cmd -> {
                if (cmd.equals("0100")) return "41 00 00 08 00 00";   // nur PID 0D
                if (!cmd.equals("010D")) return answer(cmd);
                return switch (speedPolls.incrementAndGet()) {
                    case 1 -> "@delay=1000;7E803410D14";   // erste Anfrage: lange Frist, gültig (20 km/h)
                    case 2 -> "NO DATA";
                    case 3 -> "@delay=2500;7E803410D1E";   // Zeitüberschreitung (Frist 1,8 s)
                    default -> "7E803410D32";              // danach 50 km/h
                };
            };
            assertTrue(session.startForTest(env, "127.0.0.1", fake.port(),
                    ElmLink.Tcp.opener("127.0.0.1", fake.port(), null)));
            await("Messwert nach der Zeitüberschreitung", () -> ui.speedSamples.contains(50.0));
            session.disconnect();

            java.io.File[] logs = dir.listFiles((d, n) -> n.startsWith("Mercedes_OBD2_Monitor_") && n.endsWith(".csv"));
            assertTrue("eine CSV-Datei erwartet", logs != null && logs.length == 1);
            List<String> lines = java.nio.file.Files.readAllLines(logs[0].toPath(), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue("NO DATA als Ereignis: " + lines, lines.stream().anyMatch(
                    l -> l.contains(";0D;\"Geschwindigkeit\";;\"\";") && l.endsWith("\"#NO DATA NO DATA\"")));
            String timeout = lines.stream().filter(l -> l.contains(";0D;") && l.contains("\"#Timeout")).findFirst()
                    .orElseThrow(() -> new AssertionError("Timeout als Ereignis fehlt: " + lines));
            long ms = Long.parseLong(timeout.split(";")[5]);
            assertTrue("Dauer mit Frist: " + ms, ms >= 1_800);
            // Messwerte bleiben unverändert; der Import zählt Ereignisse nicht als kaputte Zeilen
            LogReplay.Result r = LogReplay.read(java.nio.file.Files.newBufferedReader(logs[0].toPath()),
                    java.time.ZoneId.of("Europe/Berlin"));
            assertEquals(0, r.skippedRows);
            assertTrue(r.eventRows >= 2);
        } finally {
            java.io.File[] all = dir.listFiles();
            if (all != null) for (java.io.File f : all) f.delete();
            dir.delete();
        }
    }
}
