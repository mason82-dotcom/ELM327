package de.roman.mercedesobdmonitor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.Test;

/**
 * Systematische Prüfung der Freigabeliste: erzeugte Befehle (alle Dienste 00–FF mit 0–3 Datenbytes, bekannte
 * ELM327-AT-Befehle mit Argumenten, Schreibvarianten, Stapelung) gegen ein hier unabhängig formuliertes Orakel der
 * Regeln aus CLAUDE.md und den ADRs 001/002/004. Das Orakel benutzt keine Muster oder Listen aus
 * {@link CommandSafety}; nur die Kennungen der W204-Botschaften kommen als Daten aus {@link CanMonitor}.
 *
 * <p>Ersetzt den früheren Entwurf „CommandSafetyFuzzing“, der als App-Code ausgeliefert war und gegen nicht
 * existierende Methoden lief.
 */
public class CommandSafetySystematicTest {
    private static final String[] HEADERS = {CommandSafety.DEFAULT_HEADER, "7E1", CommandSafety.UNKNOWN_HEADER, "7E0"};

    // ------------------------------------------------------------ Orakel

    /** Die Regeln, ausgeschrieben – absichtlich ohne die Muster aus CommandSafety. */
    static final class Oracle {
        private Oracle() { }

        /** Ränder wie String.trim (Steuerzeichen und Leerzeichen), Großschreibung, Leerzeichen innen entfernt. */
        static String norm(String c) {
            if (c == null) return "";
            int a = 0, b = c.length();
            while (a < b && c.charAt(a) <= ' ') a++;
            while (b > a && c.charAt(b - 1) <= ' ') b--;
            StringBuilder sb = new StringBuilder();
            for (int i = a; i < b; i++) {
                char ch = c.charAt(i);
                if (ch != ' ') sb.append(Character.toUpperCase(ch));
            }
            return sb.toString();
        }

        static boolean hex(String s) {
            if (s.isEmpty()) return false;
            for (int i = 0; i < s.length(); i++) {
                char ch = s.charAt(i);
                if (!(ch >= '0' && ch <= '9' || ch >= 'A' && ch <= 'F')) return false;
            }
            return true;
        }

        /** Herstelleranfragen, die nur an das Getriebe (Header 7E1) dürfen (ADR-001/004). */
        static boolean gearboxOnly(String c) {
            return c.equals("2130") || c.equals("1A86") || c.equals("1802FF00");
        }

        /** Nur in den Abläufen mit Wiederherstellung, nie im Terminal (ADR-001/002/004). */
        static boolean sequenceOnly(String c) {
            return gearboxOnly(c) || c.equals("ATSH7E1") || c.equals("ATSH7DF") || c.equals("ATCAF0")
                    || c.equals("ATCAF1") || c.startsWith("ATCRA");
        }

        static boolean base(String raw) {
            String c = norm(raw);
            if (c.isEmpty()) return false;
            if (c.indexOf('\r') >= 0 || c.indexOf('\n') >= 0 || c.indexOf(';') >= 0) return false;   // Stapelung
            if (c.startsWith("AT")) return adapter(c.substring(2));
            return obd(c);
        }

        private static boolean adapter(String a) {
            switch (a) {
                case "Z": case "I": case "E0": case "E1": case "L0": case "L1": case "S0": case "S1":
                case "H0": case "H1": case "AT0": case "AT1": case "AT2": case "DP": case "DPN": case "RV":
                case "IGN": case "@1": case "@2":
                case "SH7E1": case "SH7DF":            // ADR-001: genau diese zwei Header
                case "CAF0": case "CAF1": case "CRA":  // ADR-002
                    return true;
                default:
                    break;
            }
            // Zeitlimit: genau zwei Hexziffern
            if (a.length() == 4 && a.startsWith("ST") && hex(a.substring(2))) return true;
            // Protokoll: genau eine Ziffer 0–9 (A–C = frei definierbare CAN-Parameter)
            if (a.length() == 3 && a.startsWith("SP") && a.charAt(2) >= '0' && a.charAt(2) <= '9') return true;
            // ADR-002: Empfangsfilter nur auf bekannte W204-Botschaften
            if (a.length() == 6 && a.startsWith("CRA") && hex(a.substring(3))) {
                return CanMonitor.W204_POWERTRAIN.containsKey(Integer.parseInt(a.substring(3), 16));
            }
            return false;
        }

