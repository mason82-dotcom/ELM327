package de.roman.obddashboard.custom;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import de.roman.obddashboard.Palette;
import de.roman.obddashboard.TrendSpec;

import java.util.ArrayList;
import java.util.List;

/**
 * Editor für benutzerdefinierte Dashboard-Layouts (LIVE-Reiter), erreichbar über INFO → LAYOUT. Jede Änderung wird
 * sofort gespeichert; „LIVE-Seite“ schaltet zwischen eigenem Layout und Standardansicht. Liest und sendet nichts am
 * Adapter – die Widgets zeigen nur, was die Sitzung ohnehin pollt.
 */
public final class CustomDashboardActivity extends Activity {

    private static final String EXTRA_LAYOUT_ID = "layout_id";
    private DashboardManager manager;
    private DashboardLayout currentLayout;
    private LinearLayout widgetContainer;
    private TextView titleView;
    private Button liveBtn, exportBtn, importBtn, deleteBtn, backBtn;

    /** Editor für das aktive Layout öffnen. */
    public static void start(Activity from) {
        from.startActivity(new Intent(from, CustomDashboardActivity.class));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        manager = new DashboardManager(this);
        String layoutId = getIntent().getStringExtra(EXTRA_LAYOUT_ID);
        currentLayout = layoutId != null ? manager.findById(layoutId) : manager.getActive();
        if (currentLayout == null) currentLayout = manager.getActive();

        buildUi();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(12));
        scroll.setBackgroundColor(Palette.BG);
        scroll.setFitsSystemWindows(true);

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        backBtn = button("ZURÜCK", v -> finish());
        titleView = new TextView(this);
        titleView.setText(currentLayout.name);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        titleView.setTextColor(Palette.LIGHT);
        titleView.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.setMargins(dp(12), 0, dp(12), 0);
        header.addView(backBtn, new LinearLayout.LayoutParams(dp(110), dp(48)));
        header.addView(titleView, titleLp);
        root.addView(header);

        // Toolbar
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        liveBtn = button(liveText(), v -> toggleLive());
        exportBtn = button("EXPORT", v -> exportLayout());
        importBtn = button("IMPORT", v -> importLayout());
        deleteBtn = button("LÖSCHEN", v -> confirmDelete());
        deleteBtn.setBackground(buttonBackground(Palette.ALARM, false));
        toolbar.addView(liveBtn, weighted());
        toolbar.addView(exportBtn, weighted());
        toolbar.addView(importBtn, weighted());
        toolbar.addView(deleteBtn, weighted());
        root.addView(toolbar);

        // Widget-Liste
        widgetContainer = new LinearLayout(this);
        widgetContainer.setOrientation(LinearLayout.VERTICAL);
        widgetContainer.setPadding(0, dp(8), 0, 0);
        refreshWidgetList();
        root.addView(widgetContainer);

        // Add-Widget-Button
        Button addBtn = button("+ WIDGET HINZUFÜGEN", v -> showAddWidgetDialog());
        addBtn.setBackground(buttonBackground(Palette.CYAN, false));
        root.addView(addBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        scroll.addView(root);
        setContentView(scroll);
    }

    private void refreshWidgetList() {
        widgetContainer.removeAllViews();
        for (int i = 0; i < currentLayout.widgets.size(); i++) {
            widgetContainer.addView(buildWidgetRow(currentLayout.widgets.get(i), i));
        }
    }

    private View buildWidgetRow(DashboardLayout.Widget w, int index) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(cardBackground());
        row.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.setMargins(0, dp(4), 0, dp(4));
        row.setLayoutParams(rowLp);

        // Type badge
        TextView typeBadge = new TextView(this);
        typeBadge.setText(typeName(w.type));
        typeBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        typeBadge.setTextColor(Palette.CYAN);
        typeBadge.setPadding(dp(8), dp(4), dp(8), dp(4));
        typeBadge.setBackground(cardBackground());
        row.addView(typeBadge, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Title
        TextView title = new TextView(this);
        title.setText(w.title + "  (" + w.pidRef + ")");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTextColor(Palette.LIGHT);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.setMargins(dp(12), 0, dp(12), 0);
        row.addView(title, titleLp);

        // Grid position
        TextView grid = new TextView(this);
        grid.setText(String.format(java.util.Locale.GERMANY, "[%d,%d] %dx%d", w.gridX, w.gridY, w.gridW, w.gridH));
        grid.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        grid.setTextColor(Palette.MUTED);
        row.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Edit button
        Button editBtn = button("BEARBEITEN", v -> editWidget(index));
        editBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        editBtn.setMinHeight(dp(36));
        editBtn.setMinimumHeight(dp(36));
        row.addView(editBtn, new LinearLayout.LayoutParams(dp(100), dp(36)));

        // Delete button
        Button delBtn = button("ENTFERNEN", v -> removeWidget(index));
        delBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        delBtn.setMinHeight(dp(36));
        delBtn.setMinimumHeight(dp(36));
        delBtn.setBackground(buttonBackground(Palette.WARN, false));
        row.addView(delBtn, new LinearLayout.LayoutParams(dp(100), dp(36)));

        // Drag handle (optional - könnte man mit OnTouchListener implementieren)
        return row;
    }

