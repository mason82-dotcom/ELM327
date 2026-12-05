package de.roman.obddashboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.View;

/**
 * Verlaufskurve wie die GRAPH-Seite des OpenNextion-Displays (dunkles Raster, Linie in Türkis),
 * mit Lücken bei ungültigen Werten statt Interpolation über Ausfälle hinweg.
 */
final class TrendView extends View {
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private TrendBuffer buffer;
    private double min;
    private double max;
    private String unit = "";
    /** Name im Vorlesetext („Verlauf Drehzahl, …“). */
    private String title = "";
    private final float labelSize;
    /** Vorlesetext höchstens alle paar Sekunden neu (nicht bei jedem Wert). */
    private static final long DESCRIPTION_INTERVAL_MS = 5000;
    private long describedAt;

    TrendView(Context context) {
        super(context);
        grid.setColor(Palette.GRID);
        grid.setStrokeWidth(1.5f);
        line.setColor(Palette.TEAL);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND);
        label.setColor(Palette.MUTED);
        // Achsenschrift in sp, folgt der Systemschriftgröße (vorher 12 dp, wie GaugeView minSmall)
        labelSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, context.getResources().getDisplayMetrics());
    }

    void show(TrendBuffer buffer, double min, double max, String unit) {
        this.buffer = buffer;
        this.min = min;
        this.max = max;
        this.unit = unit;
        describe();
        invalidate();
    }

    void setTitle(String title) {
        this.title = title == null ? "" : title;
        describe();
    }

    /** Neuer Wert oder Lücke im Puffer: neu zeichnen, Vorlesetext gedrosselt nachführen. */
    void dataChanged() {
        if (SystemClock.uptimeMillis() - describedAt >= DESCRIPTION_INTERVAL_MS) describe();
        invalidate();
    }

    private void describe() {
        describedAt = SystemClock.uptimeMillis();
        double last = buffer == null ? Double.NaN : buffer.latestValid();
        setContentDescription(A11yText.trend(title, min, max, unit, last));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float pad = h * 0.06f;
        float density = getResources().getDisplayMetrics().density;
        label.setTextSize(labelSize);
        line.setStrokeWidth(3f * density);
        float left = label.measureText("00000 ") + pad;
        // oben Platz für die Einheit, damit sie weder die Kurve (rechts oben) noch die „0“ (links unten) überdeckt
        float top = pad + label.getTextSize() * 1.4f, bottom = h - pad, right = w - pad;
        for (int i = 0; i <= 4; i++) {
            float y = top + (bottom - top) * i / 4f;
            canvas.drawLine(left, y, right, y, grid);
            double v = max - (max - min) * i / 4.0;
            canvas.drawText(String.format(java.util.Locale.GERMANY, "%.0f", v), pad * 0.5f, y + label.getTextSize() * 0.35f, label);
        }
        canvas.drawText(unit, pad * 0.5f, pad + label.getTextSize() * 0.7f, label);
        if (buffer == null || buffer.size() < 1 || buffer.capacity() < 2) return;
        int cap = buffer.capacity(), n = buffer.size();
        path.reset();
        // Ein gültiger Wert zwischen zwei Lücken (Adapter antwortet nur jedes zweite Mal) hat keine Linie:
        // als Punkt zeichnen, sonst zeigt der Verlauf nichts, obwohl Werte da sind (Review 01.12.2026).
        float dot = line.getStrokeWidth();
        for (int i = 0; i < n; i++) {
            double v = buffer.get(i);
            if (Double.isNaN(v)) continue;
            float x = right - (right - left) * (n - 1 - i) / (float) (cap - 1);
            double f = (Math.max(min, Math.min(max, v)) - min) / (max - min);
            float y = (float) (bottom - (bottom - top) * f);
            boolean prev = i > 0 && !Double.isNaN(buffer.get(i - 1));
            boolean next = i + 1 < n && !Double.isNaN(buffer.get(i + 1));
            if (prev) path.lineTo(x, y);
            else if (next) path.moveTo(x, y);
            else path.addCircle(x, y, dot, Path.Direction.CW);
        }
        canvas.drawPath(path, line);
    }
}