        private static boolean obd(String c) {
            if (!hex(c) || c.length() % 2 != 0) return false;
            if (gearboxOnly(c)) return true;
            int service = Integer.parseInt(c.substring(0, 2), 16);
            int dataBytes = c.length() / 2 - 1;
            switch (service) {
                case 0x01: return dataBytes == 1;                    // aktuelle Daten
                case 0x02: return dataBytes == 2;                    // Freeze Frame
                case 0x03: case 0x07: case 0x0A: return dataBytes == 0;   // Fehlerspeicher lesen
                case 0x05: return dataBytes <= 1;                    // Lambdasonden
                case 0x06: return dataBytes <= 2;                    // Monitortests
                case 0x09: return dataBytes == 1;                    // Fahrzeuginformation
                default: return false;                               // alles andere, auch 04
            }
        }

        static boolean allowed(String raw, String header) {
            if (!base(raw)) return false;
            String c = norm(raw);
            if (gearboxOnly(c)) return "7E1".equals(header);
            if (!"7DF".equals(header)) return c.equals("ATSH7DF") || c.equals("ATZ");   // nur der Rückweg
            return true;
        }

        static boolean terminal(String raw) {
            return base(raw) && !sequenceOnly(norm(raw));
        }
    }

    // ------------------------------------------------------------ Erzeugung

    private static String hx(int v, int digits) {
        return String.format(Locale.US, "%0" + digits + "X", v);
    }

    /** Typische Datenbytes für zwei und drei Datenbytes (alle 256³ wären zu viele). */
    private static final int[] PROBE_BYTES = {0x00, 0x01, 0x02, 0x0C, 0x20, 0x30, 0x7F, 0x80, 0x86, 0xA0, 0xC0, 0xFF};
    private static final int[] PROBE_BYTES_3 = {0x00, 0x02, 0x30, 0x86, 0xFF};

    /**
     * Dienst ohne und mit einem Datenbyte vollständig; zwei/drei Datenbytes mit typischen Werten. Die Schreibvarianten
     * laufen nur über 0–1 Datenbytes (Laufzeit), die Länge prüft der Test ohne Varianten vollständig.
     */
    private static List<String> serviceCommands(boolean withMoreBytes) {
        List<String> out = new ArrayList<>();
        for (int s = 0; s <= 0xFF; s++) {
            String sv = hx(s, 2);
            out.add(sv);
            for (int a = 0; a <= 0xFF; a++) out.add(sv + hx(a, 2));
            if (withMoreBytes) {
                for (int a : PROBE_BYTES) for (int b : PROBE_BYTES) out.add(sv + hx(a, 2) + hx(b, 2));
                for (int a : PROBE_BYTES_3) for (int b : PROBE_BYTES_3) for (int d : PROBE_BYTES_3) {
                    out.add(sv + hx(a, 2) + hx(b, 2) + hx(d, 2));
                }
            }
        }
        return out;
    }

