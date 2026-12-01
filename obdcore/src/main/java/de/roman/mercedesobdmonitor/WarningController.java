package de.roman.mercedesobdmonitor;

/**
 * Ablauf der Live-Warnungen (Dashboard): Sekundentakt solange die Sitzung aktiv ist, Ton nur bei neuer Ursache oder
 * höherer Stufe ({@link WarningAlerts}), „Ton aus“ je Meldung, Anzeige nur bei Änderung, Konsolenzeile nur bei neuer
 * Ursache oder Stufe. Die Bewertung selbst macht {@link LiveWarnings}.
 *
 * Nur im UI-Thread. Timer, Ton, Anzeige und Uhr kommen über {@link Host}, damit der Ablauf ohne Android testbar ist
 * (aus {@link ObdSession} herausgelöst, Refactoring 01.12.2026).
 */
public final class WarningController {
    /** Was der Ablauf von der Sitzung braucht (Android: Handler, ToneGenerator, Listener). */
    public interface Host {
        void schedule(Runnable tick, long delayMs);
        void cancel(Runnable tick);
        void beep();
        /** Tonausgabe freigeben (Trennen, Warnungen aus). */
        void releaseTone();
        /** Neue Meldung (null = keine) an die angebundene Oberfläche. */
        void show(LiveWarnings.Warning warning, boolean canMute);
        void log(String line);
        boolean sessionActive();
        long now();
    }

    static final long TICK_MS = 1000;

    private final Host host;
    private final LiveWarnings live = new LiveWarnings();
    private final WarningAlerts alerts = new WarningAlerts();
    private final Runnable tick = this::evaluate;
    private boolean enabled;
    private LiveWarnings.Warning current;
    private boolean canMute;

    public WarningController(Host host) {
        this.host = host;
    }

    /** Einschalten (Dashboard) startet den Takt, wenn die Sitzung schon läuft (z. B. vom Radiostart). */
    public void setEnabled(boolean value) {
        if (enabled == value) return;
        enabled = value;
        if (!value) reset();
        else if (host.sessionActive()) evaluate();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public LiveWarnings.Warning current() {
        return current;
    }

    public boolean canMute() {
        return canMute;
    }

    /** „Ton aus“ für die aktuelle Meldung. */
    public void silence() {
        alerts.silence();
        publish(current, alerts.canMute(current));
    }

    /** Frischer Live-Wert. */
    public void onSample(int pid, double value) {
        if (enabled) live.onSample(pid, value, host.now());
    }

    /** Ungültige Daten nehmen eine Meldung sofort weg. */
    public void onInvalid(int pid) {
        if (!enabled) return;
        live.onInvalid(pid);
        evaluate();
    }

    /** Bewerten, ggf. Ton und Anzeige; plant den nächsten Takt, solange die Sitzung aktiv ist. */
    public void evaluate() {
        host.cancel(tick);
        if (!enabled) return;
        long now = host.now();
        LiveWarnings.Warning w = live.evaluate(now);
        if (alerts.update(w, now)) host.beep();
        publish(w, alerts.canMute(w));
        if (host.sessionActive()) host.schedule(tick, TICK_MS);
    }

    /** Neue Verbindung oder Trennen: keine Meldung aus der alten Sitzung übernehmen. */
    public void reset() {
        host.cancel(tick);
        live.reset();
        alerts.reset();
        publish(null, false);
        host.releaseTone();
    }

    private void publish(LiveWarnings.Warning w, boolean mute) {
        boolean same = w == null ? current == null
                : current != null && w.text.equals(current.text) && w.level == current.level;
        if (same && mute == canMute) return;
        boolean levelChanged = w != null && (current == null || w.level != current.level
                || !w.key.equals(current.key));
        current = w;
        canMute = mute;
        host.show(w, mute);
        if (levelChanged) host.log("Warnung: " + w.text);   // Konsole/Log nur bei neuer Ursache oder Stufe
    }
}
