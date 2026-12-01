package de.roman.obddashboard;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TextLinesTest {
    @Test public void tailKeepsNewestLines() {
        assertEquals("c\nd\n", TextLines.tail("a\nb\nc\nd", 2));
        assertEquals("a\nb\n", TextLines.tail("a\nb", 60));
        assertEquals("\n", TextLines.tail("", 5));
    }

    @Test public void firstLinesPointsToDetailsWhenCut() {
        assertEquals("a\nb", TextLines.firstLines("a\nb", 6));
        assertEquals("a\nb\n… vollständig unter DETAILS", TextLines.firstLines("a\nb\nc", 2));
    }
}
