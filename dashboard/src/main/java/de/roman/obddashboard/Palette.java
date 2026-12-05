package de.roman.obddashboard;

/** Farben des OpenNextion-Displays (ObdDisplay.ino), für Kontrast im Fahrzeug leicht angepasst. */
public final class Palette {
    public static final int BG = 0xFF0D1523;
    public static final int CARD = 0xFF152338;
    public static final int BORDER = 0xFF344A66;
    public static final int GRID = 0xFF2E425D;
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

    static int zoneColor(GaugeScale.Zone zone) {
        switch (zone) {
            case ALARM: return ALARM;
            case WARN: return WARN;
            default: return CYAN;
        }
    }
}
