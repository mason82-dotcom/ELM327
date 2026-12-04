package de.roman.obddashboard.custom;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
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

import de.roman.obddashboard.DashboardActivity;
import de.roman.obddashboard.Palette;
import de.roman.obddashboard.R;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Editor für benutzerdefinierte Dashboard-Layouts (LIVE-Reiter).
 * Erreichbar über DashboardActivity → INFO → PLAN → „Custom Dashboard Editor“.
 */
public final class CustomDashboardActivity extends Activity {

    private static final String EXTRA_LAYOUT_ID = "layout_id";
    private DashboardManager manager;
    private DashboardLayout currentLayout;
    private LinearLayout widgetContainer;
    private TextView titleView;
    private Button saveBtn, exportBtn, importBtn, deleteBtn, backBtn;

    public static void start(Activity from, String layoutId) {
        Intent i = new Intent(from, CustomDashboardActivity.class);
        i.putExtra(EXTRA_LAYOUT_ID, layoutId);
        from.startActivity(i);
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

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        backBtn = button("‹ ZURÜCK", v -> finish());
        titleView = new TextView(this);
        titleView.setText(currentLayout.name);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        titleView.setTextColor(Palette.LIGHT);
        titleView.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.setMargins(dp(12), 0, dp(12), 0);
        header.addView(backBtn, new LinearLayout.LayoutParams(dp(80), dp(48)));
        header.addView(titleView, titleLp);
        root.addView(header);

        // Toolbar
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        saveBtn = button("SPEICHERN", v -> saveLayout());
        exportBtn = button("EXPORT", v -> exportLayout());
        importBtn = button("IMPORT", v -> importLayout());
        deleteBtn = button("LÖSCHEN", v -> confirmDelete());
        deleteBtn.setBackground(buttonBackground(Palette.ALARM, false));
        toolbar.addView(saveBtn, weighted());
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
            final int index = i;
            DashboardLayout.Widget w = currentLayout.widgets.get(i);
            View row = buildWidgetRow(w, index);
            widgetContainer.addView(row);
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
        typeBadge.setText(w.type.name());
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
        String[] types = {"GAUGE (Rundinstrument)", "TILE (Text-Kachel)", "GRAPH_OVERLAY (Mehrfach-Graph)"};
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

        // PID(s)
        EditText pidInput = input(editIndex >= 0 ? currentLayout.widgets.get(editIndex).pidRef : "0C");
        pidInput.setHint("PID(s) als Hex, kommagetrennt (z. B. 0C oder 06,07,08,09)");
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
        buildConfigInputs(type, editIndex >= 0 ? currentLayout.widgets.get(editIndex).config : null, configContainer);
        content.addView(configContainer);

        builder.setView(content);
        builder.setPositiveButton(editIndex >= 0 ? "SPEICHERN" : "HINZUFÜGEN", (d, which) -> {
            String title = titleInput.getText().toString().trim();
            String pidRef = pidInput.getText().toString().trim().toUpperCase(java.util.Locale.GERMANY);
            int gx = parseInt(xInput, 0), gy = parseInt(yInput, 0);
            int gw = parseInt(wInput, 1), gh = parseInt(hInput, 1);
            DashboardLayout.WidgetConfig config = parseConfig(type, configContainer);
            if (title.isEmpty() || pidRef.isEmpty()) {
                Toast.makeText(this, "Titel und PID-Referenz erforderlich", Toast.LENGTH_SHORT).show();
                return;
            }
            DashboardLayout.Widget widget = new DashboardLayout.Widget(type, title, pidRef, gx, gy, gw, gh, config);
            if (editIndex >= 0) {
                currentLayout.widgets.set(editIndex, widget);
            } else {
                currentLayout.widgets.add(widget);
            }
            refreshWidgetList();
        });
        builder.setNegativeButton("ABBRECHEN", null);
        builder.show();
    }

