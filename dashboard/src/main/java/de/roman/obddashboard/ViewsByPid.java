package de.roman.obddashboard;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Anzeigen je PID (Android-frei, testbar). Ein eigenes Layout darf dieselbe PID mehrfach zeigen (z. B. Drehzahl als
 * Instrument und als Kachel oder zweimal als Kachel); vorher hielt eine Map je PID nur eine Anzeige und nur die
 * zuletzt gebaute wurde aktualisiert (Review PR #71).
 */
final class ViewsByPid<V> {
    private final Map<Integer, List<V>> views = new HashMap<>();

    void put(int pid, V view) {
        views.computeIfAbsent(pid, k -> new ArrayList<>()).add(view);
    }

    /** Alle Anzeigen dieser PID in Einfüge-Reihenfolge; leer, wenn keine. */
    List<V> get(int pid) {
        List<V> l = views.get(pid);
        return l == null ? Collections.emptyList() : Collections.unmodifiableList(l);
    }

    void clear() {
        views.clear();
    }
}
