package de.roman.obddashboard.custom;

import de.roman.mercedesobdmonitor.ObdPid;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Ein benutzerdefiniertes Dashboard-Layout: Liste von Widgets (Instrumente, Graphen, Text-Kacheln).
 * Serialisierbar als JSON für Import/Export und SharedPreferences. Widgets zeigen nur Werte, die die Sitzung ohnehin
 * pollt; ein Layout löst keine Fahrzeugabfrage aus.
 */
public final class DashboardLayout {
    /** Obergrenze für Rasterposition und -größe (Schutz gegen unsinnige Importe). */
    static final int GRID_MAX = 8;

    public final String id;
    public final String name;
    public final List<Widget> widgets;
    public final int version;  // für Migrationen

    public DashboardLayout(String id, String name, List<Widget> widgets, int version) {
        this.id = id;
        this.name = name;
        this.widgets = widgets != null ? widgets : new ArrayList<>();
        this.version = version;
    }

    /** Anfang der Fehlermeldung für einen unbekannten Widget-Typ (Import, Laden). */
    static final String UNKNOWN_TYPE = "unbekannter Widget-Typ";

    /** Text für den Benutzer, wenn der Import scheitert. */
    public static String importErrorText(String reason) {
        if (reason != null && reason.startsWith(UNKNOWN_TYPE)) return "Import fehlgeschlagen: " + reason;
        return "Import fehlgeschlagen (ungültiges Layout" + (reason == null || reason.isEmpty() ? "" : ": " + reason)
                + ")";
    }

    /** Nur der erste Eintrag einer PID-Referenz („0C,0D,05“ → „0C“). */
    public static String singlePidRef(String pidRef) {
        if (pidRef == null) return "";
        return pidRef.split(",")[0].trim();
    }

