package de.roman.mercedesobdmonitor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * Adapterkennung: Einordnung der Antworten und Ablauf gegen den ELM327-Nachbau ({@link ElmFake}) über den
 * gesperrten Sendeweg des Clients.
 */
public class AdapterFingerprintTest {
    private java.util.function.LongSupplier savedClock;

    @Before
    public void clock() {
        savedClock = Elm327Client.clock;
        Elm327Client.clock = () -> System.nanoTime() / 1_000_000L;
    }

    @After
    public void restore() {
        Elm327Client.clock = savedClock;
    }

    // ------------------------------------------------------------ Einordnung

    @Test
    public void unusableAnswersAreNeverIdentified() {
        String[] junk = {null, "", "   ", "?", "ERROR", "OK", "WELCOME", "\r\r>", "ATI", "NO DATA", "UNABLE TO CONNECT",
                "STOPPED", "BUS INIT: ...ERROR", "Timeout"};
        for (String a : junk) {
            for (String b : junk) {
                AdapterFingerprint.Result r = AdapterFingerprint.identify(a, b);
                assertEquals("ATI=" + a + " AT@1=" + b, AdapterFingerprint.Kind.UNKNOWN, r.kind);
                assertFalse(r.identified());
                assertTrue(r.logLine().contains("unbekannt"));
            }
        }
    }

    @Test
    public void v15IsCloneFirmware() {
        AdapterFingerprint.Result r = AdapterFingerprint.identify("ELM327 v1.5", "?");
        assertEquals(AdapterFingerprint.Kind.CLONE_V15, r.kind);
        assertEquals("1.5", r.version);
        assertTrue(r.identified());
        assertTrue(r.logLine().contains("nie veröffentlicht"));
        assertEquals("?", r.at1);
    }

    @Test
    public void releasedVersionIsOnlyReported() {
        AdapterFingerprint.Result r = AdapterFingerprint.identify("ELM327 v2.1", "OBDII to RS232 Interpreter");
        assertEquals(AdapterFingerprint.Kind.ELM327_REPORTED, r.kind);
        assertEquals("2.1", r.version);
        assertTrue(r.logLine().contains("Herkunft daraus nicht ableitbar"));
        assertFalse(r.logLine().contains("Original"));

        assertEquals("1.4b", AdapterFingerprint.identify("ELM327 v1.4b", null).version);
    }

    @Test
    public void unreleasedOtherVersionIsUnknown() {
        assertEquals(AdapterFingerprint.Kind.UNKNOWN, AdapterFingerprint.identify("ELM327 v9.9", "?").kind);
        assertEquals(AdapterFingerprint.Kind.UNKNOWN, AdapterFingerprint.identify("OBDII Adapter", "?").kind);
    }

    @Test
    public void stnChipFromEitherAnswer() {
        assertEquals(AdapterFingerprint.Kind.STN,
                AdapterFingerprint.identify("ELM327 v1.4b", "OBDLink MX+").kind);
        assertEquals(AdapterFingerprint.Kind.STN,
                AdapterFingerprint.identify("STN1155 v4.2.0", null).kind);
        assertEquals(AdapterFingerprint.Kind.STN,
                AdapterFingerprint.identify("ELM327 v1.4b", "ScanTool.net LLC").kind);
        // „STN“ nur als eigenes Wort, nicht mitten in einem anderen
        assertEquals(AdapterFingerprint.Kind.UNKNOWN, AdapterFingerprint.identify("FASTNET", null).kind);
    }

    @Test
    public void echoAndPromptAreStripped() {
        AdapterFingerprint.Result r = AdapterFingerprint.identify("ATI\r\rELM327 v1.5\r\r>", "AT@1\r?\r>");
        assertEquals(AdapterFingerprint.Kind.CLONE_V15, r.kind);
        assertEquals("ELM327 v1.5", r.ati);
        assertEquals("?", r.at1);
        assertNull(AdapterFingerprint.answer("AT@1\r\r>", "AT@1"));
    }

    @Test
    public void noEmojiInLog() {
        for (String ati : new String[] {"ELM327 v1.5", "ELM327 v2.1", "OBDLink", "?"}) {
            String line = AdapterFingerprint.identify(ati, "?").logLine();
            for (int i = 0; i < line.length(); i++) {
                assertTrue("kein Emoji: " + line, Character.getType(line.charAt(i)) != Character.SURROGATE
                        && line.charAt(i) != '⚠' && line.charAt(i) != '✅');
            }
        }
    }

    // ------------------------------------------------------------ Ablauf gegen den Nachbau

    private static InspectionReader.Transport transport(Elm327Client c) {
        return new InspectionReader.Transport() {
            @Override
            public String send(String cmd, int timeoutMs) throws IOException {
                return c.sendCommand(cmd, timeoutMs).raw;
            }

            @Override
            public boolean resync() {
                return c.resync(500);
            }
        };
    }

