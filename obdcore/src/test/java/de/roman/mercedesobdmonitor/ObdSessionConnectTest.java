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
}
