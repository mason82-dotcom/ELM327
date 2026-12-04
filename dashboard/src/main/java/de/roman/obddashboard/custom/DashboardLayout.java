package de.roman.obddashboard.custom;

import android.os.Parcel;
import android.os.Parcelable;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Ein benutzerdefiniertes Dashboard-Layout: Liste von Widgets (Instrumente, Graphen, Text-Kacheln).
 * Serialisierbar als JSON für Import/Export und SharedPreferences.
 */
public final class DashboardLayout implements Parcelable {

    public static final String PREFS_KEY = "custom_dashboard_layout";
    public static final String PREFS_KEY_ACTIVE = "custom_dashboard_active";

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

    /** Erzeugt ein leeres Layout mit Standard-Widgets. */
    public static DashboardLayout createDefault(String id, String name) {
        List<Widget> w = new ArrayList<>();
        // Drei Standard-Instrumente wie im Original: Drehzahl, Tempo, Kühlmittel
        w.add(new Widget(Widget.Type.GAUGE, "RPM", "0C", 0, 0, 1, 1,
                GaugeWidgetConfig.createDefault(0x0C)));
        w.add(new Widget(Widget.Type.GAUGE, "SPEED", "0D", 1, 0, 1, 1,
                GaugeWidgetConfig.createDefault(0x0D)));
        w.add(new Widget(Widget.Type.GAUGE, "COOLANT", "05", 2, 0, 1, 1,
                GaugeWidgetConfig.createDefault(0x05)));
        // Ein Graph-Overlay unten
        w.add(new Widget(Widget.Type.GRAPH_OVERLAY, "GRAPH", "0C,0D,05", 0, 1, 3, 1,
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

    @Override public int describeContents() { return 0; }

    @Override public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeString(id);
        dest.writeString(name);
        dest.writeInt(version);
        dest.writeTypedList(widgets);
    }

    public static final Creator<DashboardLayout> CREATOR = new Creator<>() {
        @Override public DashboardLayout createFromParcel(Parcel in) {
            return new DashboardLayout(in.readString(), in.readString(),
                    in.createTypedArrayList(Widget.CREATOR), in.readInt());
        }
        @Override public DashboardLayout[] newArray(int size) { return new DashboardLayout[size]; }
    };

    // ------------------------------------------------------------------ Widget

    /** Widget-Typ: GAUGE (Rundinstrument), TILE (Text-Kachel), GRAPH_OVERLAY (Mehrfach-Graph). */
    public enum Type { GAUGE, TILE, GRAPH_OVERLAY }

    public static final class Widget implements Parcelable {
        public final Type type;
        public final String title;           // Anzeigename
        public final String pidRef;          // PID(s) als Komma-getrennte Hex-Strings (z. B. "0C" oder "06,07,08,09")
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

        public static Widget fromJson(JSONObject o) throws JSONException {
            Type type = Type.valueOf(o.getString("type"));
            String title = o.getString("title");
            String pidRef = o.getString("pidRef");
            int gridX = o.getInt("gridX");
            int gridY = o.getInt("gridY");
            int gridW = o.getInt("gridW");
            int gridH = o.getInt("gridH");
            WidgetConfig config = null;
            if (o.has("config")) config = WidgetConfig.fromJson(type, o.getJSONObject("config"));
            return new Widget(type, title, pidRef, gridX, gridY, gridW, gridH, config);
        }

        @Override public int describeContents() { return 0; }

        @Override public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeString(type.name());
            dest.writeString(title);
            dest.writeString(pidRef);
            dest.writeInt(gridX);
            dest.writeInt(gridY);
            dest.writeInt(gridW);
            dest.writeInt(gridH);
            dest.writeParcelable(config, flags);
        }

        public static final Creator<Widget> CREATOR = new Creator<>() {
            @Override public Widget createFromParcel(Parcel in) {
                Type type = Type.valueOf(in.readString());
                String title = in.readString();
                String pidRef = in.readString();
                int gridX = in.readInt();
                int gridY = in.readInt();
                int gridW = in.readInt();
                int gridH = in.readInt();
                WidgetConfig config = in.readParcelable(WidgetConfig.class.getClassLoader());
                return new Widget(type, title, pidRef, gridX, gridY, gridW, gridH, config);
            }
            @Override public Widget[] newArray(int size) { return new Widget[size]; }
        };
    }

    // ------------------------------------------------------------------ WidgetConfig (Base + Subtypes)

    public interface WidgetConfig extends Parcelable {
        JSONObject toJson() throws JSONException;
        static WidgetConfig fromJson(Type type, JSONObject o) throws JSONException {
            return switch (type) {
                case GAUGE -> GaugeWidgetConfig.fromJson(o);
                case TILE -> TileWidgetConfig.fromJson(o);
                case GRAPH_OVERLAY -> GraphOverlayConfig.fromJson(o);
            };
        }
    }

    // ---------- GAUGE Config ----------
    public static final class GaugeWidgetConfig implements WidgetConfig {
        public final int decimals;
        public final double warnFrom;    // NaN = nicht gesetzt
        public final double alarmFrom;   // NaN = nicht gesetzt
        public final boolean showBadge;  // Gang-Anzeige oben im Bogen (nur bei RPM)

        public GaugeWidgetConfig(int decimals, double warnFrom, double alarmFrom, boolean showBadge) {
            this.decimals = decimals;
            this.warnFrom = warnFrom;
            this.alarmFrom = alarmFrom;
            this.showBadge = showBadge;
        }

        public static GaugeWidgetConfig createDefault(int pid) {
            // Warn-/Alarmbereiche aus GaugeScale übernehmen
            double warn = Double.NaN, alarm = Double.NaN;
            int dec = 0;
            boolean badge = false;
            if (pid == 0x0C) { dec = 0; warn = 5500; alarm = 6500; badge = true; }
            else if (pid == 0x0D) { dec = 0; warn = 180; alarm = 220; }
            else if (pid == 0x05) { dec = 0; warn = 105; alarm = 115; }
            else if (pid == 0x04) { dec = 1; warn = 90; alarm = 100; }
            else if (pid == 0x10) { dec = 2; }
            else if (pid == 0x0B) { dec = 0; }
            else if (pid == 0x42) { dec = 3; warn = 11.5; alarm = 15.5; }
            else if (pid == 0x44) { dec = 3; }
            else if (pid == 0x06 || pid == 0x07 || pid == 0x08 || pid == 0x09) { dec = 1; warn = 15; alarm = 25; }
            return new GaugeWidgetConfig(dec, warn, alarm, badge);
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
            int decimals = o.getInt("decimals");
            double warnFrom = o.optDouble("warnFrom", Double.NaN);
            double alarmFrom = o.optDouble("alarmFrom", Double.NaN);
            boolean showBadge = o.optBoolean("showBadge", false);
            return new GaugeWidgetConfig(decimals, warnFrom, alarmFrom, showBadge);
        }

        @Override public int describeContents() { return 0; }
        @Override public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeInt(decimals);
            dest.writeDouble(warnFrom);
            dest.writeDouble(alarmFrom);
            dest.writeByte((byte) (showBadge ? 1 : 0));
        }
        public static final Creator<GaugeWidgetConfig> CREATOR = new Creator<>() {
            @Override public GaugeWidgetConfig createFromParcel(Parcel in) {
                return new GaugeWidgetConfig(in.readInt(), in.readDouble(), in.readDouble(), in.readByte() == 1);
            }
            @Override public GaugeWidgetConfig[] newArray(int size) { return new GaugeWidgetConfig[size]; }
        };
    }

