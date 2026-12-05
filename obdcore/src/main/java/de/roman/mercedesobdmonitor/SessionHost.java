package de.roman.mercedesobdmonitor;

import android.content.Context;
import android.net.ConnectivityManager;
import java.io.File;

/**
 * Was die {@link ObdSession} vom Android-{@code Context} braucht: Netzwerkdienst (WLAN-Bindung), Ordner für das
 * CSV-Log und Ordner für die Verlaufsdateien. Die Sitzung speichert nur diese Werte, nie den Context selbst.
 * Tests setzen eine eigene Fassung (z. B. mit temporären Ordnern), ohne Android.
 */
interface SessionHost {
    /** Netzwerkdienst für die WLAN-Bindung; {@code null} ohne Android (dann kein Binden an ein bestimmtes Netz). */
    ConnectivityManager connectivity();

    /** Ordner für die CSV-Logs; {@code null} = nichts mitschreiben. */
    File logDirectory();

    /** Ordner für Gemischadaption, Katalysator und Prüfplan; {@code null} = keine Ablage. */
    File filesDir();

    /** Ohne Android: kein Netzwerkdienst, keine Ordner. */
    SessionHost NONE = new SessionHost() {
        @Override public ConnectivityManager connectivity() { return null; }
        @Override public File logDirectory() { return null; }
        @Override public File filesDir() { return null; }
    };

    /** Die Fassung der App; nutzt wie bisher den Application-Context (hält keine Activity fest). */
    static SessionHost of(Context context) {
        final Context app = context.getApplicationContext();
        return new SessionHost() {
            @Override public ConnectivityManager connectivity() { return app.getSystemService(ConnectivityManager.class); }
            @Override public File logDirectory() { return CsvLogger.logDirectory(app); }
            @Override public File filesDir() { return app.getFilesDir(); }
        };
    }
}
