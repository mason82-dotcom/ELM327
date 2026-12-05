package de.roman.obddashboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Kontraste der Knopf- und Signalflächen (Barrierefreiheits-Prüfung Layout-Editor). */
public class PaletteTest {
    @Test
    public void signalSurfacesGetDarkText() {
        assertEquals(Palette.ON_SIGNAL, Palette.textOn(Palette.WARN));
        assertEquals(Palette.ON_SIGNAL, Palette.textOn(Palette.ALARM));
        assertEquals(Palette.ON_SIGNAL, Palette.textOn(Palette.CYAN));
        assertEquals(Palette.LIGHT, Palette.textOn(Palette.BUTTON));
        assertEquals(Palette.LIGHT, Palette.textOn(Palette.CARD));
    }

    @Test
    public void buttonTextMeetsAa() {
        for (int bg : new int[]{Palette.WARN, Palette.ALARM, Palette.CYAN, Palette.BUTTON, Palette.CARD}) {
            assertTrue(Integer.toHexString(bg), Palette.contrast(Palette.textOn(bg), bg) >= 4.5);
        }
        assertEquals(11.7, Palette.contrast(Palette.ON_SIGNAL, Palette.WARN), 0.1);
        assertEquals(1.34, Palette.contrast(Palette.LIGHT, Palette.WARN), 0.01);
    }

    @Test
    public void emptyArcAndGridAreVisible() {
        assertTrue(Palette.contrast(Palette.GRID, Palette.BG) >= 3.0);
        assertTrue(Palette.contrast(Palette.GRID, Palette.CARD) >= 3.0);
    }
}