    static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    /** Erste PID einer Referenz wie „0C“ oder „06,07“; -1, wenn sie keine Hexzahl ist. */
    public static int firstPid(String pidRef) {
        if (pidRef == null) return -1;
        String first = pidRef.split(",")[0].trim().toUpperCase(Locale.ROOT);
        if (first.startsWith("0X")) first = first.substring(2);
        if (first.isEmpty() || first.length() > 2) return -1;
        try {
            return Integer.parseInt(first, 16);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** PID aus der Live-Liste der Sitzung oder null (ein Widget kann nur zeigen, was die Sitzung pollt). */
    public static ObdPid knownPid(int pid) {
        for (ObdPid p : ObdPid.defaultPids()) if (p.pid == pid) return p;
        return null;
    }

    /** Rundinstrument-Skalen gibt es für Drehzahl, Tempo und Kühlmittel. */
    public static boolean hasGaugeScale(int pid) {
        return pid == 0x0C || pid == 0x0D || pid == 0x05;
    }

    /** Erzeugt ein leeres Layout mit Standard-Widgets. */
    public static DashboardLayout createDefault(String id, String name) {
        List<Widget> w = new ArrayList<>();
        // Drei Standard-Instrumente wie im Original: Drehzahl, Tempo, Kühlmittel
        w.add(new Widget(Widget.Type.GAUGE, "Drehzahl", "0C", 0, 0, 1, 1,
                GaugeWidgetConfig.createDefault(0x0C)));
        w.add(new Widget(Widget.Type.GAUGE, "Tempo", "0D", 1, 0, 1, 1,
                GaugeWidgetConfig.createDefault(0x0D)));
        w.add(new Widget(Widget.Type.GAUGE, "Kühlmittel", "05", 2, 0, 1, 1,
                GaugeWidgetConfig.createDefault(0x05)));
        // Ein Verlauf (Drehzahl) unten
        w.add(new Widget(Widget.Type.GRAPH_OVERLAY, "Verlauf", "0C", 0, 1, 3, 1,
                GraphOverlayConfig.createDefault()));
        return new DashboardLayout(id, name, w, 1);
    }

    /** Serialisierung nach JSON. */
    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("name", name);
        o.put("version", version);
        JSONArray arr = new JSONArray();
        for (Widget w : widgets) arr.put(w.toJson());
        o.put("widgets", arr);
        return o;
    }

    /** Deserialisierung aus JSON. */
    public static DashboardLayout fromJson(JSONObject o) throws JSONException {
        String id = o.getString("id");
        String name = o.getString("name");
        int version = o.optInt("version", 1);
        List<Widget> widgets = new ArrayList<>();
        JSONArray arr = o.getJSONArray("widgets");
        for (int i = 0; i < arr.length(); i++) {
            widgets.add(Widget.fromJson(arr.getJSONObject(i)));
        }
        return new DashboardLayout(id, name, widgets, version);
    }


    // ------------------------------------------------------------------ Widget

    public static final class Widget {
        /** Widget-Typ: GAUGE (Rundinstrument), TILE (Text-Kachel), GRAPH_OVERLAY (Verlauf). */
        public enum Type { GAUGE, TILE, GRAPH_OVERLAY }

        public final Type type;
        public final String title;           // Anzeigename
        public final String pidRef;          // PID als Hex-String (z. B. "0C"); angezeigt wird nur die erste
        public final int gridX, gridY;       // Grid-Position (0-basiert)
        public final int gridW, gridH;       // Grid-Größe (Spalten/Zeilen)
        public final WidgetConfig config;    // Typspezifische Konfiguration

        public Widget(Type type, String title, String pidRef,
                      int gridX, int gridY, int gridW, int gridH, WidgetConfig config) {
            this.type = type;
            this.title = title;
            this.pidRef = pidRef;
            this.gridX = gridX;
            this.gridY = gridY;
            this.gridW = gridW;
            this.gridH = gridH;
            this.config = config;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("type", type.name());
            o.put("title", title);
            o.put("pidRef", pidRef);
            o.put("gridX", gridX);
            o.put("gridY", gridY);
            o.put("gridW", gridW);
            o.put("gridH", gridH);
            if (config != null) o.put("config", config.toJson());
            return o;
        }

        /** Typ zum gespeicherten Namen oder null, wenn unbekannt (vorher IllegalArgumentException → Absturz). */
        public static Type typeOf(String name) {
            if (name == null) return null;
            for (Type t : Type.values()) if (t.name().equals(name)) return t;
            return null;
        }

        static String unknownTypeMessage(String name) {
            return UNKNOWN_TYPE + " „" + name + "“";
        }

        public static Widget fromJson(JSONObject o) throws JSONException {
            String typeName = o.getString("type");
            Type type = typeOf(typeName);
            if (type == null) throw new JSONException(unknownTypeMessage(typeName));
            String title = o.getString("title");
            String pidRef = o.getString("pidRef");
            // Ein Verlauf zeigt genau eine PID; ältere Layouts hatten hier „0C,0D,05“
            if (type == Type.GRAPH_OVERLAY) pidRef = singlePidRef(pidRef);
            // Rasterwerte begrenzen: ein Import mit negativen oder riesigen Werten darf die LIVE-Seite nicht sprengen
            int gridX = clamp(o.getInt("gridX"), 0, GRID_MAX - 1);
            int gridY = clamp(o.getInt("gridY"), 0, GRID_MAX - 1);
            int gridW = clamp(o.getInt("gridW"), 1, GRID_MAX);
            int gridH = clamp(o.getInt("gridH"), 1, GRID_MAX);
            WidgetConfig config = null;
            if (o.has("config")) config = WidgetConfig.fromJson(type, o.getJSONObject("config"));
            return new Widget(type, title, pidRef, gridX, gridY, gridW, gridH, config);
        }

    }

    // ------------------------------------------------------------------ WidgetConfig (Base + Subtypes)

    public interface WidgetConfig {
        JSONObject toJson() throws JSONException;
        static WidgetConfig fromJson(Widget.Type type, JSONObject o) throws JSONException {
            return switch (type) {
                case GAUGE -> GaugeWidgetConfig.fromJson(o);
                case TILE -> TileWidgetConfig.fromJson(o);
                case GRAPH_OVERLAY -> GraphOverlayConfig.fromJson(o);
            };
        }
    }

    // ---------- GAUGE Config ----------
    public static final class GaugeWidgetConfig implements WidgetConfig {
        /** Dezimalstellen wie im Editor; ein Import mit -1 baute "%.-1f" und brach jeden Start ab (Review PR #71). */
        static final int MAX_DECIMALS = 3;

        public final int decimals;
        public final double warnFrom;    // NaN = nicht gesetzt
        public final double alarmFrom;   // NaN = nicht gesetzt
        public final boolean showBadge;  // Gang-Anzeige oben im Bogen (nur bei RPM)

        public GaugeWidgetConfig(int decimals, double warnFrom, double alarmFrom, boolean showBadge) {
            this.decimals = clamp(decimals, 0, MAX_DECIMALS);
            this.warnFrom = warnFrom;
            this.alarmFrom = alarmFrom;
            this.showBadge = showBadge;
        }

        public static GaugeWidgetConfig createDefault(int pid) {
            // Keine eigenen Schwellen: die Standardskala (Drehzahl aus dem Fahrzeugprofil, Kühlmittel wie die
            // Warnleiste) gilt, bis der Benutzer eigene einträgt.
            return new GaugeWidgetConfig(0, Double.NaN, Double.NaN, pid == 0x0C);
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("decimals", decimals);
            if (!Double.isNaN(warnFrom)) o.put("warnFrom", warnFrom);
            if (!Double.isNaN(alarmFrom)) o.put("alarmFrom", alarmFrom);
            o.put("showBadge", showBadge);
            return o;
        }

        public static GaugeWidgetConfig fromJson(JSONObject o) throws JSONException {
            // Klemmen im Konstruktor (0–3)
            int decimals = o.optInt("decimals", 0);
            double warnFrom = o.optDouble("warnFrom", Double.NaN);
            double alarmFrom = o.optDouble("alarmFrom", Double.NaN);
            boolean showBadge = o.optBoolean("showBadge", false);
            return new GaugeWidgetConfig(decimals, warnFrom, alarmFrom, showBadge);
        }

    }

    // ---------- TILE Config ----------
    /**
     * Kachel: zeigt den Text der Sitzung (Wert mit Einheit, wie die Standardkacheln). Einstellbar sind Schriftgröße
     * und Warn-/Alarmfarbe ab einer Schwelle (wie die Zonen der Rundinstrumente). Frühere Felder {@code decimals},
     * {@code prefix} und {@code suffix} hatten keine Wirkung und werden beim Import ignoriert.
     */
    public static final class TileWidgetConfig implements WidgetConfig {
        static final int MIN_TEXT_SP = 10;
        static final int MAX_TEXT_SP = 48;
        static final int DEFAULT_TEXT_SP = 18;

        public final double warnFrom;    // NaN = keine Warnfarbe
        public final double alarmFrom;   // NaN = keine Alarmfarbe
        public final int textSizeSp;

        public TileWidgetConfig(double warnFrom, double alarmFrom, int textSizeSp) {
            this.warnFrom = warnFrom;
            this.alarmFrom = alarmFrom;
            this.textSizeSp = clamp(textSizeSp, MIN_TEXT_SP, MAX_TEXT_SP);
        }

        public static TileWidgetConfig createDefault() {
            return new TileWidgetConfig(Double.NaN, Double.NaN, DEFAULT_TEXT_SP);
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            if (!Double.isNaN(warnFrom)) o.put("warnFrom", warnFrom);
            if (!Double.isNaN(alarmFrom)) o.put("alarmFrom", alarmFrom);
            o.put("textSizeSp", textSizeSp);
            return o;
        }

        public static TileWidgetConfig fromJson(JSONObject o) throws JSONException {
            double warnFrom = o.optDouble("warnFrom", Double.NaN);
            double alarmFrom = o.optDouble("alarmFrom", Double.NaN);
            // Klemmen im Konstruktor (10–48 sp)
            int textSizeSp = o.optInt("textSizeSp", DEFAULT_TEXT_SP);
            return new TileWidgetConfig(warnFrom, alarmFrom, textSizeSp);
        }

    }

    // ---------- GRAPH_OVERLAY Config ----------
    /**
     * Verlauf einer PID (die PID-Referenz des Widgets). Mehrere Kurven in einem Widget, Gitter- und Legendenschalter
     * gab es nur im Modell, nicht in der Anzeige; {@code pids}, {@code showGrid} und {@code showLegend} werden beim
     * Import ignoriert. Der Typname bleibt für gespeicherte Layouts {@code GRAPH_OVERLAY}.
     */
    public static final class GraphOverlayConfig implements WidgetConfig {
        public final double min, max;      // Y-Achsenbereich (NaN = wie die GRAPH-Seite)

        public GraphOverlayConfig(double min, double max) {
            this.min = min;
            this.max = max;
        }

        public static GraphOverlayConfig createDefault() {
            return new GraphOverlayConfig(Double.NaN, Double.NaN);
        }

        /**
         * Y-Bereich aus den eigenen Werten, wo gesetzt, sonst den Standardwerten. Liegt das so aufgelöste Max nicht
         * über dem Min (z. B. nur Y-Min über dem Standard-Max), gelten beide Standardwerte.
         * @return {min, max}
         */
        public double[] range(double defaultMin, double defaultMax) {
            if (!rangeValid(defaultMin, defaultMax)) return new double[] {defaultMin, defaultMax};
            return new double[] {resolvedMin(defaultMin), resolvedMax(defaultMax)};
        }

        /** true, wenn das aufgelöste Max über dem aufgelösten Min liegt (Prüfung im Editor). */
        public boolean rangeValid(double defaultMin, double defaultMax) {
            return resolvedMax(defaultMax) > resolvedMin(defaultMin);
        }

        private double resolvedMin(double defaultMin) {
            return Double.isNaN(min) || Double.isInfinite(min) ? defaultMin : min;
        }

        private double resolvedMax(double defaultMax) {
            return Double.isNaN(max) || Double.isInfinite(max) ? defaultMax : max;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            if (!Double.isNaN(min)) o.put("min", min);
            if (!Double.isNaN(max)) o.put("max", max);
            return o;
        }

        public static GraphOverlayConfig fromJson(JSONObject o) throws JSONException {
            return new GraphOverlayConfig(o.optDouble("min", Double.NaN), o.optDouble("max", Double.NaN));
        }

    }
}
