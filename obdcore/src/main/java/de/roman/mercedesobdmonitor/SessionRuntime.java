package de.roman.mercedesobdmonitor;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * Laufzeitumgebung der {@link ObdSession}: Uhr und Weg zum Hauptthread. In der App sind das {@link SystemClock} und
 * der Handler des Hauptthreads; Tests setzen eine feste Uhr und einen Poster, der sofort ausführt, und brauchen
 * damit weder Handler noch Looper.
 */
interface SessionRuntime {
    /** Monotone Zeit in Millisekunden (in der App {@code SystemClock.elapsedRealtime()}). */
    long now();

    /** Führt {@code r} auf dem Hauptthread aus. */
    void post(Runnable r);

    void postDelayed(Runnable r, long delayMs);

    /** Nimmt einen mit {@link #postDelayed} geplanten Aufruf zurück. */
    void cancel(Runnable r);

    /** Die Umgebung der App; verhält sich wie der bisherige Code der Sitzung. */
    static SessionRuntime android() {
        final Handler ui = new Handler(Looper.getMainLooper());
        return new SessionRuntime() {
            @Override public long now() { return SystemClock.elapsedRealtime(); }
            @Override public void post(Runnable r) { ui.post(r); }
            @Override public void postDelayed(Runnable r, long delayMs) { ui.postDelayed(r, delayMs); }
            @Override public void cancel(Runnable r) { ui.removeCallbacks(r); }
        };
    }
}