    private void showAddWidgetDialog() {
        String[] types = {"Rundinstrument", "Kachel", "Verlauf"};
        new AlertDialog.Builder(this)
                .setTitle("Widget-Typ wählen")
                .setItems(types, (d, which) -> {
                    DashboardLayout.Widget.Type type = DashboardLayout.Widget.Type.values()[which];
                    showWidgetConfigDialog(type, -1);
                })
                .show();
    }

    private void editWidget(int index) {
        DashboardLayout.Widget w = currentLayout.widgets.get(index);
        showWidgetConfigDialog(w.type, index);
    }

    private void showWidgetConfigDialog(DashboardLayout.Widget.Type type, int editIndex) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(editIndex >= 0 ? "Widget bearbeiten" : "Widget hinzufügen");

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), dp(8));

        // Title
        EditText titleInput = input(editIndex >= 0 ? currentLayout.widgets.get(editIndex).title : "Neues Widget");
        titleInput.setHint("Titel");
        content.addView(label("Titel"));
        content.addView(titleInput);

        // PID (eine je Widget)
        EditText pidInput = input(editIndex >= 0 ? currentLayout.widgets.get(editIndex).pidRef : "0C");
        pidInput.setHint("PID als Hex (z. B. 0C)");
        pidInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        content.addView(label("PID-Referenz"));
        content.addView(pidInput);

        // Grid position
        LinearLayout gridRow = new LinearLayout(this);
        gridRow.setOrientation(LinearLayout.HORIZONTAL);
        EditText xInput = input(editIndex >= 0 ? String.valueOf(currentLayout.widgets.get(editIndex).gridX) : "0");
        xInput.setHint("X"); xInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText yInput = input(editIndex >= 0 ? String.valueOf(currentLayout.widgets.get(editIndex).gridY) : "0");
        yInput.setHint("Y"); yInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText wInput = input(editIndex >= 0 ? String.valueOf(currentLayout.widgets.get(editIndex).gridW) : "1");
        wInput.setHint("W"); wInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText hInput = input(editIndex >= 0 ? String.valueOf(currentLayout.widgets.get(editIndex).gridH) : "1");
        hInput.setHint("H"); hInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        gridRow.addView(label("X")); gridRow.addView(xInput, weighted());
        gridRow.addView(label("Y")); gridRow.addView(yInput, weighted());
        gridRow.addView(label("W")); gridRow.addView(wInput, weighted());
        gridRow.addView(label("H")); gridRow.addView(hInput, weighted());
        content.addView(label("Grid-Position (Spalte, Zeile, Breite, Höhe)"));
        content.addView(gridRow);

        // Type-specific config
        LinearLayout configContainer = new LinearLayout(this);
        configContainer.setOrientation(LinearLayout.VERTICAL);
        configContainer.setPadding(0, dp(8), 0, 0);
        DashboardLayout.WidgetConfig existing = editIndex >= 0 ? currentLayout.widgets.get(editIndex).config : null;
        ConfigInputs configInputs = buildConfigInputs(type, existing, configContainer);
        content.addView(configContainer);

        ScrollView contentScroll = new ScrollView(this);
        contentScroll.addView(content);
        builder.setView(contentScroll);
        builder.setPositiveButton(editIndex >= 0 ? "SPEICHERN" : "HINZUFÜGEN", (d, which) -> {
            String title = titleInput.getText().toString().trim();
            String pidRef = pidInput.getText().toString().trim().toUpperCase(java.util.Locale.ROOT);
            int gx = clamp(parseInt(xInput, 0), 0, DashboardLayout.GRID_MAX - 1);
            int gy = clamp(parseInt(yInput, 0), 0, DashboardLayout.GRID_MAX - 1);
            int gw = clamp(parseInt(wInput, 1), 1, DashboardLayout.GRID_MAX);
            int gh = clamp(parseInt(hInput, 1), 1, DashboardLayout.GRID_MAX);
            if (title.isEmpty() || pidRef.isEmpty()) {
                Toast.makeText(this, "Titel und PID-Referenz erforderlich – nicht übernommen", Toast.LENGTH_LONG).show();
                return;
            }
            if (pidRef.contains(",")) {
                Toast.makeText(this, "Nur eine PID je Widget – nicht übernommen", Toast.LENGTH_LONG).show();
                return;
            }
            if (DashboardLayout.knownPid(DashboardLayout.firstPid(pidRef)) == null) {
                Toast.makeText(this, "PID " + pidRef + " wird nicht live gelesen – nicht übernommen",
                        Toast.LENGTH_LONG).show();
                return;
            }
            String invalid = invalidInput(type, configInputs, pidRef);
            if (invalid != null) {
                Toast.makeText(this, invalid + " – nicht übernommen", Toast.LENGTH_LONG).show();
                return;
            }
            DashboardLayout.WidgetConfig config = parseConfig(type, configInputs);
            DashboardLayout.Widget widget = new DashboardLayout.Widget(type, title, pidRef, gx, gy, gw, gh, config);
            if (editIndex >= 0) {
                currentLayout.widgets.set(editIndex, widget);
            } else {
                currentLayout.widgets.add(widget);
            }
            persist();
            refreshWidgetList();
        });
        builder.setNegativeButton("ABBRECHEN", null);
        builder.show();
    }

    /** Eingabefelder der Typ-Einstellungen; Schalter-Zustände liegen in {@code flags} (vorher gingen sie verloren). */
    private static final class ConfigInputs {
        final List<EditText> fields = new ArrayList<>();
        final boolean[] flags = new boolean[1];
    }

    private ConfigInputs buildConfigInputs(DashboardLayout.Widget.Type type, DashboardLayout.WidgetConfig existing,
            LinearLayout container) {
        ConfigInputs in = new ConfigInputs();
        if (type == DashboardLayout.Widget.Type.GAUGE) {
            DashboardLayout.GaugeWidgetConfig cfg = existing instanceof DashboardLayout.GaugeWidgetConfig
                    ? (DashboardLayout.GaugeWidgetConfig) existing
                    : DashboardLayout.GaugeWidgetConfig.createDefault(0x0C);
            EditText decInput = input(String.valueOf(cfg.decimals));
            decInput.setHint("Dezimalstellen");
            decInput.setInputType(InputType.TYPE_CLASS_NUMBER);
            EditText warnInput = input(number(cfg.warnFrom));
            warnInput.setHint("leer = Standardskala");
            EditText alarmInput = input(number(cfg.alarmFrom));
            alarmInput.setHint("leer = Standardskala");
            in.flags[0] = cfg.showBadge;
            Button badgeToggle = new Button(this);
            badgeToggle.setText(in.flags[0] ? "Gang-Anzeige: AN" : "Gang-Anzeige: AUS");
            badgeToggle.setOnClickListener(v -> {
                in.flags[0] = !in.flags[0];
                badgeToggle.setText(in.flags[0] ? "Gang-Anzeige: AN" : "Gang-Anzeige: AUS");
            });
            container.addView(label("Rundinstrument nur für Drehzahl (0C), Tempo (0D) und Kühlmittel (05); andere PIDs "
                    + "erscheinen als Kachel."));
            container.addView(label("Dezimalstellen")); container.addView(decInput);
            container.addView(label("Warnbereich ab")); container.addView(warnInput);
            container.addView(label("Alarmbereich ab")); container.addView(alarmInput);
            container.addView(label("Gang-Anzeige (nur Drehzahl)")); container.addView(badgeToggle);
            in.fields.add(decInput); in.fields.add(warnInput); in.fields.add(alarmInput);
        } else if (type == DashboardLayout.Widget.Type.TILE) {
            DashboardLayout.TileWidgetConfig cfg = existing instanceof DashboardLayout.TileWidgetConfig
                    ? (DashboardLayout.TileWidgetConfig) existing
                    : DashboardLayout.TileWidgetConfig.createDefault();
            // Die Kachel zeigt den Text der Sitzung (Wert mit Einheit); einstellbar sind Schriftgröße und Farbe ab
            // einer Warn-/Alarmschwelle (wie die Zonen der Rundinstrumente).
            EditText sizeInput = input(String.valueOf(cfg.textSizeSp));
            sizeInput.setHint("Textgröße (sp)");
            sizeInput.setInputType(InputType.TYPE_CLASS_NUMBER);
            EditText warnInput = input(number(cfg.warnFrom));
            warnInput.setHint("leer = keine Warnfarbe");
            EditText alarmInput = input(number(cfg.alarmFrom));
            alarmInput.setHint("leer = keine Alarmfarbe");
            container.addView(label("Textgröße (sp, 10–48)")); container.addView(sizeInput);
            container.addView(label("Warnfarbe ab")); container.addView(warnInput);
            container.addView(label("Alarmfarbe ab")); container.addView(alarmInput);
            in.fields.add(sizeInput); in.fields.add(warnInput); in.fields.add(alarmInput);
        } else {
            DashboardLayout.GraphOverlayConfig cfg = existing instanceof DashboardLayout.GraphOverlayConfig
                    ? (DashboardLayout.GraphOverlayConfig) existing
                    : DashboardLayout.GraphOverlayConfig.createDefault();
            EditText minInput = input(number(cfg.min));
            minInput.setHint("leer = wie GRAPH-Seite");
            EditText maxInput = input(number(cfg.max));
            maxInput.setHint("leer = wie GRAPH-Seite");
            container.addView(label("Verlauf einer PID (Drehzahl, Tempo, Kühlmittel, Last oder Trims)"));
            container.addView(label("Y-Min")); container.addView(minInput);
            container.addView(label("Y-Max")); container.addView(maxInput);
            in.fields.add(minInput); in.fields.add(maxInput);
        }
        return in;
    }

    private static String number(double v) {
        return Double.isNaN(v) ? "" : String.valueOf(v).replace('.', ',');
    }

    /** Zahl aus einem Feld (Komma oder Punkt); leer oder ungültig = NaN. */
    private static double decimal(EditText e) {
        String t = e.getText().toString().trim().replace(',', '.');
        if (t.isEmpty()) return Double.NaN;
        try {
            return Double.parseDouble(t);
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    /** Feld mit Text, der keine Zahl ist (leer ist erlaubt). */
    private static boolean notANumber(EditText e) {
        return !e.getText().toString().trim().isEmpty() && Double.isNaN(decimal(e));
    }

    /** Grund, die Eingabe abzuweisen, oder null. */
    private static String invalidInput(DashboardLayout.Widget.Type type, ConfigInputs in, String pidRef) {
        List<EditText> f = in.fields;
        int firstNumber = type == DashboardLayout.Widget.Type.GRAPH_OVERLAY ? 0 : 1;
        for (int i = firstNumber; i < f.size(); i++) {
            if (notANumber(f.get(i))) return "Ungültige Zahl „" + f.get(i).getText().toString().trim() + "“";
        }
        if (type == DashboardLayout.Widget.Type.GRAPH_OVERLAY) {
            TrendSpec spec = TrendSpec.of(DashboardLayout.firstPid(pidRef));
            DashboardLayout.GraphOverlayConfig cfg = new DashboardLayout.GraphOverlayConfig(decimal(f.get(0)),
                    decimal(f.get(1)));
            if (!cfg.rangeValid(spec.min, spec.max)) {
                return "Y-Max muss über Y-Min liegen (Standard " + number(spec.min) + " bis " + number(spec.max) + ")";
            }
        }
        return null;
    }

    private DashboardLayout.WidgetConfig parseConfig(DashboardLayout.Widget.Type type, ConfigInputs in) {
        List<EditText> f = in.fields;
        if (type == DashboardLayout.Widget.Type.GAUGE) {
            // Dezimalstellen klemmt der Konstruktor auf 0–3
            return new DashboardLayout.GaugeWidgetConfig(parseInt(f.get(0), 0),
                    decimal(f.get(1)), decimal(f.get(2)), in.flags[0]);
        }
        if (type == DashboardLayout.Widget.Type.TILE) {
            // Schriftgröße klemmt der Konstruktor auf 10–48 sp
            return new DashboardLayout.TileWidgetConfig(decimal(f.get(1)), decimal(f.get(2)), parseInt(f.get(0), 18));
        }
        return new DashboardLayout.GraphOverlayConfig(decimal(f.get(0)), decimal(f.get(1)));
    }

    private void removeWidget(int index) {
        new AlertDialog.Builder(this)
                .setTitle("Widget entfernen")
                .setMessage("Widget \"" + currentLayout.widgets.get(index).title + "\" wirklich löschen?")
                .setPositiveButton("LÖSCHEN", (d, w) -> {
                    currentLayout.widgets.remove(index);
                    persist();
                    refreshWidgetList();
                })
                .setNegativeButton("ABBRECHEN", null)
                .show();
    }

    /** Jede Änderung sofort speichern (vorher gingen Änderungen ohne „SPEICHERN“ beim Zurück verloren). */
    private void persist() {
        manager.update(currentLayout);
    }

    private String liveText() {
        return manager.isLiveEnabled() ? "LIVE: EIGENES" : "LIVE: STANDARD";
    }

    /** LIVE-Seite zwischen diesem Layout und der Standardansicht umschalten. */
    private void toggleLive() {
        boolean on = !manager.isLiveEnabled();
        if (on) manager.setActive(currentLayout.id);
        manager.setLiveEnabled(on);
        liveBtn.setText(liveText());
        Toast.makeText(this, on ? "LIVE-Seite zeigt „" + currentLayout.name + "“" : "LIVE-Seite zeigt die Standardansicht",
                Toast.LENGTH_SHORT).show();
    }

    private static String typeName(DashboardLayout.Widget.Type type) {
        switch (type) {
            case GAUGE: return "Instrument";
            case TILE: return "Kachel";
            default: return "Verlauf";
        }
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private void exportLayout() {
        String json = manager.exportLayout(currentLayout.id);
        if (json == null) { Toast.makeText(this, "Export fehlgeschlagen", Toast.LENGTH_SHORT).show(); return; }
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm == null) { Toast.makeText(this, "Zwischenablage nicht verfügbar", Toast.LENGTH_SHORT).show(); return; }
        cm.setPrimaryClip(ClipData.newPlainText("Dashboard-Layout", json));
        Toast.makeText(this, "JSON in Zwischenablage kopiert", Toast.LENGTH_SHORT).show();
    }

    private void importLayout() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Layout importieren (JSON)");
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setHint("JSON hier einfügen …");
        input.setMinLines(10);
        builder.setView(input);
        builder.setPositiveButton("IMPORTIEREN", (d, w) -> {
            String json = input.getText().toString().trim();
            DashboardLayout imported;
            try {
                imported = manager.importLayout(json);
            } catch (DashboardManager.ImportException e) {
                Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
                return;
            }
            manager.setActive(imported.id);
            Intent intent = new Intent(this, CustomDashboardActivity.class);
            intent.putExtra(EXTRA_LAYOUT_ID, imported.id);
            startActivity(intent);
            finish();
        });
        builder.setNegativeButton("ABBRECHEN", null);
        builder.show();
    }

    private void confirmDelete() {
        if (manager.getAll().size() <= 1) {
            Toast.makeText(this, "Mindestens ein Layout muss erhalten bleiben", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Layout löschen")
                .setMessage("\"" + currentLayout.name + "\" wirklich unwiderruflich löschen?")
                .setPositiveButton("LÖSCHEN", (d, w) -> {
                    manager.delete(currentLayout.id);
                    Toast.makeText(this, "Gelöscht", Toast.LENGTH_SHORT).show();
                    finish();
                })
                .setNegativeButton("ABBRECHEN", null)
                .show();
    }

    // ------------------------------------------------------------------ Helpers

    private TextView label(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTextColor(Palette.MUTED);
        t.setPadding(0, dp(8), 0, dp(2));
        return t;
    }

    private EditText input(String value) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setTextColor(Palette.LIGHT);
        e.setHintTextColor(Palette.MUTED);
        e.setBackground(cardBackground());
        e.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        e.setLayoutParams(lp);
        return e;
    }

    private Button button(String label, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Palette.LIGHT);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(null, android.graphics.Typeface.BOLD);
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setBackground(buttonBackground(Palette.BUTTON, false));
        b.setStateListAnimator(null);
        b.setOnClickListener(click);
        return b;
    }

    private LinearLayout.LayoutParams weighted() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        return lp;
    }

    private GradientDrawable cardBackground() {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(Palette.CARD);
        d.setCornerRadius(dp(8));
        d.setStroke(dp(1), Palette.BORDER);
        return d;
    }

    private GradientDrawable buttonBackground(int color, boolean selected) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(8));
        d.setStroke(dp(selected ? 2 : 1), selected ? Palette.CYAN : Palette.BORDER);
        return d;
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private int parseInt(EditText e, int def) {
        try { return Integer.parseInt(e.getText().toString().trim()); } catch (NumberFormatException ex) { return def; }
    }
}