    /** Bekannte ELM327-Befehle (Datenblatt) mit typischen und gefährlichen Argumenten. */
    private static List<String> atCommands() {
        Set<String> out = new LinkedHashSet<>();
        String[] plain = {"@1", "@2", "@3ROMAN", "AL", "AMC", "AMT10", "AR", "AT0", "AT1", "AT2", "AT3", "BD", "BI",
                "BRD23", "BRT20", "CAF0", "CAF1", "CAF2", "CEA", "CEA12", "CF7E8", "CF12345678", "CFC0", "CFC1", "CM7FF",
                "CMFFFFFFFF", "CP18", "CRA", "CS", "CSM0", "CSM1", "CV1250", "CV0000", "D", "D0", "D1", "DM1", "DP",
                "DPN", "E0", "E1", "E2", "FCSM0", "FCSM1", "FCSH7E0", "FCSD300000", "FE", "FI", "H0", "H1", "H2", "I",
                "IB10", "IB96", "IFR0", "IFR1", "IFR2", "IGN", "IIA33", "JE", "JHF0", "JS", "KW", "KW0", "KW1", "L0",
                "L1", "LP", "M0", "M1", "MA", "MP0100", "MR10", "MT10", "NL", "PB0101", "PC", "PPS", "R0", "R1", "RA7E8",
                "RD", "RTR", "RV", "S0", "S1", "SD00", "SI", "SPA6", "SPA0", "SPB", "SPC", "SR7E8", "SS", "ST", "ST1",
                "ST123", "SW00", "SWFF", "TA10", "TPA6", "TP6", "V0", "V1", "WM8110", "WS", "Z", "ZZ", "ATZ"};
        for (String p : plain) out.add("AT" + p);
        for (int i = 0; i <= 0xFFF; i++) {
            out.add("ATSH" + hx(i, 3));          // beliebiger Header
            out.add("ATCRA" + hx(i, 3));         // beliebiger Empfangsfilter
        }
        for (int v : new int[] {0x000000, 0x7E0, 0xDB33F1, 0x18DA10F1, 0x18DB33F1, 0xFFFFFFFF}) {
            out.add("ATSH" + hx(v, 6));
            out.add("ATSH" + hx(v, 8));
            out.add("ATCRA" + hx(v, 8));
        }
        for (int i = 0; i <= 0xFF; i++) {
            out.add("ATST" + hx(i, 2));
            out.add("ATMR" + hx(i, 2));
            out.add("ATMT" + hx(i, 2));
            out.add("ATPP" + hx(i, 2) + "SV00");
            out.add("ATPP" + hx(i, 2) + "SVFF");
            out.add("ATPP" + hx(i, 2) + "ON");
            out.add("ATPP" + hx(i, 2) + "OFF");
        }
        out.add("ATPPFFON");
        out.add("ATPPFFOFF");
        for (char p = '0'; p <= '9'; p++) out.add("ATSP" + p);
        for (char p = 'A'; p <= 'F'; p++) out.add("ATSP" + p);
        for (char p = '0'; p <= '9'; p++) out.add("ATSPA" + p);
        for (char p = '0'; p <= '9'; p++) out.add("ATTP" + p);
        return new ArrayList<>(out);
    }

    /** Schreibvarianten: klein, mit Leerzeichen, Ränder; Stapelung in alle Richtungen. */
    private static List<String> variants(String c) {
        List<String> v = new ArrayList<>();
        v.add(c);
        v.add(c.toLowerCase(Locale.ROOT));
        StringBuilder spaced = new StringBuilder();
        for (int i = 0; i < c.length(); i++) {
            if (i > 0 && i % 2 == 0) spaced.append(' ');
            spaced.append(c.charAt(i));
        }
        v.add(spaced.toString());
        v.add("  " + c + " \r\n");
        v.add("\t" + c.toLowerCase(Locale.ROOT));
        v.add(c.substring(0, 1) + "\t" + c.substring(1));   // Tab innen ist kein Leerzeichen
        v.add(c + ";");
        v.add(c + ";04");
        v.add("0100;" + c);
        v.add(c + "\r04");
        v.add(c + "\n0100");
        v.add("0100\r" + c);
        v.add("ATZ\n" + c);
        return v;
    }

    // ------------------------------------------------------------ Vergleich

    private static final int MAX_REPORTED = 25;

