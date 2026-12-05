package de.roman.obddashboard.custom;

import android.os.Build;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Switch;

/**
 * Lässt einen Knopf für TalkBack als Schalter mit Zustand erscheinen („…, an, Schalter“), ohne sein Aussehen zu
 * ändern. Der sichtbare Text nennt den Zustand ebenfalls.
 */
final class SwitchA11y extends View.AccessibilityDelegate {
    private boolean checked;

    private SwitchA11y() { }

    /** Schalter-Rolle setzen; {@code label} ist der Vorlesename ohne Zustand. */
    static SwitchA11y attach(View view, String label, boolean checked) {
        SwitchA11y d = new SwitchA11y();
        view.setContentDescription(label);
        view.setAccessibilityDelegate(d);
        d.set(view, checked);
        return d;
    }

    void set(View view, boolean checked) {
        this.checked = checked;
        if (Build.VERSION.SDK_INT >= 30) view.setStateDescription(checked ? "an" : "aus");
    }

    @Override
    @SuppressWarnings("deprecation")   // setChecked(boolean) bis API 35, ab 36 der int-Zustand
    public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(host, info);
        info.setClassName(Switch.class.getName());
        info.setCheckable(true);
        if (Build.VERSION.SDK_INT >= 36) {
            info.setChecked(checked ? AccessibilityNodeInfo.CHECKED_STATE_TRUE : AccessibilityNodeInfo.CHECKED_STATE_FALSE);
        } else {
            info.setChecked(checked);
        }
    }

    @Override
    public void onInitializeAccessibilityEvent(View host, AccessibilityEvent event) {
        super.onInitializeAccessibilityEvent(host, event);
        event.setClassName(Switch.class.getName());
        event.setChecked(checked);
    }
}