    private void buildConfigInputs(DashboardLayout.Widget.Type type, DashboardLayout.WidgetConfig existing, LinearLayout container) {
        if (type == DashboardLayout.Widget.Type.GAUGE) {
            DashboardLayout.GaugeWidgetConfig cfg = (existing instanceof DashboardLayout.GaugeWidgetConfig)
                    ? (DashboardLayout.GaugeWidgetConfig) existing
                    : DashboardLayout.GaugeWidgetConfig.createDefault(0x0C);

            EditText decInput = input(String.valueOf(cfg.decimals));
            decInput.setHint("Dezimalstellen"); decInput.setInputType(InputType.TYPE_CLASS_NUMBER);
            EditText warnInput = input(Double.isNaN(cfg.warnFrom) ? "" : String.valueOf(cfg.warnFrom));
            warnInput.setHint("Warnbereich ab (leer = aus GaugeScale)");
            EditText alarmInput = input(Double.isNaN(cfg.alarmFrom) ? "" : String.valueOf(cfg.alarmFrom));
            alarmInput.setHint("Alarmberereich ab (leer = aus GaugeScale)");
            LinearLayout badgeRow = new LinearLayout(this);
            badgeRow.setOrientation(LinearLayout.HORIZONTAL);
            Button badgeToggle = new Button(this);
            badgeToggle.setText(cfg.showBadge ? "Gang-Anzeige: AN" : "Gang-Anzeige: AUS");
            badgeToggle.setOnClickListener(v -> {
                cfg.showBadge = !cfg.showBadge;
                badgeToggle.setText(cfg.showBadge ? "Gang-Anzeige: AN" : "Gang-Anzeige: AUS");
            });
            badgeRow.addView(badgeToggle);

            container.addView(label("Dezimalstellen")); container.addView(decInput);
            container.addView(label("Warnbereich ab")); container.addView(warnInput);
            container.addView(label("Alarmberereich ab")); container.addView(alarmInput);
            container.addView(label("Gang-Anzeige (nur RPM)")); container.addView(badgeRow);

            container.setTag(new Object[]{decInput, warnInput, alarmInput});
        }
        else if (type == DashboardLayout.Widget.Type.TILE) {
            DashboardLayout.TileWidgetConfig cfg = (existing instanceof DashboardLayout.TileWidgetConfig)
                    ? (DashboardLayout.TileWidgetConfig) existing
                    : DashboardLayout.TileWidgetConfig.createDefault(0x0C);

            EditText decInput = input(String.valueOf(cfg.decimals));
            decInput.setHint("Dezimalstellen"); decInput.setInputType(InputType.TYPE_CLASS_NUMBER);
            EditText prefixInput = input(cfg.prefix); prefixInput.setHint("Präfix (z. B. λ )");
            EditText suffixInput = input(cfg.suffix); suffixInput.setHint("Suffix/Einheit (z. B.  °C)");
            EditText warnInput = input(Double.isNaN(cfg.warnFrom) ? "" : String.valueOf(cfg.warnFrom));
            warnInput.setHint("Warnbereich ab");
            EditText alarmInput = input(Double.isNaN(cfg.alarmFrom) ? "" : String.valueOf(cfg.alarmFrom));
            alarmInput.setHint("Alarmberereich ab");
            EditText sizeInput = input(String.valueOf(cfg.textSizeSp));
            sizeInput.setHint("Textgröße (sp)"); sizeInput.setInputType(InputType.TYPE_CLASS_NUMBER);

            container.addView(label("Dezimalstellen")); container.addView(decInput);
            container.addView(label("Präfix")); container.addView(prefixInput);
            container.addView(label("Suffix/Einheit")); container.addView(suffixInput);
            container.addView(label("Warnbereich ab")); container.addView(warnInput);
            container.addView(label("Alarmberereich ab")); container.addView(alarmInput);
            container.addView(label("Textgröße (sp)")); container.addView(sizeInput);

            container.setTag(new Object[]{decInput, prefixInput, suffixInput, warnInput, alarmInput, sizeInput});
        }
        else if (type == DashboardLayout.Widget.Type.GRAPH_OVERLAY) {
            DashboardLayout.GraphOverlayConfig cfg = (existing instanceof DashboardLayout.GraphOverlayConfig)
                    ? (DashboardLayout.GraphOverlayConfig) existing
                    : DashboardLayout.GraphOverlayConfig.createDefault();

            EditText pidsInput = input(String.join(",", cfg.pids));
            pidsInput.setHint("PIDs kommagetrennt (z. B. 0C,0D,05)");
            EditText minInput = input(Double.isNaN(cfg.min) ? "" : String.valueOf(cfg.min));
            minInput.setHint("Y-Min (leer = auto)");
            EditText maxInput = input(Double.isNaN(cfg.max) ? "" : String.valueOf(cfg.max));
            maxInput.setHint("Y-Max (leer = auto)");
            LinearLayout gridRow = new LinearLayout(this);
            gridRow.setOrientation(LinearLayout.HORIZONTAL);
            Button gridToggle = new Button(this);
            gridToggle.setText(cfg.showGrid ? "Raster: AN" : "Raster: AUS");
            gridToggle.setOnClickListener(v -> { cfg.showGrid = !cfg.showGrid; gridToggle.setText(cfg.showGrid ? "Raster: AN" : "Raster: AUS"); });
            Button legendToggle = new Button(this);
            legendToggle.setText(cfg.showLegend ? "Legende: AN" : "Legende: AUS");
            legendToggle.setOnClickListener(v -> { cfg.showLegend = !cfg.showLegend; legendToggle.setText(cfg.showLegend ? "Legende: AN" : "Legende: AUS"); });
            gridRow.addView(gridToggle); gridRow.addView(legendToggle);

            container.addView(label("PIDs")); container.addView(pidsInput);
            container.addView(label("Y-Min")); container.addView(minInput);
            container.addView(label("Y-Max")); container.addView(maxInput);
            container.addView(label("Anzeige")); container.addView(gridRow);

            container.setTag(new Object[]{pidsInput, minInput, maxInput});
        }
    }

