package de.roman.mercedesobdmonitor;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Katalysator je Bank aus Mode 06 des ME9.7 (Android-frei, testbar): OBDMID 21/22 = Katalysator Bank 1/2, TID 84 =
 * Sauerstoffspeicher. Die Mode-06-Tabelle des Werkstatthandbuchs nennt dafür „Ref. 1–16 mg O₂“ (Beispielwerte); die
 * gültigen Grenzen liefert das Steuergerät mit dem Test. Bank 1 = rechte Zylinderbank (Zyl. 1–3), Bank 2 = links.
 *
 * <p>Gezeigt wird der gemessene Wert mit der Skalierung seiner UASID ({@link Mode06Overview#scaled}) und der Abstand
 * zur Grenze des Steuergeräts – bewusst kein „Wirkungsgrad“ in Prozent, den das Steuergerät nicht meldet. Die
 * Bewertung (außerhalb/knapp/in Ordnung, Reserve) stammt aus {@link Mode06Overview#evaluate} auf Rohwerten und hängt
 * deshalb nicht davon ab, ob die UASID-Skalierung bekannt ist.
 *
 * <p>Nicht verwechseln mit MID 81/82: das ist die Gemischadaption ({@link MixtureAdaptation}).
 */
public final class CatalystCheck {
    public static final int MID_BANK1 = 0x21;
    public static final int MID_BANK2 = 0x22;
    /** ME9.7: Sauerstoffspeicher (Werkstatthandbuch, Mode-06-Tabelle). */
    public static final int TID_OXYGEN_STORAGE = 0x84;
    /** Gespeicherte Lesungen (die ältesten fallen heraus). */
    public static final int MAX_READINGS = 40;
    /** Lesungen innerhalb dieser Zeit ersetzen die vorige (wie bei der Gemischadaption). */
    static final long SAME_SESSION_MS = 3_600_000L;
    /**
     * Änderung der Reserve zur Grenze (Prozentpunkte, erste gegen letzte Lesung), ab der der Verlauf als fallend oder
     * steigend gilt. Die Speichermessung streut mit Abgastemperatur und Fahrprofil; kleinere Änderungen sind
     * Messstreuung, keine Tendenz. Heuristik, kein Herstellerwert.
     */
    static final int TREND_POINTS = 15;

    /** Testergebnis einer Bank; Rohwerte wie vom Steuergerät (16 bit), damit Bewertung und Skalierung erhalten bleiben. */
    public static final class Bank {
        public final int uasid;
        public final int rawValue;
        public final int rawMin;
        public final int rawMax;
        /** Bewertung aus den Rohwerten (nicht gespeichert, beim Laden neu berechnet). */
        public final Mode06Overview.Test test;

        Bank(int mid, int uasid, int rawValue, int rawMin, int rawMax) {
            this.uasid = uasid;
            this.rawValue = rawValue & 0xFFFF;
            this.rawMin = rawMin & 0xFFFF;
            this.rawMax = rawMax & 0xFFFF;
            this.test = Mode06Overview.evaluate(new Mode06.TestResult(mid, TID_OXYGEN_STORAGE, uasid, this.rawValue,
                    this.rawMin, this.rawMax));
        }

        /** Skalierter Wert, NaN bei unbekannter UASID. */
        public double value() {
            Double v = Mode06Overview.scaled(test.value, uasid);
            return v == null ? Double.NaN : v;
        }

        /** Reserve zur Grenze in Prozent (0 = an/außerhalb der Grenze), null ohne Grenze. */
        public Integer reservePercent() {
            return test.reservePercent;
        }
    }

    /** Eine Lesung; {@code bank1}/{@code bank2} null = nicht geliefert oder noch nicht gelaufen. */
    public static final class Reading {
        public final long timeMs;
        public final double coolantC;
        public final Bank bank1;
        public final Bank bank2;
        /** Fahrgestellnummer aus 09 02; "" = unbekannt. */
        public final String vin;

        public Reading(long timeMs, double coolantC, Bank bank1, Bank bank2, String vin) {
            this.timeMs = timeMs;
            this.coolantC = coolantC;
            this.bank1 = bank1;
            this.bank2 = bank2;
            this.vin = vin == null ? "" : vin;
        }

        public boolean any() {
            return bank1 != null || bank2 != null;
        }

        Bank bank(int n) {
            return n == 1 ? bank1 : bank2;
        }

        boolean sameVehicle(Reading o) {
            return vin.isEmpty() || o.vin.isEmpty() || vin.equals(o.vin);
        }

        boolean sameValues(Reading o) {
            return same(bank1, o.bank1) && same(bank2, o.bank2);
        }

        private static boolean same(Bank a, Bank b) {
            if (a == null || b == null) return a == b;
            return a.uasid == b.uasid && a.rawValue == b.rawValue && a.rawMin == b.rawMin && a.rawMax == b.rawMax;
        }
    }

    private final List<Reading> readings = new ArrayList<>();

    /** Ob dieser Mode-06-Lauf überhaupt Tests unter MID 21/22 enthält. */
    public static boolean present(List<Mode06Overview.Test> tests) {
        for (Mode06Overview.Test t : tests) if (t.mid == MID_BANK1 || t.mid == MID_BANK2) return true;
        return false;
    }

    /** Werte aus einem Mode-06-Lauf; ein Test, der noch nicht gelaufen ist, zählt als fehlend. */
    public static Reading from(List<Mode06Overview.Test> tests, long timeMs, double coolantC, String vin) {
        return new Reading(timeMs, coolantC, bank(tests, MID_BANK1), bank(tests, MID_BANK2), vin);
    }

    private static Bank bank(List<Mode06Overview.Test> tests, int mid) {
        for (Mode06Overview.Test t : tests) {
            if (t.mid != mid || t.tid != TID_OXYGEN_STORAGE || t.status == Mode06Overview.Status.NOT_RUN) continue;
            return new Bank(mid, t.uasid, t.value, t.min, t.max);
        }
        return null;
    }

    /**
     * Lesung aufnehmen (nur wenn sie etwas enthält). Gleiche Werte wie die letzte Lesung desselben Fahrzeugs werden
     * nicht doppelt gespeichert; innerhalb einer Stunde ersetzt die neue Lesung die letzte.
     */
    public void add(Reading r) {
        if (r == null || !r.any()) return;
        Reading last = readings.isEmpty() ? null : readings.get(readings.size() - 1);
        if (last != null && last.sameVehicle(r) && r.timeMs >= last.timeMs) {
            if (last.sameValues(r)) return;
            if (r.timeMs - last.timeMs < SAME_SESSION_MS) readings.remove(readings.size() - 1);
        }
        readings.add(r);
        readings.sort((a, b) -> Long.compare(a.timeMs, b.timeMs));
        while (readings.size() > MAX_READINGS) readings.remove(0);
    }

    public List<Reading> readings() {
        return Collections.unmodifiableList(readings);
    }

    /** Tendenz der Reserve einer Bank über die Lesungen desselben Fahrzeugs; null ohne zwei vergleichbare Lesungen. */
    public String trend(int bank, Reading now) {
        List<Integer> reserves = new ArrayList<>();
        for (Reading r : readings) {
            Bank b = r.bank(bank);
            if (b != null && b.reservePercent() != null && (now == null || r.sameVehicle(now))) {
                reserves.add(b.reservePercent());
            }
        }
        if (reserves.size() < 2) return null;
        int first = reserves.get(0), last = reserves.get(reserves.size() - 1);
        int change = last - first;
        String word = change <= -TREND_POINTS ? "Reserve nimmt ab" : change >= TREND_POINTS ? "Reserve nimmt zu"
                : "Reserve stabil";
        return String.format(Locale.GERMANY, "%s (%d %% → %d %% über %d Lesungen)", word, first, last, reserves.size());
    }

    // ------------------------------------------------------------------ Bericht

    /** Abschnitt für den Monitortest-Bericht: aktuelle Lesung, Verlauf, Einordnung. */
    public String report(Reading now, ZoneId zone) {
        StringBuilder sb = new StringBuilder("KATALYSATOR JE BANK – SAUERSTOFFSPEICHER (Steuergerät, MID 21/22, TID 84)\n");
        if (now == null || !now.any()) {
            return sb.append("  nicht geliefert – Test im aktuellen Fahrzyklus noch nicht gelaufen (der Katalysatortest "
                    + "braucht einen betriebswarmen Motor und eine längere gleichmäßige Fahrt) oder anderes Steuergerät")
                    .toString();
        }
        sb.append(bankLine("Bank 1 (rechts, Zyl. 1–3)", now.bank1));
        sb.append(bankLine("Bank 2 (links, Zyl. 4–6)", now.bank2));
        Bank any = now.bank1 != null ? now.bank1 : now.bank2;
        String unit = Mode06Overview.unit(any.uasid);
        sb.append(String.format(Locale.US, "  Skalierung nach UASID 0x%02X", any.uasid))
                .append(unit == null ? " (unbekannt, Rohwerte)" : unit.isEmpty() ? " (ohne Einheit)" : " (" + unit + ")")
                .append("; das Werkstatthandbuch nennt für diesen Test mg O₂ (Ref. 1–16). Bewertet wird gegen die "
                        + "Grenze des Steuergeräts, unabhängig von der Skalierung.\n");
        boolean anyHistory = false;
        for (int bank = 1; bank <= 2; bank++) {
            String t = trend(bank, now);
            if (t == null) continue;
            anyHistory = true;
            sb.append("  Verlauf Bank ").append(bank).append(": ").append(t).append('\n');
        }
        if (anyHistory) {
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd.MM. HH:mm", Locale.GERMANY).withZone(zone);
            sb.append("  Lesungen (neueste zuerst):\n");
            int n = 0;
            for (int i = readings.size() - 1; i >= 0 && n < 5; i--) {
                Reading r = readings.get(i);
                if (!r.sameVehicle(now) || !r.any()) continue;
                n++;
                sb.append("  ").append(fmt.format(Instant.ofEpochMilli(r.timeMs)))
                        .append(" · B1 ").append(shortText(r.bank1)).append(" · B2 ").append(shortText(r.bank2))
                        .append(Double.isNaN(r.coolantC) ? "" : String.format(Locale.GERMANY, " · %.0f °C", r.coolantC))
                        .append('\n');
            }
        } else {
            sb.append("  Verlauf: erst ab zwei Lesungen – Monitortests nach jeder längeren warmen Fahrt lesen\n");
        }
        return sb.toString().trim();
    }

    private static String bankLine(String name, Bank b) {
        StringBuilder sb = new StringBuilder("  ").append(name).append(": ");
        if (b == null) return sb.append("– (nicht geliefert oder noch nicht gelaufen)\n").toString();
        Mode06Overview.Test t = b.test;
        sb.append(Mode06Overview.format(t.value, b.uasid));
        if (t.hasMin && t.hasMax) {
            sb.append(" (Grenzen ").append(Mode06Overview.format(t.min, b.uasid)).append(" … ")
                    .append(Mode06Overview.format(t.max, b.uasid)).append(')');
        } else if (t.hasMin) {
            sb.append(" (Grenze ≥ ").append(Mode06Overview.format(t.min, b.uasid)).append(')');
        } else if (t.hasMax) {
            sb.append(" (Grenze ≤ ").append(Mode06Overview.format(t.max, b.uasid)).append(')');
        }
        switch (t.status) {
            case FAIL:
                sb.append(" · außerhalb der Grenze des Steuergeräts – P0420 (Bank 1) bzw. P0430 (Bank 2) möglich");
                break;
            case CLOSE:
                sb.append(" · knapp, Reserve ").append(t.reservePercent).append(" %");
                break;
            case OK:
                sb.append(t.reservePercent == null ? " · in Ordnung" : " · in Ordnung, Reserve " + t.reservePercent + " %");
                break;
            default:
                sb.append(" · ohne Grenzwert, nur für den Verlauf");
                break;
        }
        return sb.append('\n').toString();
    }

    private static String shortText(Bank b) {
        if (b == null) return "–";
        String v = Mode06Overview.format(b.test.value, b.uasid);
        return b.reservePercent() == null ? v : v + " (" + b.reservePercent() + " %)";
    }

    // ------------------------------------------------------------------ Speichern

    /**
     * Eine Zeile je Lesung: Zeit;Kühlmittel;UASID1;Wert1;Min1;Max1;UASID2;Wert2;Min2;Max2;FIN (Rohwerte hex, leere
     * Felder = Bank fehlt bzw. unbekannt).
     */
    public String serialize() {
        StringBuilder sb = new StringBuilder();
        for (Reading r : readings) {
            sb.append(r.timeMs).append(';')
                    .append(Double.isNaN(r.coolantC) ? "" : String.format(Locale.US, "%.1f", r.coolantC));
            for (Bank b : new Bank[] {r.bank1, r.bank2}) {
                if (b == null) {
                    sb.append(";;;;");
                } else {
                    sb.append(String.format(Locale.US, ";%02X;%04X;%04X;%04X", b.uasid, b.rawValue, b.rawMin, b.rawMax));
                }
            }
            sb.append(';').append(r.vin.replace(";", "")).append('\n');
        }
        return sb.toString();
    }

    public static CatalystCheck parse(String text) {
        CatalystCheck c = new CatalystCheck();
        if (text == null) return c;
        for (String line : text.split("\n")) {
            String[] f = line.split(";", -1);
            if (f.length != 11) continue;
            try {
                long time = Long.parseLong(f[0]);
                double coolant = f[1].isEmpty() ? Double.NaN : Double.parseDouble(f[1]);
                Bank b1 = parseBank(MID_BANK1, f, 2);
                Bank b2 = parseBank(MID_BANK2, f, 6);
                Reading r = new Reading(time, coolant, b1, b2, f[10]);
                if (r.any()) c.readings.add(r);
            } catch (NumberFormatException ignored) { }
        }
        c.readings.sort((a, b) -> Long.compare(a.timeMs, b.timeMs));
        return c;
    }

    private static Bank parseBank(int mid, String[] f, int i) {
        if (f[i].isEmpty()) return null;
        return new Bank(mid, Integer.parseInt(f[i], 16), Integer.parseInt(f[i + 1], 16), Integer.parseInt(f[i + 2], 16),
                Integer.parseInt(f[i + 3], 16));
    }
}
