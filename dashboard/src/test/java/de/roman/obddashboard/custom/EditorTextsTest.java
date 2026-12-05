package de.roman.obddashboard.custom;

import static org.junit.Assert.assertEquals;

import java.util.List;
import org.junit.Test;

public class EditorTextsTest {
    private static DashboardLayout.Widget w(String title, int x, int y) {
        return new DashboardLayout.Widget(DashboardLayout.Widget.Type.TILE, title, "42", x, y, 2, 1, null);
    }

    @Test
    public void rowIsReadAsOneSentence() {
        assertEquals("Kachel Spannung, PID 42, Spalte 0, Zeile 1, Breite 2, Höhe 1",
                EditorTexts.rowDescription(w("Spannung", 0, 1)));
        assertEquals("Spalte 0 · Zeile 1 · 2 × 1", EditorTexts.gridText(w("Spannung", 0, 1)));
        assertEquals("Widget „Spannung“ bearbeiten", EditorTexts.editDescription("Spannung"));
        assertEquals("Widget „Spannung“ entfernen", EditorTexts.removeDescription("Spannung"));
    }

    @Test
    public void switchLabelsNameTheState() {
        assertEquals("LIVE-Seite: eigenes Layout", EditorTexts.liveLabel(true));
        assertEquals("LIVE-Seite: Standard", EditorTexts.liveLabel(false));
        assertEquals("Gang-Anzeige: AN", EditorTexts.badgeLabel(true));
    }

    @Test
    public void listFollowsTheGrid() {
        List<DashboardLayout.Widget> widgets = List.of(w("c", 1, 1), w("a", 0, 0), w("d", 0, 2), w("b", 0, 1),
                w("b2", 0, 1));
        assertEquals(List.of(1, 3, 4, 0, 2), EditorTexts.gridOrder(widgets));
    }
}
