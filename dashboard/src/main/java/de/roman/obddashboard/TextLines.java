package de.roman.obddashboard;

/** Zeilen aus langen Texten (Konsole, Fehlercode-Bericht) für die kleinen Flächen des Dashboards. */
final class TextLines {
    private TextLines() {
    }

    /** Die letzten {@code lines} Zeilen, jede mit Zeilenumbruch (Konsole: neueste unten). */
    static String tail(String text, int lines) {
        String[] all = text.split("\n");
        StringBuilder b = new StringBuilder();
        for (int i = Math.max(0, all.length - lines); i < all.length; i++) b.append(all[i]).append('\n');
        return b.toString();
    }

    /** Die ersten {@code lines} Zeilen; bei mehr ein Hinweis auf die Detailseite. */
    static String firstLines(String text, int lines) {
        String[] all = text.split("\n");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(lines, all.length); i++) b.append(all[i]).append('\n');
        if (all.length > lines) b.append("… vollständig unter DETAILS");
        return b.toString().trim();
    }
}