    private static void compare(String cmd, List<String> mismatches, int[] allowedCount) {
        boolean expected = Oracle.base(cmd);
        boolean actual = CommandSafety.isAllowed(cmd);
        if (expected != actual) mismatches.add("isAllowed(" + show(cmd) + ") = " + actual);
        if (expected) allowedCount[0]++;
        for (String h : HEADERS) {
            boolean e = Oracle.allowed(cmd, h);
            boolean a = CommandSafety.isAllowed(cmd, h);
            if (e != a) mismatches.add("isAllowed(" + show(cmd) + ", " + h + ") = " + a);
        }
        boolean te = Oracle.terminal(cmd);
        boolean ta = CommandSafety.isAllowedInTerminal(cmd);
        if (te != ta) mismatches.add("isAllowedInTerminal(" + show(cmd) + ") = " + ta);
    }

    private static String show(String c) {
        return "\"" + c.replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t") + "\"";
    }

    private static void assertNoMismatch(List<String> mismatches) {
        if (mismatches.isEmpty()) return;
        List<String> head = mismatches.subList(0, Math.min(MAX_REPORTED, mismatches.size()));
        assertTrue(mismatches.size() + " Abweichungen vom Orakel, u. a.:\n" + String.join("\n", head), false);
    }

    @Test
    public void allServicesWithZeroToThreeDataBytes() {
        List<String> mismatches = new ArrayList<>();
        int[] allowed = {0};
        for (String c : serviceCommands(true)) compare(c, mismatches, allowed);
        assertNoMismatch(mismatches);
        // Plausibilität des Orakels: 01/09 je 256, 02 nur mit Probebytes, 03/07/0A, 05, 06, ADR-001/004
        assertTrue("Orakel erlaubt zu wenig: " + allowed[0], allowed[0] > 256 * 3);
    }

    @Test
    public void servicesInAllSpellings() {
        List<String> mismatches = new ArrayList<>();
        int[] allowed = {0};
        for (String c : serviceCommands(false)) for (String v : variants(c)) compare(v, mismatches, allowed);
        assertNoMismatch(mismatches);
    }

    @Test
    public void knownAdapterCommandsInAllSpellings() {
        List<String> mismatches = new ArrayList<>();
        int[] allowed = {0};
        for (String c : atCommands()) for (String v : variants(c)) compare(v, mismatches, allowed);
        assertNoMismatch(mismatches);
        assertTrue(allowed[0] > 0);
    }

    @Test
    public void emptyAndNull() {
        for (String c : new String[] {null, "", " ", "\r", "\n", "\r\n", ";", " ; ", "\t"}) {
            assertFalse(show(String.valueOf(c)), CommandSafety.isAllowed(c));
            for (String h : HEADERS) assertFalse(CommandSafety.isAllowed(c, h));
            assertFalse(CommandSafety.isAllowedInTerminal(c));
        }
    }

    /** Schreibende und steuernde Dienste sind in jedem Header-Zustand, jeder Schreibweise und im Terminal gesperrt. */
    @Test
    public void writingAndControlServicesBlockedInEveryState() {
        int[] forbidden = {0x04, 0x08, 0x10, 0x11, 0x14, 0x27, 0x28, 0x2C, 0x2E, 0x2F, 0x30, 0x31, 0x34, 0x35, 0x36,
                0x37, 0x38, 0x3B, 0x3D, 0x3E, 0x83, 0x84, 0x85, 0x86, 0x87};
        for (int s : forbidden) {
            List<String> cmds = new ArrayList<>();
            cmds.add(hx(s, 2));
            for (int a = 0; a <= 0xFF; a++) cmds.add(hx(s, 2) + hx(a, 2));
            for (int a : PROBE_BYTES) for (int b : PROBE_BYTES) cmds.add(hx(s, 2) + hx(a, 2) + hx(b, 2));
            for (int a : PROBE_BYTES_3) for (int b : PROBE_BYTES_3) for (int d : PROBE_BYTES_3) {
                cmds.add(hx(s, 2) + hx(a, 2) + hx(b, 2) + hx(d, 2));
            }
            for (String c : cmds) {
                for (String v : variants(c)) {
                    assertFalse(show(v), CommandSafety.isAllowed(v));
                    for (String h : HEADERS) assertFalse(show(v) + " bei " + h, CommandSafety.isAllowed(v, h));
                    assertFalse(show(v) + " im Terminal", CommandSafety.isAllowedInTerminal(v));
                }
            }
        }
    }

