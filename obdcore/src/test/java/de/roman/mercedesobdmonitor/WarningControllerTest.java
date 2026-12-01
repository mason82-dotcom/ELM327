package de.roman.mercedesobdmonitor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/**
 * Ablauf der Live-Warnungen mit simulierter Uhr und simuliertem Timer (aus ObdSession herausgelöst; vorher ohne Test,
 * nur LiveWarnings und WarningAlerts einzeln).
 */
public class WarningControllerTest {
    private final FakeHost host = new FakeHost();
    private final WarningController c = new WarningController(host);

    static final class FakeHost implements WarningController.Host {
        long now;
        boolean active = true;
        Runnable scheduled;
        int beeps, toneReleases;
        final List<LiveWarnings.Warning> shown = new ArrayList<>();
        final List<String> log = new ArrayList<>();

        @Override public void schedule(Runnable tick, long delayMs) {
            assertEquals(WarningController.TICK_MS, delayMs);
            scheduled = tick;
        }
        @Override public void cancel(Runnable tick) { if (scheduled == tick) scheduled = null; }
        @Override public void beep() { beeps++; }
        @Override public void releaseTone() { toneReleases++; }
        @Override public void show(LiveWarnings.Warning w, boolean canMute) { shown.add(w); }
        @Override public void log(String line) { log.add(line); }
        @Override public boolean sessionActive() { return active; }
        @Override public long now() { return now; }

        LiveWarnings.Warning last() { return shown.isEmpty() ? null : shown.get(shown.size() - 1); }
    }

    /** Sekundentakt wie der Handler: Werte einspeisen, dann den geplanten Takt ausführen. */
    private void drive(long untilMs, double rpm, double coolant) {
        while (host.now < untilMs) {
            host.now += 1000;
            c.onSample(0x0C, rpm);
            c.onSample(0x05, coolant);
            Runnable tick = host.scheduled;
            if (tick != null) tick.run();
        }
    }

    @Test public void disabledControllerDoesNothing() {
        c.evaluate();
        c.onSample(0x05, 130);
        c.onInvalid(0x05);
        assertNull(host.scheduled);
        assertTrue(host.shown.isEmpty());
    }

    @Test public void enablingDuringActiveSessionStartsTheTick() {
        c.setEnabled(true);
        assertTrue("Sekundentakt läuft", host.scheduled != null);
        assertTrue("noch keine Meldung, nichts angezeigt", host.shown.isEmpty());
    }

    @Test public void enablingWithoutSessionWaitsForConnect() {
        host.active = false;
        c.setEnabled(true);
        assertNull(host.scheduled);
    }

    @Test public void coolantAlarmBeepsOnceShowsOnceAndLogsOnce() {
        c.setEnabled(true);
        drive(15_000, 750, 117);
        assertEquals(LiveWarnings.Level.ALARM, c.current().level);
        assertEquals(1, host.beeps);
        assertTrue(c.canMute());
        assertEquals(1, host.log.size());
        assertTrue(host.log.get(0), host.log.get(0).startsWith("Warnung: "));
        int shownBefore = host.shown.size();
        drive(30_000, 750, 117);   // gleiche Meldung, gleicher Text: keine neue Anzeige
        assertEquals(shownBefore, host.shown.size());
        assertEquals(1, host.beeps);
    }

    @Test public void silenceRemovesMuteButtonButKeepsWarning() {
        c.setEnabled(true);
        drive(15_000, 750, 117);
        c.silence();
        assertFalse(c.canMute());
        assertEquals(LiveWarnings.Level.ALARM, host.last().level);
        drive(80_000, 750, 117);   // auch nach der Wiederholzeit kein Ton mehr
        assertEquals(1, host.beeps);
    }

    @Test public void invalidValueTakesWarningAwayAtOnce() {
        c.setEnabled(true);
        drive(15_000, 750, 117);
        c.onInvalid(0x05);
        assertNull(c.current());
        assertNull(host.last());
    }

    @Test public void resetClearsWarningStopsTickAndReleasesTone() {
        c.setEnabled(true);
        drive(15_000, 750, 117);
        c.reset();
        assertNull(c.current());
        assertNull(host.scheduled);
        assertEquals(1, host.toneReleases);
        assertNull(host.last());
    }

    @Test public void tickStopsWhenSessionEnds() {
        c.setEnabled(true);
        host.active = false;
        host.scheduled.run();
        assertNull(host.scheduled);
    }

    @Test public void disablingResets() {
        c.setEnabled(true);
        drive(15_000, 750, 117);
        c.setEnabled(false);
        assertFalse(c.isEnabled());
        assertNull(c.current());
        assertNull(host.scheduled);
    }
}