    @Test
    public void readSendsOnlyAt1OverClient() throws Exception {
        try (ElmFake elm = new ElmFake()) {
            elm.answers = c -> "AT@1".equals(c) ? "OBDII to RS232 Interpreter" : "?";
            Elm327Client c = elm.connect();
            try {
                AdapterFingerprint.Result r = AdapterFingerprint.read("ELM327 v1.5\r\r", transport(c));
                assertEquals(AdapterFingerprint.Kind.CLONE_V15, r.kind);
                assertEquals("OBDII to RS232 Interpreter", r.at1);
                assertEquals(List.of("AT@1"), List.copyOf(elm.received));
            } finally {
                c.close();
            }
        }
    }

    @Test
    public void at1QuestionMarkStaysUnknownWithoutAti() throws Exception {
        try (ElmFake elm = new ElmFake()) {
            elm.answers = c -> "?";
            Elm327Client c = elm.connect();
            try {
                AdapterFingerprint.Result r = AdapterFingerprint.read(null, transport(c));
                assertEquals(AdapterFingerprint.Kind.UNKNOWN, r.kind);
            } finally {
                c.close();
            }
        }
    }

    @Test
    public void at1TimeoutWithLatePromptCountsAsNoAnswer() throws Exception {
        try (ElmFake elm = new ElmFake()) {
            // Prompt kommt erst nach der Wartezeit des Clients, Resync fängt ihn
            elm.answers = c -> "@delay=" + (AdapterFingerprint.TIMEOUT_MS + 200) + ";?";
            Elm327Client c = elm.connect();
            try {
                AdapterFingerprint.Result r = AdapterFingerprint.read("ELM327 v2.1", new InspectionReader.Transport() {
                    @Override
                    public String send(String cmd, int timeoutMs) throws IOException {
                        return c.sendCommand(cmd, timeoutMs).raw;
                    }

                    @Override
                    public boolean resync() {
                        return c.resync(2000);
                    }
                });
                assertEquals(AdapterFingerprint.Kind.ELM327_REPORTED, r.kind);
                assertNull(r.at1);
            } finally {
                c.close();
            }
        }
    }

    @Test
    public void at1TimeoutWithoutPromptFailsLikeOtherInit() throws Exception {
        try (ElmFake elm = new ElmFake()) {
            elm.answers = c -> null;   // stumm
            Elm327Client c = elm.connect();
            try {
                AdapterFingerprint.read("ELM327 v2.1", transport(c));
                fail("ohne Prompt muss die Initialisierung scheitern");
            } catch (java.net.SocketTimeoutException expected) {
                // read() selbst wirft; die Sitzung nutzt readAtConnect(), das daraus „keine Antwort“ macht
            } finally {
                c.close();
            }
        }
    }

    // ------------------------------------------------------------ Erstverbindung: AT@1 darf nie abbrechen

    /** Init-Ablauf wie ObdSession.connectAndStart (Auszug) bis zur ersten Pflichtabfrage nach der Kennung. */
    private static String connectLikeSession(Elm327Client c, InspectionReader.Transport t, List<String> log)
            throws IOException {
        c.sendCommand("ATE0", 1500);
        String atiRaw = c.sendCommand("ATI", 1800).raw;
        log.add(AdapterFingerprint.readAtConnect(atiRaw, t, log::add).logLine());
        return c.sendCommand("0100", 2500).raw;
    }

    @Test
    public void silentAt1DoesNotAbortConnect() throws Exception {
        try (ElmFake elm = new ElmFake()) {
            // Nachbau ignoriert AT@1 ganz (kein Prompt), alles andere normal
            elm.answers = c -> "AT@1".equals(c) ? null
                    : "ATI".equals(c) ? "ELM327 v1.5" : "0100".equals(c) ? "41 00 BE 3F A8 13" : "OK";
            Elm327Client c = elm.connect();
            try {
                List<String> log = new java.util.ArrayList<>();
                String p0 = connectLikeSession(c, transport(c), log);
                assertEquals("41 00 BE 3F A8 13", p0.trim());
                assertTrue(log.toString(), log.get(0).startsWith(AdapterFingerprint.NO_AT1_ANSWER));
                assertTrue(log.toString(), log.get(log.size() - 1).contains("v1.5"));
            } finally {
                c.close();
            }
        }
    }

    @Test
    public void veryLateAt1PromptIsCaughtBeforeNextInitCommand() throws Exception {
        try (ElmFake elm = new ElmFake()) {
            // Prompt kommt nach Wartezeit + erstem Resync (500 ms), aber im zweiten Resync-Fenster
            elm.answers = c -> "AT@1".equals(c) ? "@delay=" + (AdapterFingerprint.TIMEOUT_MS + 800) + ";?"
                    : "0100".equals(c) ? "41 00 BE 3F A8 13" : "OK";
            Elm327Client c = elm.connect();
            try {
                List<String> log = new java.util.ArrayList<>();
                String p0 = connectLikeSession(c, transport(c), log);
                // ohne erneuten Resync wäre der verspätete „?“ die Antwort auf 0100
                assertEquals("41 00 BE 3F A8 13", p0.trim());
                assertTrue(log.toString(), log.get(0).startsWith(AdapterFingerprint.NO_AT1_ANSWER));
            } finally {
                c.close();
            }
        }
    }
}
