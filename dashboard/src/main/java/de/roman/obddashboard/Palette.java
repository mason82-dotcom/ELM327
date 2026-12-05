package de.roman.obddashboard;

/** Farben des OpenNextion-Displays (ObdDisplay.ino), für Kontrast im Fahrzeug leicht angepasst. */
public final class Palette {
    public static final int BG = 0xFF0D1523;
    public static final int CARD = 0xFF152338;
    public static final int BORDER = 0xFF344A66;
    /** Leerer Instrumentenbogen und Verlaufsraster: 3,6:1 auf BG, 3,1:1 auf CARD (vorher 1,8:1 bzw. 1,5:1). */
    public static final int GRID = 0xFF566F90;
    public static final int CYAN = 0xFF70C8FF;
    public static final int TEAL = 0xFF53D7CF;
    public static final int LIGHT = 0xFFECF4FF;
    public static final int MUTED = 0xFFA1B8D2;
    public static final int BUTTON = 0xFF225889;
    public static final int TAB = 0xFF17283D;
    public static final int WARN = 0xFFFFCC76;
    public static final int ALARM = 0xFFFF6B6B;
    public static final int OK = 0xFF81C784;
    /** Schrift auf WARN-/ALARM-Flächen (Kontrast > 7:1 auf Gelb, > 6:1 auf Rot). */
    public static final int ON_SIGNAL = 0xFF1A1A1A;

    private Palette() { }

    /**
     * Schriftfarbe für eine Knopf-/Signalfläche: die hellere oder die dunkle Schrift, je nachdem, welche mehr
     * Kontrast hat (auf WARN/ALARM/CYAN dunkel, auf BUTTON/CARD hell).
     */
    public static int textOn(int background) {
        return contrast(LIGHT, background) >= contrast(ON_SIGNAL, background) ? LIGHT : ON_SIGNAL;
    }

    /** Kontrastverhältnis nach WCAG 2.x (1 bis 21), Alphakanal wird ignoriert. */
    public static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(int c) {
        return 0.2126 * channel((c >> 16) & 0xFF) + 0.7152 * channel((c >> 8) & 0xFF) + 0.0722 * channel(c & 0xFF);
    }

    private static double channel(int v) {
        double s = v / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    static int zoneColor(GaugeScale.Zone zone) {
        switch (zone) {
            case ALARM: return ALARM;
            case WARN: return WARN;
            default: return CYAN;
        }
    }
}
