package de.roman.obddashboard.custom;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Gespeicherte Layouts Eintrag für Eintrag lesen (Android- und JSON-frei, testbar). Vorher brach das Laden beim ersten
 * kaputten Eintrag ab und das nächste Speichern überschrieb die übrigen Layouts (Review PR #71). Jetzt wird jeder
 * Eintrag einzeln gelesen; kaputte bleiben als Rohtext erhalten und werden unter eigenem Schlüssel gesichert.
 */
final class LayoutEntries {
    /** Liest einen Eintrag; jede Exception gilt als „kaputt“. */
    interface Parser<T> {
        T parse(String raw) throws Exception;
    }

    /** Ergebnis: gelesene Einträge in gespeicherter Reihenfolge und die Rohtexte der kaputten. */
    static final class Result<T> {
        final List<T> parsed = new ArrayList<>();
        final List<String> broken = new ArrayList<>();
    }

    private LayoutEntries() { }

    static <T> Result<T> parseEach(List<String> rawEntries, Parser<T> parser, Consumer<String> log) {
        Result<T> r = new Result<>();
        for (int i = 0; i < rawEntries.size(); i++) {
            String raw = rawEntries.get(i);
            try {
                T t = parser.parse(raw);
                if (t == null) throw new IllegalStateException("leer");
                r.parsed.add(t);
            } catch (Exception e) {
                r.broken.add(raw);
                log.accept("Layout " + (i + 1) + " übersprungen (" + e.getMessage() + "), Rohdaten gesichert");
            }
        }
        return r;
    }

    /** Sicherung um neue kaputte Einträge ergänzen, ohne Doppelte; nie etwas daraus entfernen. */
    static List<String> mergeBackup(List<String> existing, List<String> newlyBroken) {
        List<String> out = new ArrayList<>(existing);
        for (String b : newlyBroken) if (!out.contains(b)) out.add(b);
        return out;
    }
}