    // ---------- TILE Config ----------
    public static final class TileWidgetConfig implements WidgetConfig {
        public final int decimals;
        public final String prefix;   // Vor dem Wert (z. B. "λ ")
        public final String suffix;   // Nach dem Wert (Einheit)
        public final double warnFrom;
        public final double alarmFrom;
        public final int textSizeSp;

        public TileWidgetConfig(int decimals, String prefix, String suffix,
                                double warnFrom, double alarmFrom, int textSizeSp) {
            this.decimals = decimals;
            this.prefix = prefix;
            this.suffix = suffix;
            this.warnFrom = warnFrom;
            this.alarmFrom = alarmFrom;
            this.textSizeSp = textSizeSp;
        }

        public static TileWidgetConfig createDefault(int pid) {
            String suffix = "";
            int dec = 0;
            if (pid == 0x44) { suffix = " λ"; dec = 3; }
            else if (pid == 0x05 || pid == 0x0F || pid == 0x46) { suffix = " °C"; dec = 0; }
            else if (pid == 0x04 || pid == 0x11) { suffix = " %"; dec = 1; }
            else if (pid == 0x10) { suffix = " g/s"; dec = 2; }
            else if (pid == 0x0B || pid == 0x33) { suffix = " kPa"; dec = 0; }
            else if (pid == 0x42) { suffix = " V"; dec = 3; }
            else if (pid == 0x0C) { suffix = " U/min"; dec = 0; }
            else if (pid == 0x0D) { suffix = " km/h"; dec = 0; }
            else if (pid == 0x06 || pid == 0x07 || pid == 0x08 || pid == 0x09) { suffix = " %"; dec = 1; }
            return new TileWidgetConfig(dec, "", suffix, Double.NaN, Double.NaN, 18);
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("decimals", decimals);
            o.put("prefix", prefix);
            o.put("suffix", suffix);
            if (!Double.isNaN(warnFrom)) o.put("warnFrom", warnFrom);
            if (!Double.isNaN(alarmFrom)) o.put("alarmFrom", alarmFrom);
            o.put("textSizeSp", textSizeSp);
            return o;
        }

