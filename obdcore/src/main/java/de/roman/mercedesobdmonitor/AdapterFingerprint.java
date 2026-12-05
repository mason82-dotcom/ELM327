package de.roman.mercedesobdmonitor;

import java.io.IOException;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Adapterkennung bei der Erstverbindung (Android-frei, testbar). Ausgewertet werden nur die Antworten auf
 * {@code ATI} (Firmware-Kennung, sendet die Sitzung ohnehin) und {@code AT@1} (Gerätebeschreibung); beide sind reine
 * Adapterbefehle aus der Freigabeliste von {@link CommandSafety} und gehen über den gesperrten Sendeweg der Sitzung.
 * {@code AT@2} bleibt weg: es liefert nur eine vom Benutzer mit AT@3 gespeicherte Kennung, keine Typangabe.
 *
 * <p>Belastbar sind nur wenige Aussagen:
 * <ul>
 *   <li>Nennt eine Antwort OBDLink, STN oder ScanTool.net, ist es ein Adapter mit STN-Chip.</li>
 *   <li>„ELM327 v1.5“ hat Elm Electronics nie veröffentlicht (auf v1.4b folgte v2.0). Diese Kennung stammt von
 *       nachgebauter Firmware. Das ist eine Einordnung, kein Fehler: Header-Befehle bestätigt der Client ohnehin
 *       einzeln ({@link Elm327Client#headerAcknowledged}).</li>
 *   <li>Eine andere Versionsangabe „ELM327 vX.Y“ ist nur das, was die Firmware meldet; auch Nachbauten melden
 *       v1.4b oder v2.1. Daraus folgt weder „Original“ noch „Nachbau“.</li>
 * </ul>
 * Leere Antworten, „?“, „ERROR“, „OK“, Begrüßungstexte und Zeitüberschreitungen sind keine Kennung: dann gilt der
 * Adapter als unbekannt.
 */
public final class AdapterFingerprint {
    /** Wartezeit je Abfrage; ATI/AT@1 beantwortet der Adapter selbst, ohne Fahrzeugbus. */
    static final int TIMEOUT_MS = 1800;

    public enum Kind {
        /** Keine verwertbare Kennung. */
        UNKNOWN,
        /** Adapter mit STN-Chip (OBDLink/ScanTool.net). */
        STN,
        /** Firmware meldet eine ELM327-Version, die es von Elm Electronics gibt; Herkunft offen. */
        ELM327_REPORTED,
        /** Firmware meldet „v1.5“ – nie veröffentlichte Version, also nachgebaute Firmware. */
        CLONE_V15
    }

    /** Ergebnis; die Rohantworten sind bereinigt (eine Zeile), {@code null} = keine Antwort. */
    public static final class Result {
        public final Kind kind;
        /** Gemeldete Version ohne „v“ (z. B. „1.5“, „2.1“) oder null. */
        public final String version;
        public final String ati;
        public final String at1;

        Result(Kind kind, String version, String ati, String at1) {
            this.kind = kind;
            this.version = version;
            this.ati = ati;
            this.at1 = at1;
        }

        /** true, wenn eine Antwort als Kennung taugte. */
        public boolean identified() {
            return kind != Kind.UNKNOWN;
        }

        /** Zeile für das Sitzungsprotokoll. */
        public String logLine() {
            String answers = "ATI „" + (ati == null ? "–" : ati) + "“, AT@1 „" + (at1 == null ? "–" : at1) + "“";
            switch (kind) {
                case STN:
                    return "Adapterkennung: STN-Chip (OBDLink/ScanTool.net) · " + answers;
                case CLONE_V15:
                    return "Adapterkennung: Firmware meldet ELM327 v1.5 – diese Version hat Elm Electronics nie "
                            + "veröffentlicht, also Nachbau-Firmware. Header-Wechsel werden weiterhin einzeln auf "
                            + "Bestätigung geprüft · " + answers;
                case ELM327_REPORTED:
                    return "Adapterkennung: Firmware meldet ELM327 v" + version
                            + " (Herkunft daraus nicht ableitbar) · " + answers;
                default:
                    return "Adapterkennung: unbekannt (keine verwertbare Kennung) · " + answers;
            }
        }
    }

    private static final Pattern ELM_VERSION = Pattern.compile("ELM327\\s*V?\\s*(\\d+\\.\\d+[A-Z]?)");
    /** Von Elm Electronics veröffentlichte Versionen (Datenblätter); alles andere ist nicht einzuordnen. */
    private static final java.util.Set<String> RELEASED = java.util.Set.of(
            "1.0", "1.0A", "1.1", "1.2", "1.2A", "1.3", "1.3A", "1.4", "1.4A", "1.4B",
            "2.0", "2.1", "2.2", "2.3");

    private AdapterFingerprint() { }

    /**
     * Fragt AT@1 ab (ATI liegt aus der Initialisierung schon vor) und ordnet ein. Ein Timeout bei AT@1 zählt als
     * „keine Antwort“, sofern der Adapter danach wieder synchron ist; sonst die IOException wie bei jeder anderen
     * Init-Abfrage.
     */
    public static Result read(String atiRaw, InspectionReader.Transport transport) throws IOException {
        String at1 = new TolerantQuery(transport).query("AT@1", TIMEOUT_MS);
        return identify(atiRaw, at1);
    }

    /** Protokollzeile, wenn AT@1 unbeantwortet blieb und die Initialisierung trotzdem weiterläuft. */
    static final String NO_AT1_ANSWER = "Adapterkennung: keine Antwort auf AT@1";

    /**
     * Adapterkennung bei der Erstverbindung, die die Verbindung nie abbricht (Review PR #71): Bis 1.16.7 wurde AT@1
     * gar nicht gesendet; Nachbauten, die AT@1 ohne Prompt ignorieren, dürfen deshalb nicht am Verbinden scheitern.
     * Wirft {@link #read} eine IOException (Timeout ohne Resync), wird das protokolliert, noch einmal auf den
     * verspäteten Prompt gewartet und mit „AT@1 unbeantwortet“ eingeordnet. Ist der Adapter danach immer noch nicht
     * synchron, entscheidet der nächste Pflicht-Befehl der Initialisierung wie bisher über den Abbruch.
     *
     * @param log Ziel für die Protokollzeilen dieses Schritts (nicht für {@link Result#logLine()})
     */
    public static Result readAtConnect(String atiRaw, InspectionReader.Transport transport, Consumer<String> log) {
        try {
            return read(atiRaw, transport);
        } catch (IOException e) {
            log.accept(NO_AT1_ANSWER + " (" + e.getMessage() + ") – Initialisierung läuft weiter");
            if (!transport.resync()) {
                log.accept("Adapterkennung: kein Prompt nach AT@1 – der nächste Init-Befehl prüft die Verbindung");
            }
            return identify(atiRaw, null);
        }
    }

    /** Reine Einordnung der beiden Rohantworten. */
    public static Result identify(String atiRaw, String at1Raw) {
        String ati = answer(atiRaw, "ATI");
        String at1 = answer(at1Raw, "AT@1");
        String atiId = identifier(ati);
        String at1Id = identifier(at1);
        if (mentionsStn(atiId) || mentionsStn(at1Id)) return new Result(Kind.STN, version(atiId), ati, at1);
        String v = version(atiId);
        if (v == null) v = version(at1Id);
        if ("1.5".equals(v)) return new Result(Kind.CLONE_V15, v, ati, at1);
        if (v != null && RELEASED.contains(v)) return new Result(Kind.ELM327_REPORTED, v.toLowerCase(Locale.ROOT), ati, at1);
        return new Result(Kind.UNKNOWN, null, ati, at1);
    }

    /** Antwort ohne Echo und Prompt als eine Zeile; null, wenn nichts übrig bleibt. */
    static String answer(String raw, String cmd) {
        if (raw == null) return null;
        StringBuilder sb = new StringBuilder();
        for (String line : raw.split("[\\r\\n]+")) {
            String l = line.replace(">", "").trim();
            if (l.isEmpty() || l.replace(" ", "").equalsIgnoreCase(cmd)) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(l);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /** Taugt die Antwort als Kennung? Großgeschrieben zurück, sonst null. */
    static String identifier(String answer) {
        if (answer == null) return null;
        String u = answer.toUpperCase(Locale.ROOT).trim();
        if (u.isEmpty() || u.length() < 3) return null;   // „?“, „OK“ u. ä.
        if (u.contains("?") || u.contains("ERROR") || u.startsWith("NO DATA") || u.startsWith("UNABLE")
                || u.startsWith("STOPPED") || u.startsWith("SEARCHING") || u.startsWith("BUS")
                || u.startsWith("CAN ERROR")) return null;
        if (u.equals("WELCOME") || u.startsWith("WELCOME ")) return null;
        return u;
    }

    private static boolean mentionsStn(String id) {
        return id != null && (id.contains("OBDLINK") || id.contains("SCANTOOL") || id.matches(".*\\bSTN\\d*.*"));
    }

    private static String version(String id) {
        if (id == null) return null;
        Matcher m = ELM_VERSION.matcher(id);
        return m.find() ? m.group(1) : null;
    }
}
