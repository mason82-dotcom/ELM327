package de.roman.obddashboard.custom;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Verwaltet benutzerdefinierte Dashboard-Layouts: Speichern, Laden, Import/Export, Standard-Layouts.
 */
public final class DashboardManager {
    private static final String TAG = "DashboardManager";
    private static final String PREFS = "dashboard_custom";
    private static final String KEY_LAYOUTS = "layouts_json";
    private static final String KEY_ACTIVE_ID = "active_layout_id";
    /** Ob die LIVE-Seite das aktive Layout zeigt; ausgeliefert aus, damit die gewohnte Ansicht bleibt. */
    private static final String KEY_LIVE_ENABLED = "live_enabled";

    private final SharedPreferences prefs;
    private List<DashboardLayout> layouts = new ArrayList<>();
    private String activeLayoutId = null;

    public DashboardManager(Context context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        load();
        ensureDefaults();
    }

    /** Lädt alle Layouts aus SharedPreferences. */
    private void load() {
        String json = prefs.getString(KEY_LAYOUTS, null);
        activeLayoutId = prefs.getString(KEY_ACTIVE_ID, null);
        if (json == null) return;
        try {
            org.json.JSONArray arr = new org.json.JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                layouts.add(DashboardLayout.fromJson(arr.getJSONObject(i)));
            }
        } catch (JSONException e) {
            Log.e(TAG, "Failed to parse layouts", e);
        }
    }

    /** Speichert alle Layouts in SharedPreferences. */
    private void save() {
        try {
            org.json.JSONArray arr = new org.json.JSONArray();
            for (DashboardLayout l : layouts) arr.put(l.toJson());
            prefs.edit().putString(KEY_LAYOUTS, arr.toString())
                    .putString(KEY_ACTIVE_ID, activeLayoutId)
                    .apply();
        } catch (JSONException e) {
            Log.e(TAG, "Failed to serialize layouts", e);
        }
    }

    /** Stellt sicher, dass ein Standard-Layout existiert. */
    private void ensureDefaults() {
        if (layouts.isEmpty()) {
            DashboardLayout def = DashboardLayout.createDefault("default", "Standard");
            layouts.add(def);
            activeLayoutId = def.id;
            save();
        }
        if (activeLayoutId == null || findById(activeLayoutId) == null) {
            activeLayoutId = layouts.get(0).id;
            save();
        }
    }

    // ------------------------------------------------------------------ Public API

    public List<DashboardLayout> getAll() { return new ArrayList<>(layouts); }

    /** Layout für die LIVE-Seite: das aktive, wenn eingeschaltet und nicht leer; sonst null (Standardansicht). */
    public DashboardLayout liveLayout() {
        if (!isLiveEnabled()) return null;
        DashboardLayout l = getActive();
        return l.widgets.isEmpty() ? null : l;
    }

    public boolean isLiveEnabled() {
        return prefs.getBoolean(KEY_LIVE_ENABLED, false);
    }

    public void setLiveEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_LIVE_ENABLED, enabled).apply();
    }

    /** Vergleichswert eines Layouts (null = Standardansicht), um Änderungen nach dem Editor zu erkennen. */
    public static String fingerprint(DashboardLayout layout) {
        if (layout == null) return null;
        try {
            return layout.toJson().toString();
        } catch (JSONException e) {
            return layout.id;
        }
    }

    public DashboardLayout getActive() {
        return findById(activeLayoutId) != null ? findById(activeLayoutId) : layouts.get(0);
    }

    public void setActive(String layoutId) {
        if (findById(layoutId) != null) {
            activeLayoutId = layoutId;
            save();
        }
    }

    public DashboardLayout findById(String id) {
        for (DashboardLayout l : layouts) if (l.id.equals(id)) return l;
        return null;
    }

    /** Neues leeres Layout anlegen. */
    public DashboardLayout createNew(String name) {
        String id = UUID.randomUUID().toString();
        DashboardLayout layout = DashboardLayout.createDefault(id, name);
        layouts.add(layout);
        save();
        return layout;
    }

    /** Layout duplizieren. */
    public DashboardLayout duplicate(String sourceId, String newName) {
        DashboardLayout src = findById(sourceId);
        if (src == null) return null;
        String id = UUID.randomUUID().toString();
        // Deep copy via JSON
        try {
            org.json.JSONObject json = src.toJson();
            json.put("id", id);
            json.put("name", newName);
            DashboardLayout copy = DashboardLayout.fromJson(json);
            layouts.add(copy);
            save();
            return copy;
        } catch (JSONException e) {
            Log.e(TAG, "Duplicate failed", e);
            return null;
        }
    }

    /** Layout löschen (nicht das letzte). */
    public boolean delete(String id) {
        if (layouts.size() <= 1) return false;
        boolean removed = layouts.removeIf(l -> l.id.equals(id));
        if (removed && activeLayoutId != null && activeLayoutId.equals(id)) {
            activeLayoutId = layouts.get(0).id;
        }
        save();
        return removed;
    }

    /** Layout aktualisieren (nach Editor-Änderungen). */
    public void update(DashboardLayout layout) {
        for (int i = 0; i < layouts.size(); i++) {
            if (layouts.get(i).id.equals(layout.id)) {
                layouts.set(i, layout);
                save();
                return;
            }
        }
    }

    // ------------------------------------------------------------------ Import / Export

    /** Exportiert ein Layout als JSON-String (für Datei/Clipboard). */
    public String exportLayout(String layoutId) {
        DashboardLayout l = findById(layoutId);
        if (l == null) return null;
        try { return l.toJson().toString(2); } catch (JSONException e) { return null; }
    }

    /** Importiert ein Layout aus JSON-String. */
    public DashboardLayout importLayout(String json) {
        try {
            org.json.JSONObject o = new org.json.JSONObject(json);
            // Neue ID vergeben, falls Kollisionsrisiko
            String id = o.optString("id", UUID.randomUUID().toString());
            if (findById(id) != null) id = UUID.randomUUID().toString();
            o.put("id", id);
            DashboardLayout layout = DashboardLayout.fromJson(o);
            layouts.add(layout);
            save();
            return layout;
        } catch (JSONException e) {
            Log.e(TAG, "Import failed", e);
            return null;
        }
    }
}