        public static TileWidgetConfig fromJson(JSONObject o) throws JSONException {
            int decimals = o.getInt("decimals");
            String prefix = o.optString("prefix", "");
            String suffix = o.optString("suffix", "");
            double warnFrom = o.optDouble("warnFrom", Double.NaN);
            double alarmFrom = o.optDouble("alarmFrom", Double.NaN);
            int textSizeSp = o.optInt("textSizeSp", 18);
            return new TileWidgetConfig(decimals, prefix, suffix, warnFrom, alarmFrom, textSizeSp);
        }

        @Override public int describeContents() { return 0; }
        @Override public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeInt(decimals);
            dest.writeString(prefix);
            dest.writeString(suffix);
            dest.writeDouble(warnFrom);
            dest.writeDouble(alarmFrom);
            dest.writeInt(textSizeSp);
        }
        public static final Creator<TileWidgetConfig> CREATOR = new Creator<>() {
            @Override public TileWidgetConfig createFromParcel(Parcel in) {
                return new TileWidgetConfig(in.readInt(), in.readString(), in.readString(),
                        in.readDouble(), in.readDouble(), in.readInt());
            }
            @Override public TileWidgetConfig[] newArray(int size) { return new TileWidgetConfig[size]; }
        };
    }

    // ---------- GRAPH_OVERLAY Config ----------
    public static final class GraphOverlayConfig implements WidgetConfig {
        public final String[] pids;        // PIDs für die Überlagerung (Hex-Strings)
        public final double min, max;      // Y-Achsenbereich (NaN = auto aus GaugeScale)
        public final boolean showGrid;
        public final boolean showLegend;

        public GraphOverlayConfig(String[] pids, double min, double max,
                                  boolean showGrid, boolean showLegend) {
            this.pids = pids;
            this.min = min;
            this.max = max;
            this.showGrid = showGrid;
            this.showLegend = showLegend;
        }

        public static GraphOverlayConfig createDefault() {
            return new GraphOverlayConfig(new String[]{"0C", "0D", "05"},
                    Double.NaN, Double.NaN, true, true);
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            JSONArray arr = new JSONArray();
            for (String p : pids) arr.put(p);
            o.put("pids", arr);
            if (!Double.isNaN(min)) o.put("min", min);
            if (!Double.isNaN(max)) o.put("max", max);
            o.put("showGrid", showGrid);
            o.put("showLegend", showLegend);
            return o;
        }

        public static GraphOverlayConfig fromJson(JSONObject o) throws JSONException {
            JSONArray arr = o.getJSONArray("pids");
            String[] pids = new String[arr.length()];
            for (int i = 0; i < arr.length(); i++) pids[i] = arr.getString(i);
            double min = o.optDouble("min", Double.NaN);
            double max = o.optDouble("max", Double.NaN);
            boolean showGrid = o.optBoolean("showGrid", true);
            boolean showLegend = o.optBoolean("showLegend", true);
            return new GraphOverlayConfig(pids, min, max, showGrid, showLegend);
        }

        @Override public int describeContents() { return 0; }
        @Override public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeStringArray(pids);
            dest.writeDouble(min);
            dest.writeDouble(max);
            dest.writeByte((byte) (showGrid ? 1 : 0));
            dest.writeByte((byte) (showLegend ? 1 : 0));
        }
        public static final Creator<GraphOverlayConfig> CREATOR = new Creator<>() {
            @Override public GraphOverlayConfig createFromParcel(Parcel in) {
                return new GraphOverlayConfig(in.createStringArray(), in.readDouble(), in.readDouble(),
                        in.readByte() == 1, in.readByte() == 1);
            }
            @Override public GraphOverlayConfig[] newArray(int size) { return new GraphOverlayConfig[size]; }
        };
    }
}