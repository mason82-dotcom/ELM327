package de.roman.obddashboard.custom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** Laden gespeicherter Layouts Eintrag für Eintrag; kaputte gehen nicht verloren (Review PR #71). */
public class LayoutEntriesTest {
    private static final LayoutEntries.Parser<String> PARSER = raw -> {
        if (raw.startsWith("kaputt")) throw new IllegalArgumentException("unbekannter Widget-Typ „X“");
        return raw.toUpperCase();
    };

    @Test
    public void brokenEntryDoesNotDropTheRest() {
        List<String> log = new ArrayList<>();
        LayoutEntries.Result<String> r = LayoutEntries.parseEach(List.of("a", "kaputt1", "b", "c"), PARSER, log::add);
        assertEquals(List.of("A", "B", "C"), r.parsed);
        assertEquals(List.of("kaputt1"), r.broken);
        assertEquals(1, log.size());
        assertTrue(log.get(0), log.get(0).startsWith("Layout 2 übersprungen"));
    }

    @Test
    public void nullResultCountsAsBroken() {
        LayoutEntries.Result<String> r = LayoutEntries.parseEach(List.of("x"), raw -> null, m -> { });
        assertTrue(r.parsed.isEmpty());
        assertEquals(List.of("x"), r.broken);
    }

    @Test
    public void backupOnlyGrows() {
        List<String> merged = LayoutEntries.mergeBackup(List.of("alt"), List.of("neu", "alt"));
        assertEquals(List.of("alt", "neu"), merged);
        assertEquals(List.of("alt"), LayoutEntries.mergeBackup(List.of("alt"), List.of()));
    }
}
