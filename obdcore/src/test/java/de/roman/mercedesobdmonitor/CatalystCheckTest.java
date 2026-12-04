package de.roman.mercedesobdmonitor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class CatalystCheckTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final long T0 = 1_795_200_000_000L;
    private static final long HOUR = 3_600_000L;
    private static final String VIN = "WDD2040561A123456";

    private static Mode06Overview.Test test(int mid, int tid, int uasid, int value, int min, int max) {
        return Mode06Overview.evaluate(new Mode06.TestResult(mid, tid, uasid, value, min, max));
    }

    /** UASID 0x02 = 0,1 je Bit ohne Einheit; Grenzen 1,0 … 16,0 wie der Referenzbereich im Werkstatthandbuch. */
    private static List<Mode06Overview.Test> tests(Integer b1, Integer b2) {
        List<Mode06Overview.Test> out = new ArrayList<>();
        if (b1 != null) out.add(test(0x21, 0x84, 0x02, b1, 10, 160));
        if (b2 != null) out.add(test(0x22, 0x84, 0x02, b2, 10, 160));
        // Gemischadaption unter 81/82 darf nicht als Katalysator gelten
        out.add(test(0x81, 0x82, 0x05, 34446, 22951, 42625));
        return out;
    }

    @Test
    public void presentOnlyWithMid21Or22() {
        assertTrue(CatalystCheck.present(tests(95, null)));
        List<Mode06Overview.Test> mixtureOnly = List.of(test(0x81, 0x82, 0x05, 34446, 22951, 42625),
                test(0x82, 0x82, 0x05, 33580, 22951, 42625));
        assertFalse(CatalystCheck.present(mixtureOnly));
        assertFalse(CatalystCheck.from(mixtureOnly, T0, 88, VIN).any());
    }

    @Test
    public void readsBothBanksWithScalingAndReserve() {
        CatalystCheck.Reading r = CatalystCheck.from(tests(95, 15), T0, 88, VIN);
        assertEquals(9.5, r.bank1.value(), 1e-9);
        assertEquals(Integer.valueOf(86), r.bank1.reservePercent());   // min(85, 65) / 75
        assertEquals(Mode06Overview.Status.OK, r.bank1.test.status);
        assertEquals(Mode06Overview.Status.CLOSE, r.bank2.test.status);   // 5 / 75 = 6 %
        CatalystCheck c = new CatalystCheck();
        c.add(r);
        String s = c.report(r, BERLIN);
        assertTrue(s, s.startsWith("KATALYSATOR JE BANK – SAUERSTOFFSPEICHER (Steuergerät, MID 21/22, TID 84)"));
        assertTrue(s, s.contains("Bank 1 (rechts, Zyl. 1–3): 9,5 (Grenzen 1,0 … 16,0) · in Ordnung, Reserve 86 %"));
        assertTrue(s, s.contains("Bank 2 (links, Zyl. 4–6): 1,5 (Grenzen 1,0 … 16,0) · knapp, Reserve 6 %"));
        assertTrue(s, s.contains("UASID 0x02 (ohne Einheit)"));
        assertTrue(s, s.contains("erst ab zwei Lesungen"));
        assertFalse("kein erfundener Wirkungsgrad", s.contains("Wirkungsgrad"));
    }

    @Test
    public void belowLimitNamesCode() {
        CatalystCheck.Reading r = CatalystCheck.from(tests(5, 95), T0, 88, VIN);
        assertEquals(Mode06Overview.Status.FAIL, r.bank1.test.status);
        String s = new CatalystCheck().report(r, BERLIN);
        assertTrue(s, s.contains("außerhalb der Grenze des Steuergeräts – P0420 (Bank 1) bzw. P0430 (Bank 2) möglich"));
    }

    @Test
    public void notRunCountsAsMissing() {
        List<Mode06Overview.Test> t = List.of(test(0x21, 0x84, 0x02, 0, 0, 0), test(0x22, 0x84, 0x02, 0, 0, 0));
        assertTrue(CatalystCheck.present(t));
        CatalystCheck.Reading r = CatalystCheck.from(t, T0, 40, VIN);
        assertFalse(r.any());
        String s = new CatalystCheck().report(r, BERLIN);
        assertTrue(s, s.contains("nicht geliefert – Test im aktuellen Fahrzyklus noch nicht gelaufen"));
    }

    @Test
    public void unknownUasidShowsRawButStillEvaluates() {
        List<Mode06Overview.Test> t = List.of(test(0x21, 0x84, 0x50, 95, 10, 160));
        CatalystCheck.Reading r = CatalystCheck.from(t, T0, 88, VIN);
        assertTrue(Double.isNaN(r.bank1.value()));
        assertEquals(Integer.valueOf(86), r.bank1.reservePercent());
        String s = new CatalystCheck().report(r, BERLIN);
        assertTrue(s, s.contains("95 (roh)"));
        assertTrue(s, s.contains("UASID 0x50 (unbekannt, Rohwerte)"));
        assertTrue(s, s.contains("Bank 2 (links, Zyl. 4–6): – (nicht geliefert"));
    }

    @Test
    public void trendPerVehicle() {
        CatalystCheck c = new CatalystCheck();
        c.add(CatalystCheck.from(tests(95, 95), T0, 88, VIN));
        c.add(CatalystCheck.from(tests(70, 94), T0 + 24 * HOUR, 90, VIN));
        CatalystCheck.Reading now = CatalystCheck.from(tests(40, 93), T0 + 48 * HOUR, 89, VIN);
        c.add(now);
        assertEquals(3, c.readings().size());
        // B1: 86 % → 40 %; B2: 86 % → 89 %
        assertEquals("Reserve nimmt ab (86 % → 40 % über 3 Lesungen)", c.trend(1, now));
        assertTrue(c.trend(2, now), c.trend(2, now).startsWith("Reserve stabil"));
        // anderes Fahrzeug: eigener Verlauf
        CatalystCheck.Reading other = CatalystCheck.from(tests(95, 95), T0 + 72 * HOUR, 88, "WDD0000000000000X");
        c.add(other);
        assertNull(c.trend(1, other));
        String s = c.report(now, BERLIN);
        assertTrue(s, s.contains("Verlauf Bank 1: Reserve nimmt ab"));
        assertTrue(s, s.contains("Lesungen (neueste zuerst):"));
    }

    @Test
    public void sameSessionReplacesAndEqualValuesAreSkipped() {
        CatalystCheck c = new CatalystCheck();
        c.add(CatalystCheck.from(tests(95, 95), T0, 88, VIN));
        c.add(CatalystCheck.from(tests(95, 95), T0 + 10 * HOUR, 88, VIN));   // gleiche Werte
        assertEquals(1, c.readings().size());
        c.add(CatalystCheck.from(tests(90, 95), T0 + HOUR / 2, 88, VIN));    // innerhalb einer Stunde
        assertEquals(1, c.readings().size());
        assertEquals(Integer.valueOf(93), c.readings().get(0).bank1.reservePercent());   // min(80, 70) / 75
        for (int i = 1; i <= CatalystCheck.MAX_READINGS + 5; i++) {
            c.add(CatalystCheck.from(tests(90 - (i % 2), 95), T0 + i * 2 * HOUR, 88, VIN));
        }
        assertEquals(CatalystCheck.MAX_READINGS, c.readings().size());
    }

    @Test
    public void serializeRoundTrip() {
        CatalystCheck c = new CatalystCheck();
        c.add(CatalystCheck.from(tests(95, null), T0, 88, VIN));
        c.add(CatalystCheck.from(tests(70, 15), T0 + 5 * HOUR, Double.NaN, ""));
        String text = c.serialize();
        assertEquals(T0 + ";88.0;02;005F;000A;00A0;;;;;" + VIN + "\n"
                + (T0 + 5 * HOUR) + ";;02;0046;000A;00A0;02;000F;000A;00A0;\n", text);
        CatalystCheck back = CatalystCheck.parse(text);
        assertEquals(2, back.readings().size());
        CatalystCheck.Reading r = back.readings().get(1);
        assertTrue(Double.isNaN(r.coolantC));
        assertEquals(Mode06Overview.Status.CLOSE, r.bank2.test.status);
        assertNull(back.readings().get(0).bank2);
        assertEquals(text, back.serialize());
    }

    @Test
    public void parseIgnoresBrokenLines() {
        assertEquals(0, CatalystCheck.parse(null).readings().size());
        CatalystCheck c = CatalystCheck.parse("kaputt\n1;2;3\n" + T0 + ";88.0;ZZ;005F;000A;00A0;;;;;x\n"
                + T0 + ";88.0;;;;;;;;;x\n" + T0 + ";88.0;02;005F;000A;00A0;;;;;x\n");
        assertEquals(1, c.readings().size());
    }
}
