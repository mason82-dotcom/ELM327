package de.roman.mercedesobdmonitor;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.ZoneId;
import java.util.function.Consumer;

/**
 * Prüfplan mit Ablage in einer Datei im App-Speicher: einmal je App-Start laden, danach speichert jedes Ergebnis mit.
 * Thread-safe (Ergebnisse kommen aus dem Diagnose-Thread, Anzeige und Löschen aus dem UI-Thread). Android-unabhängig;
 * aus {@link ObdSession} herausgelöst (Refactoring 01.12.2026).
 */
public final class TestPlanStore {
    static final String FILE_NAME = "pruefplan.txt";

    private final TestPlan plan = new TestPlan();
    private final Consumer<String> log;
    private File file;

    /** @param log Meldung bei Lese-/Schreibfehlern (Konsole) */
    public TestPlanStore(Consumer<String> log) {
        this.log = log;
    }

    /** Plan aus {@code dir/pruefplan.txt} laden; erneutes Anbinden an dieselbe Datei ändert nichts. */
    public synchronized void attach(File dir) {
        File f = new File(dir, FILE_NAME);
        if (f.equals(file)) return;
        file = f;
        plan.clear();
        if (!f.isFile()) return;
        try {
            String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            for (TestPlan.Record r : TestPlan.parse(text).records()) plan.record(r);
        } catch (IOException e) {
            log.accept("Prüfplan nicht lesbar: " + e.getMessage());
        }
    }

    /** Ergebnis eintragen und sofort speichern. */
    public synchronized void record(TestPlan.Record r) {
        plan.record(r);
        save();
    }

    public synchronized String checklist() {
        return plan.checklist();
    }

    public synchronized int size() {
        return plan.records().size();
    }

    public synchronized void clear() {
        plan.clear();
        save();
    }

    /** Vollständiger Bericht zum Teilen. */
    public synchronized String report(ZoneId zone, String appVersion) {
        return plan.report(zone, appVersion);
    }

    private void save() {
        if (file == null) return;
        try {
            Files.write(file.toPath(), plan.serialize().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            log.accept("Prüfplan nicht gespeichert: " + e.getMessage());
        }
    }
}
