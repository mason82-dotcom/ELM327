package de.roman.mercedesobdmonitor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Prüfplan-Ablage (aus ObdSession herausgelöst, vorher ohne Test). */
public class TestPlanStoreTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private final List<String> log = new ArrayList<>();

    private static TestPlan.Record record(ObdSession.Op op, String text) {
        return new TestPlan.Record(op, 1_795_000_000_000L, 85.0, 750.0, text);
    }

    @Test public void recordsSurviveAppRestart() throws IOException {
        File dir = tmp.newFolder();
        TestPlanStore first = new TestPlanStore(log::add);
        first.attach(dir);
        first.record(record(ObdSession.Op.DTC, "Keine Fehlercodes"));
        first.record(record(ObdSession.Op.STARTER, "Ruhespannung 12,6 V"));
        assertEquals(2, first.size());
        assertTrue(new File(dir, TestPlanStore.FILE_NAME).isFile());

        TestPlanStore restarted = new TestPlanStore(log::add);   // neuer Prozess
        restarted.attach(dir);
        assertEquals(2, restarted.size());
        assertEquals(first.checklist(), restarted.checklist());
        assertTrue(restarted.report(ZoneId.of("Europe/Berlin"), "1.16.6").contains("Ruhespannung 12,6 V"));
        assertTrue(log.toString(), log.isEmpty());
    }

    @Test public void attachingTheSameDirectoryAgainKeepsRecords() throws IOException {
        File dir = tmp.newFolder();
        TestPlanStore store = new TestPlanStore(log::add);
        store.attach(dir);
        store.record(record(ObdSession.Op.DTC, "eins"));
        store.attach(dir);   // zweite Activity derselben App
        assertEquals(1, store.size());
    }

    @Test public void clearEmptiesFileToo() throws IOException {
        File dir = tmp.newFolder();
        TestPlanStore store = new TestPlanStore(log::add);
        store.attach(dir);
        store.record(record(ObdSession.Op.DTC, "eins"));
        store.clear();
        assertEquals(0, store.size());
        TestPlanStore reread = new TestPlanStore(log::add);
        reread.attach(dir);
        assertEquals(0, reread.size());
    }

    @Test public void withoutDirectoryNothingIsWritten() {
        TestPlanStore store = new TestPlanStore(log::add);
        store.record(record(ObdSession.Op.DTC, "eins"));   // vor attach: nur im Speicher
        assertEquals(1, store.size());
        assertTrue(log.isEmpty());
    }

    @Test public void unreadableOrUnwritableFileIsReportedNotThrown() throws IOException {
        File dir = tmp.newFolder();
        File asDir = new File(dir, TestPlanStore.FILE_NAME);
        assertTrue(asDir.mkdir());   // Verzeichnis statt Datei: lesen übersprungen, schreiben scheitert
        TestPlanStore store = new TestPlanStore(log::add);
        store.attach(dir);
        store.record(record(ObdSession.Op.DTC, "eins"));
        assertEquals(1, store.size());
        assertEquals(1, log.size());
        assertTrue(log.get(0), log.get(0).startsWith("Prüfplan nicht gespeichert"));

        File other = tmp.newFolder();
        Files.write(new File(other, TestPlanStore.FILE_NAME).toPath(), "kein gültiger Plan".getBytes(StandardCharsets.UTF_8));
        TestPlanStore garbage = new TestPlanStore(log::add);
        garbage.attach(other);   // unlesbarer Inhalt: leerer Plan, kein Absturz
        assertEquals(0, garbage.size());
    }
}
