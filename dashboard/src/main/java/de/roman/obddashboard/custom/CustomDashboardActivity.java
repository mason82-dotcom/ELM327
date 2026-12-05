package de.roman.obddashboard.custom;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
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
    private SwitchA11y liveSwitch;
    /** Ab dieser Breite (Radio quer, Tablet) Werkzeugleiste und Widget-Zeilen einzeilig, darunter zweizeilig. */
    private static final int WIDE_DP = 600;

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
        backBtn.setContentDescription("Zurück");
        backBtn.setMinWidth(dp(96));
        backBtn.setMinimumWidth(dp(96));
        titleView = new TextView(this);
        titleView.setText(currentLayout.name);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        titleView.setTextColor(Palette.LIGHT);
        titleView.setTypeface(null, android.graphics.Typeface.BOLD);
        if (Build.VERSION.SDK_INT >= 28) titleView.setAccessibilityHeading(true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.setMargins(dp(12), 0, dp(12), 0);
        // Breite nach Text (große Systemschrift), mindestens 96 dp
        header.addView(backBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        header.addView(titleView, titleLp);
        root.addView(header);

        // Werkzeugleiste: breit einzeilig, schmal (Telefon hochkant) zwei Zeilen à zwei Knöpfe; Texte brechen um statt
        // abgeschnitten zu werden
        boolean live = manager.isLiveEnabled();
        liveBtn = button(EditorTexts.liveLabel(live), v -> toggleLive());
        liveSwitch = SwitchA11y.attach(liveBtn, "Eigenes Layout auf der LIVE-Seite", live);
        exportBtn = button("EXPORT", v -> exportLayout());
        importBtn = button("IMPORT", v -> importLayout());
        deleteBtn = button("LÖSCHEN", v -> confirmDelete(), Palette.ALARM);
        if (wide()) {
            LinearLayout toolbar = toolbarRow();
            toolbar.addView(liveBtn, weighted());
            toolbar.addView(exportBtn, weighted());
            toolbar.addView(importBtn, weighted());
            toolbar.addView(deleteBtn, weighted());
            root.addView(toolbar);
        } else {
            LinearLayout first = toolbarRow();
            first.addView(liveBtn, weighted());
            first.addView(exportBtn, weighted());
            LinearLayout second = toolbarRow();
            second.addView(importBtn, weighted());
            second.addView(deleteBtn, weighted());
            root.addView(first);
            root.addView(second);
        }

        // Widget-Liste
        widgetContainer = new LinearLayout(this);
        widgetContainer.setOrientation(LinearLayout.VERTICAL);
        widgetContainer.setPadding(0, dp(8), 0, 0);
        refreshWidgetList();
        root.addView(widgetContainer);

        // Add-Widget-Button
        Button addBtn = button("+ WIDGET HINZUFÜGEN", v -> showAddWidgetDialog(), Palette.CYAN);
        addBtn.setContentDescription("Widget hinzufügen");
        addBtn.setMinHeight(dp(56));
        addBtn.setMinimumHeight(dp(56));
        root.addView(addBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll.addView(root);
        setContentView(scroll);
    }

    /** Widgets in Rasterreihenfolge (Zeile, dann Spalte) wie auf der LIVE-Seite; Bearbeiten nutzt den echten Index. */
    private void refreshWidgetList() {
        widgetContainer.removeAllViews();
        for (int i : EditorTexts.gridOrder(currentLayout.widgets)) {
            widgetContainer.addView(buildWidgetRow(currentLayout.widgets.get(i), i));
        }
    }

    /**
     * Eine Widget-Zeile: links ein TalkBack-Element mit Typ, Titel, PID und Rasterposition, daneben (breit) oder
     * darunter (schmal) die Knöpfe BEARBEITEN/ENTFERNEN, je mindestens 48 dp hoch und 8 dp auseinander.
     */
    private View buildWidgetRow(DashboardLayout.Widget w, int index) {
        boolean wide = wide();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        row.setGravity(wide ? Gravity.CENTER_VERTICAL : Gravity.NO_GRAVITY);
        row.setBaselineAligned(false);
        row.setBackground(cardBackground());
        row.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.setMargins(0, dp(4), 0, dp(4));
        row.setLayoutParams(rowLp);

        // Angaben: Typ-Kennzeichen, daneben Titel (PID) und darunter die Rasterposition
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.HORIZONTAL);
        info.setGravity(Gravity.CENTER_VERTICAL);
        TextView typeBadge = new TextView(this);
        typeBadge.setText(EditorTexts.typeName(w.type));
        typeBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        typeBadge.setTextColor(Palette.CYAN);
        typeBadge.setPadding(dp(8), dp(4), dp(8), dp(4));
        typeBadge.setBackground(cardBackground());
        info.addView(typeBadge, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(w.title + "  (" + w.pidRef + ")");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTextColor(Palette.LIGHT);
        texts.addView(title);
        TextView grid = new TextView(this);
        grid.setText(EditorTexts.gridText(w));
        grid.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        grid.setTextColor(Palette.MUTED);
        texts.addView(grid);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.setMargins(dp(12), 0, dp(8), 0);
        info.addView(texts, textsLp);

        // Ein Fokus-Element für TalkBack statt drei Textstücke
        for (View child : new View[]{typeBadge, title, grid}) {
            child.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        info.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        info.setContentDescription(EditorTexts.rowDescription(w));
        if (Build.VERSION.SDK_INT >= 28) info.setScreenReaderFocusable(true);
        row.addView(info, wide ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button editBtn = button("BEARBEITEN", v -> editWidget(index));
        editBtn.setContentDescription(EditorTexts.editDescription(w.title));
        Button delBtn = button("ENTFERNEN", v -> removeWidget(index), Palette.WARN);
        delBtn.setContentDescription(EditorTexts.removeDescription(w.title));
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setBaselineAligned(false);
        if (wide) {
            editBtn.setMinWidth(dp(112));
            editBtn.setMinimumWidth(dp(112));
            delBtn.setMinWidth(dp(112));
            delBtn.setMinimumWidth(dp(112));
            actions.addView(editBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            delLp.setMargins(dp(8), 0, 0, 0);
            actions.addView(delBtn, delLp);
            row.addView(actions, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            actions.addView(editBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            delLp.setMargins(dp(8), 0, 0, 0);
            actions.addView(delBtn, delLp);
            LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            actionsLp.setMargins(0, dp(8), 0, 0);
            row.addView(actions, actionsLp);
        }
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
        DashboardLayout.Widget old = editIndex >= 0 ? currentLayout.widgets.get(editIndex) : null;

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), dp(8));

        // Title
        EditText titleInput = input(old != null ? old.title : "Neues Widget");
        titleInput.setHint("Titel");
        addLabeled(content, "Titel", titleInput);

        // PID (eine je Widget)
        EditText pidInput = input(old != null ? old.pidRef : "0C");
        pidInput.setHint("PID als Hex (z. B. 0C)");
        pidInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        addLabeled(content, "PID-Referenz", pidInput);

        // Rasterposition: zwei Zeilen à zwei Felder, jedes mit vorlesbarer Beschriftung
        content.addView(label("Position im Raster"));
        EditText xInput = gridInput(old != null ? old.gridX : 0, "Spalte");
        EditText yInput = gridInput(old != null ? old.gridY : 0, "Zeile");
        EditText wInput = gridInput(old != null ? old.gridW : 1, "Breite");
        EditText hInput = gridInput(old != null ? old.gridH : 1, "Höhe");
        content.addView(pairRow("Spalte", xInput, "Zeile", yInput));
        content.addView(pairRow("Breite", wInput, "Höhe", hInput));

        // Type-specific config
        LinearLayout configContainer = new LinearLayout(this);
        configContainer.setOrientation(LinearLayout.VERTICAL);
        configContainer.setPadding(0, dp(8), 0, 0);
        DashboardLayout.WidgetConfig existing = old != null ? old.config : null;
        ConfigInputs configInputs = buildConfigInputs(type, existing, configContainer);
        content.addView(configContainer);

        ScrollView contentScroll = new ScrollView(this);
        contentScroll.addView(content);
        builder.setView(contentScroll);
        // Eigener Klick-Handler (onShow): bei Fehlern bleibt der Dialog offen, die Eingaben bleiben erhalten und der
        // Fehler steht am betroffenen Feld
        builder.setPositiveButton(editIndex >= 0 ? "SPEICHERN" : "HINZUFÜGEN", null);
        builder.setNegativeButton("ABBRECHEN", null);
        AlertDialog dialog = builder.create();
        List<EditText> all = new ArrayList<>(java.util.Arrays.asList(titleInput, pidInput, xInput, yInput, wInput, hInput));
        all.addAll(configInputs.fields);
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            for (EditText e : all) e.setError(null);
            String title = titleInput.getText().toString().trim();
            String pidRef = pidInput.getText().toString().trim().toUpperCase(java.util.Locale.ROOT);
            int gx = clamp(parseInt(xInput, 0), 0, DashboardLayout.GRID_MAX - 1);
            int gy = clamp(parseInt(yInput, 0), 0, DashboardLayout.GRID_MAX - 1);
            int gw = clamp(parseInt(wInput, 1), 1, DashboardLayout.GRID_MAX);
            int gh = clamp(parseInt(hInput, 1), 1, DashboardLayout.GRID_MAX);
            if (title.isEmpty()) {
                fail(titleInput, "Titel erforderlich");
                return;
            }
            if (pidRef.isEmpty()) {
                fail(pidInput, "PID-Referenz erforderlich");
                return;
            }
            if (pidRef.contains(",")) {
                fail(pidInput, "Nur eine PID je Widget");
                return;
            }
            if (DashboardLayout.knownPid(DashboardLayout.firstPid(pidRef)) == null) {
                fail(pidInput, "PID " + pidRef + " wird nicht live gelesen");
                return;
            }
            Problem invalid = invalidInput(type, configInputs, pidRef);
            if (invalid != null) {
                fail(invalid.field, invalid.message);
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
            dialog.dismiss();
        }));
        dialog.show();
    }

    /** Fehler am Feld anzeigen (TalkBack liest ihn beim Fokus vor). */
    private static void fail(EditText field, String message) {
        field.setError(message);
        field.requestFocus();
    }

    /** Ungültige Eingabe: betroffenes Feld und Text. */
    private static final class Problem {
        final EditText field;
        final String message;

        Problem(EditText field, String message) {
            this.field = field;
            this.message = message;
        }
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
            warnInput.setHint("leer = Warnbereich der Standardskala");
            EditText alarmInput = input(number(cfg.alarmFrom));
            alarmInput.setHint("leer = Alarmbereich der Standardskala");
            in.flags[0] = cfg.showBadge;
            Button badgeToggle = button(EditorTexts.badgeLabel(in.flags[0]), null);
            SwitchA11y badgeSwitch = SwitchA11y.attach(badgeToggle, "Gang-Anzeige (nur Drehzahl)", in.flags[0]);
            badgeToggle.setOnClickListener(v -> {
                in.flags[0] = !in.flags[0];
                badgeSwitch.set(badgeToggle, in.flags[0]);
                badgeToggle.setText(EditorTexts.badgeLabel(in.flags[0]));
            });
            container.addView(label("Rundinstrument nur für Drehzahl (0C), Tempo (0D) und Kühlmittel (05); andere PIDs "
                    + "erscheinen als Kachel."));
            addLabeled(container, "Dezimalstellen", decInput);
            addLabeled(container, "Warnbereich ab", warnInput);
            addLabeled(container, "Alarmbereich ab", alarmInput);
            container.addView(label("Gang-Anzeige (nur Drehzahl)"));
            container.addView(badgeToggle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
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
            addLabeled(container, "Textgröße (sp, 10–48)", sizeInput);
            addLabeled(container, "Warnfarbe ab", warnInput);
            addLabeled(container, "Alarmfarbe ab", alarmInput);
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
            addLabeled(container, "Y-Min", minInput);
            addLabeled(container, "Y-Max", maxInput);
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

    /** Grund, die Eingabe abzuweisen (mit betroffenem Feld), oder null. */
    private static Problem invalidInput(DashboardLayout.Widget.Type type, ConfigInputs in, String pidRef) {
        List<EditText> f = in.fields;
        int firstNumber = type == DashboardLayout.Widget.Type.GRAPH_OVERLAY ? 0 : 1;
        for (int i = firstNumber; i < f.size(); i++) {
            if (notANumber(f.get(i))) {
                return new Problem(f.get(i), "Ungültige Zahl „" + f.get(i).getText().toString().trim() + "“");
            }
        }
        if (type == DashboardLayout.Widget.Type.GRAPH_OVERLAY) {
            TrendSpec spec = TrendSpec.of(DashboardLayout.firstPid(pidRef));
            DashboardLayout.GraphOverlayConfig cfg = new DashboardLayout.GraphOverlayConfig(decimal(f.get(0)),
                    decimal(f.get(1)));
            if (!cfg.rangeValid(spec.min, spec.max)) {
                return new Problem(f.get(1), "Y-Max muss über Y-Min liegen (Standard " + number(spec.min) + " bis "
                        + number(spec.max) + ")");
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

    /** LIVE-Seite zwischen diesem Layout und der Standardansicht umschalten. */
    private void toggleLive() {
        boolean on = !manager.isLiveEnabled();
        if (on) manager.setActive(currentLayout.id);
        manager.setLiveEnabled(on);
        liveBtn.setText(EditorTexts.liveLabel(on));
        liveSwitch.set(liveBtn, on);
        Toast.makeText(this, on ? "LIVE-Seite zeigt „" + currentLayout.name + "“" : "LIVE-Seite zeigt die Standardansicht",
                Toast.LENGTH_SHORT).show();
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
        input.setContentDescription("Layout als JSON");
        input.setMinLines(10);
        input.setMinHeight(dp(48));
        builder.setView(input);
        // Bei Fehlern bleibt der Dialog offen und der eingefügte Text erhalten
        builder.setPositiveButton("IMPORTIEREN", null);
        builder.setNegativeButton("ABBRECHEN", null);
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String json = input.getText().toString().trim();
            if (json.isEmpty()) {
                fail(input, "Bitte JSON einfügen");
                return;
            }
            DashboardLayout imported;
            try {
                imported = manager.importLayout(json);
            } catch (DashboardManager.ImportException e) {
                fail(input, e.getMessage());
                return;
            }
            dialog.dismiss();
            manager.setActive(imported.id);
            Intent intent = new Intent(this, CustomDashboardActivity.class);
            intent.putExtra(EXTRA_LAYOUT_ID, imported.id);
            startActivity(intent);
            finish();
        }));
        dialog.show();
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

    /** Beschriftung und Feld; die Beschriftung ist mit dem Feld verknüpft (TalkBack liest sie zum Feld vor). */
    private void addLabeled(LinearLayout container, String text, EditText field) {
        TextView l = label(text);
        l.setLabelFor(field.getId());
        container.addView(l);
        container.addView(field);
    }

    private EditText gridInput(int value, String name) {
        EditText e = input(String.valueOf(value));
        e.setHint(name);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        return e;
    }

    /** Zwei beschriftete Felder nebeneinander (Spalte/Zeile, Breite/Höhe). */
    private LinearLayout pairRow(String leftLabel, EditText left, String rightLabel, EditText right) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBaselineAligned(false);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        addLabeled(l, leftLabel, left);
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        addLabeled(r, rightLabel, right);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lLp.setMargins(0, 0, dp(4), 0);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rLp.setMargins(dp(4), 0, 0, 0);
        row.addView(l, lLp);
        row.addView(r, rLp);
        return row;
    }

    private EditText input(String value) {
        EditText e = new EditText(this);
        e.setId(View.generateViewId());
        e.setText(value);
        e.setMinHeight(dp(48));
        e.setMinimumHeight(dp(48));
        e.setTextColor(Palette.LIGHT);
        e.setHintTextColor(Palette.MUTED);
        e.setBackground(cardBackground());
        e.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        e.setLayoutParams(lp);
        return e;
    }

    private Button button(String label, View.OnClickListener click) {
        return button(label, click, Palette.BUTTON);
    }

    /**
     * Knopf auf Fläche {@code background}; die Schrift passt zur Fläche (dunkel auf WARN/ALARM/CYAN, sonst hell).
     * Mindestens 48 dp hoch; die Höhe wächst mit großer Systemschrift, Text bricht um statt abgeschnitten zu werden.
     */
    private Button button(String label, View.OnClickListener click, int background) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Palette.textOn(background));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(null, android.graphics.Typeface.BOLD);
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setPadding(dp(12), dp(6), dp(12), dp(6));
        b.setBackground(buttonBackground(background, false));
        b.setStateListAnimator(null);
        b.setOnClickListener(click);
        return b;
    }

    private boolean wide() {
        return getResources().getConfiguration().screenWidthDp >= WIDE_DP;
    }

    private LinearLayout toolbarRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        return row;
    }

    /** Gleich breite Knöpfe einer Zeile; Höhe nach Inhalt (mind. 48 dp über minHeight). */
    private LinearLayout.LayoutParams weighted() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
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