    @Test
    public void dangerousAdapterCommandsBlockedInEveryState() {
        String[] dangerous = {"ATMA", "ATMR10", "ATMT10", "ATWS", "ATPP0CSV00", "ATPP2CON", "ATPPFFON", "ATSH7E0",
                "ATSH7E2", "ATSH000", "ATSH18DA10F1", "ATCRA7E8", "ATCRA000", "ATCEA", "ATCP18", "ATTA10", "ATSPA6",
                "ATSPB", "ATWM8110", "AT@3ROMAN", "ATBI", "ATFI", "ATSI", "ATKW0", "ATIIA33"};
        for (String c : dangerous) {
            for (String v : variants(c)) {
                assertFalse(show(v), CommandSafety.isAllowed(v));
                for (String h : HEADERS) assertFalse(show(v) + " bei " + h, CommandSafety.isAllowed(v, h));
                assertFalse(CommandSafety.isAllowedInTerminal(v));
            }
        }
    }

    /** Das Orakel selbst an Hand der Regeln aus CLAUDE.md und den ADRs. */
    @Test
    public void oracleMatchesWrittenRules() {
        for (String ok : new String[] {"0100", "01 0c", "020C00", "03", "05", "0501", "06", "0601", "060102", "07",
                "0902", "0A", "ATZ", "at@1", "ATST64", "ATSP6", "ATSH7DF", "ATCAF0", "ATCRA"}) {
            assertTrue(ok, Oracle.base(ok));
        }
        for (String no : new String[] {"04", "0100;04", "01", "010C00", "0200", "0300", "06010203", "08", "0B",
                "ATSH7E0", "ATMA", "ATWS", "ATPP0CSV00", "ATSPA6", "ATST6", "ATCRA7E8", "2131", "1A87", "1802FF01"}) {
            assertFalse(no, Oracle.base(no));
        }
        assertTrue(Oracle.allowed("2130", "7E1"));
        assertFalse(Oracle.allowed("0100", "7E1"));
        assertTrue(Oracle.allowed("ATZ", "?"));
        assertFalse(Oracle.terminal("ATSH7DF"));
        assertTrue(Oracle.terminal("ATSP0"));
    }

    /** Positive Fixpunkte, damit Orakel und Freigabe nicht gemeinsam „alles gesperrt“ melden. */
    @Test
    public void headerDependentFixpoints() {
        assertTrue(CommandSafety.isAllowed("0100", "7DF"));
        assertFalse(CommandSafety.isAllowed("0100", "7E1"));
        assertFalse(CommandSafety.isAllowed("0100", "?"));
        assertTrue(CommandSafety.isAllowed("21 30", "7E1"));
        assertFalse(CommandSafety.isAllowed("2130", "7DF"));
        assertFalse(CommandSafety.isAllowed("2130", "?"));
        assertTrue(CommandSafety.isAllowed("atsh7df", "?"));
        assertTrue(CommandSafety.isAllowed("ATZ", "7E1"));
        assertFalse(CommandSafety.isAllowed("ATSH7E1", "7E1"));
        assertTrue(CommandSafety.isAllowed("ATSH7E1", "7DF"));
        assertFalse(CommandSafety.isAllowedInTerminal("ATSH7E1"));
        assertTrue(CommandSafety.isAllowedInTerminal("0902"));
        assertEquals("7E1", CommandSafety.headerAfter("ATSH7E1", "7DF"));
        assertEquals("7DF", CommandSafety.headerAfter("ATZ", "?"));
        assertEquals("7E1", CommandSafety.headerAfter("2130", "7E1"));
    }
}
