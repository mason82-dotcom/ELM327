package de.roman.obddashboard.custom;

import java.util.ArrayList;
import java.util.List;

/** Texte und Reihenfolge des Layout-Editors (Android-frei, testbar). */
final class EditorTexts {
    private EditorTexts() { }

    static String typeName(DashboardLayout.Widget.Type type) {
        switch (type) {
            case GAUGE: return "Instrument";
            case TILE: return "Kachel";
            default: return "Verlauf";
        }
    }

    /** Sichtbare Rasterangabe unter dem Titel, z. B. „Spalte 0 · Zeile 1 · 2 × 1“. */
    static String gridText(DashboardLayout.Widget w) {
        return "Spalte " + w.gridX + " · Zeile " + w.gridY + " · " + w.gridW + " × " + w.gridH;
    }

    /** Vorlesetext einer Widget-Zeile: „Kachel Spannung, PID 42, Spalte 0, Zeile 1, Breite 2, Höhe 1“. */
    static String rowDescription(DashboardLayout.Widget w) {
        return typeName(w.type) + " " + w.title + ", PID " + w.pidRef + ", Spalte " + w.gridX + ", Zeile " + w.gridY
                + ", Breite " + w.gridW + ", Höhe " + w.gridH;
    }

    static String editDescription(String title) {
        return "Widget „" + title + "“ bearbeiten";
    }

    static String removeDescription(String title) {
        return "Widget „" + title + "“ entfernen";
    }

    /** Sichtbare Beschriftung des LIVE-Schalters. */
    static String liveLabel(boolean customLayout) {
        return customLayout ? "LIVE-Seite: eigenes Layout" : "LIVE-Seite: Standard";
    }

    static String badgeLabel(boolean on) {
        return on ? "Gang-Anzeige: AN" : "Gang-Anzeige: AUS";
    }

    /** Indizes der Widgets in Rasterreihenfolge (Zeile, dann Spalte; bei Gleichstand gespeicherte Reihenfolge). */
    static List<Integer> gridOrder(List<DashboardLayout.Widget> widgets) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < widgets.size(); i++) order.add(i);
        order.sort((a, b) -> {
            DashboardLayout.Widget wa = widgets.get(a), wb = widgets.get(b);
            if (wa.gridY != wb.gridY) return Integer.compare(wa.gridY, wb.gridY);
            return Integer.compare(wa.gridX, wb.gridX);   // List.sort ist stabil
        });
        return order;
    }
}
