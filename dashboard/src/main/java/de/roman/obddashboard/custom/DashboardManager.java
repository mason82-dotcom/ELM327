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
    /** Rohtexte gespeicherter Layouts, die sich nicht lesen ließen (JSON-Liste von Strings); wird nie überschrieben. */
    private static final String KEY_BROKEN = "layouts_broken_json";
    /** Ob die LIVE-Seite das aktive Layout zeigt; ausgeliefert aus, damit die gewohnte Ansicht bleibt. */
    private static final String KEY_LIVE_ENABLED = "live_enabled";

    private final SharedPreferences prefs;
    private List<DashboardLayout> layouts = new ArrayList<>();
    private String activeLayoutId = null;

    /**
     * Prefs-Datei im Hintergrund vorladen (ANR-Vorsorge beim Kaltstart): {@code getSharedPreferences} liest die Datei
     * in einem eigenen Thread; erst der erste Lesezugriff wartet darauf. Früh in onCreate aufrufen, ohne zu lesen.
     */
    public static void preload(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public DashboardManager(Context context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        load();
        ensureDefaults();
    }

    /**
     * Lädt alle Layouts aus SharedPreferences, jeden Eintrag einzeln. Kaputte Einträge (z. B. unbekannter Widget-Typ
     * aus einer neueren Version) werden übersprungen, protokolliert und als Rohtext unter {@link #KEY_BROKEN}
     * gesichert, bevor irgendetwas gespeichert wird – so überschreibt {@link #save()} nie Daten, die nur nicht gelesen
     * werden konnten (Review PR #71).
     */
    private void load() {
        String json = prefs.getString(KEY_LAYOUTS, null);
        activeLayoutId = prefs.getString(KEY_ACTIVE_ID, null);
        if (json == null) return;
        List<String> raw = new ArrayList<>();
        try {
            org.json.JSONArray arr = new org.json.JSONArray(json);
            for (int i = 0; i < arr.length(); i++) raw.add(String.valueOf(arr.opt(i)));
        } catch (JSONException e) {
            // Ganze Liste unlesbar: komplett sichern, danach legt ensureDefaults() das Standard-Layout an
            Log.e(TAG, "Layout-Liste unlesbar, Rohdaten gesichert", e);
            backupBroken(java.util.Collections.singletonList(json));
            return;
        }
        LayoutEntries.Result<DashboardLayout> r = LayoutEntries.parseEach(raw,
                entry -> DashboardLayout.fromJson(new org.json.JSONObject(entry)), msg -> Log.w(TAG, msg));
        layouts.addAll(r.parsed);
        if (!r.broken.isEmpty()) backupBroken(r.broken);
    }

    /** Kaputte Rohdaten unter eigenem Schlüssel sichern (ergänzt, entfernt nie etwas); save() berührt den Schlüssel nie. */
    private void backupBroken(List<String> broken) {
        List<String> existing = new ArrayList<>();
        String old = prefs.getString(KEY_BROKEN, null);
        if (old != null) {
            try {
                org.json.JSONArray arr = new org.json.JSONArray(old);
                for (int i = 0; i < arr.length(); i++) existing.add(arr.optString(i));
            } catch (JSONException e) {
                existing.add(old);
            }
        }
        org.json.JSONArray out = new org.json.JSONArray();
        for (String b : LayoutEntries.mergeBackup(existing, broken)) out.put(b);
        prefs.edit().putString(KEY_BROKEN, out.toString()).apply();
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

    /** Fehler beim Import mit Text für den Benutzer. */
    public static final class ImportException extends Exception {
        public ImportException(String userMessage, Throwable cause) {
            super(userMessage, cause);
        }
    }

    /**
     * Importiert ein Layout aus JSON-String. Unbekannte Felder werden ignoriert; ein unbekannter Widget-Typ oder
     * ungültiges JSON ergibt eine {@link ImportException} mit Text für den Benutzer (vorher Absturz des Editors).
     */
    public DashboardLayout importLayout(String json) throws ImportException {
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
        } catch (JSONException | RuntimeException e) {
            Log.e(TAG, "Import failed", e);
            throw new ImportException(DashboardLayout.importErrorText(e.getMessage()), e);
        }
    }
}