    private DashboardLayout.WidgetConfig parseConfig(DashboardLayout.Widget.Type type, LinearLayout container) {
        Object[] tags = (Object[]) container.getTag();
        if (tags == null) return null;
        try {
            if (type == DashboardLayout.Widget.Type.GAUGE) {
                EditText dec = (EditText) tags[0], warn = (EditText) tags[1], alarm = (EditText) tags[2];
                int decimals = parseInt(dec, 0);
                double w = warn.getText().toString().isEmpty() ? Double.NaN : Double.parseDouble(warn.getText().toString());
                double a = alarm.getText().toString().isEmpty() ? Double.NaN : Double.parseDouble(alarm.getText().toString());
                // showBadge wird direkt im Toggle-Button gespeichert
                return new DashboardLayout.GaugeWidgetConfig(decimals, w, a, false);
            }
            else if (type == DashboardLayout.Widget.Type.TILE) {
                EditText dec = (EditText) tags[0], pre = (EditText) tags[1], suf = (EditText) tags[2];
                EditText warn = (EditText) tags[3], alarm = (EditText) tags[4], size = (EditText) tags[5];
                int decimals = parseInt(dec, 0);
                double w = warn.getText().toString().isEmpty() ? Double.NaN : Double.parseDouble(warn.getText().toString());
                double a = alarm.getText().toString().isEmpty() ? Double.NaN : Double.parseDouble(alarm.getText().toString());
                return new DashboardLayout.TileWidgetConfig(decimals, pre.getText().toString(), suf.getText().toString(), w, a, parseInt(size, 18));
            }
            else if (type == DashboardLayout.Widget.Type.GRAPH_OVERLAY) {
                EditText pids = (EditText) tags[0], min = (EditText) tags[1], max = (EditText) tags[2];
                String[] pidArr = pids.getText().toString().split("\\s*,\\s*");
                double mn = min.getText().toString().isEmpty() ? Double.NaN : Double.parseDouble(min.getText().toString());
                double mx = max.getText().toString().isEmpty() ? Double.NaN : Double.parseDouble(max.getText().toString());
                return new DashboardLayout.GraphOverlayConfig(pidArr, mn, mx, true, true);
            }
        } catch (NumberFormatException ignored) {}
        return null;
    }

    private void removeWidget(int index) {
        new AlertDialog.Builder(this)
                .setTitle("Widget entfernen")
                .setMessage("Widget \"" + currentLayout.widgets.get(index).title + "\" wirklich löschen?")
                .setPositiveButton("LÖSCHEN", (d, w) -> {
                    currentLayout.widgets.remove(index);
                    refreshWidgetList();
                })
                .setNegativeButton("ABBRECHEN", null)
                .show();
    }

    private void saveLayout() {
        manager.update(currentLayout);
        Toast.makeText(this, "Layout gespeichert: " + currentLayout.name, Toast.LENGTH_SHORT).show();
        titleView.setText(currentLayout.name);
    }

    private void exportLayout() {
        String json = manager.exportLayout(currentLayout.id);
        if (json == null) { Toast.makeText(this, "Export fehlgeschlagen", Toast.LENGTH_SHORT).show(); return; }
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("Dashboard Layout", json));
        Toast.makeText(this, "JSON in Zwischenablage kopiert", Toast.LENGTH_SHORT).show();
    }

    private void importLayout() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Layout importieren (JSON)");
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setHint("JSON hier einfügen...");
        input.setMinLines(10);
        builder.setView(input);
        builder.setPositiveButton("IMPORTIEREN", (d, w) -> {
            String json = input.getText().toString().trim();
            DashboardLayout imported = manager.importLayout(json);
            if (imported != null) {
                manager.setActive(imported.id);
                Intent intent = new Intent(this, CustomDashboardActivity.class);
                intent.putExtra(EXTRA_LAYOUT_ID, imported.id);
                startActivity(intent);
                finish();
            } else {
                Toast.makeText(this, "Import fehlgeschlagen (ungültiges JSON)", Toast.LENGTH_LONG).show();
            }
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