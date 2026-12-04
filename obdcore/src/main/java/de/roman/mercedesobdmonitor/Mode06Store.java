package de.roman.mercedesobdmonitor;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Entity;
import androidx.room.PrimaryKey;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.OnConflictStrategy;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Mode 06 Datenspeicher (Room DB) für Zeitreihen pro MID/TID.
 * Export: CSV für Analyse.
 */
public final class Mode06Store {

    private static final String TAG = "Mode06Store";
    private static final String DB_NAME = "mode06_store";
    private static final String PREFS_NAME = "mode06_prefs";

    private final AppDatabase db;
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private final SharedPreferences prefs;

    @Entity(tableName = "mid_tid_records")
    public static class Record {
        @PrimaryKey(autoGenerate = true)
        public long id;
        public int mid;
        public int tid;
        public double value;
        public double min;
        public double max;
        public String unit;
        public long timestamp;      // System.currentTimeMillis()
        public long sessionId;      // ObdSession.sessionId()
        public DriveCycleDetector.Phase phase;
    }

    @Dao
    public interface RecordDao {
        @Insert(onConflict = OnConflictStrategy.IGNORE)
        void insert(Record record);

        @Insert(onConflict = OnConflictStrategy.IGNORE)
        void insertAll(List<Record> records);

        @Query("SELECT * FROM mid_tid_records WHERE mid = :mid AND tid = :tid ORDER BY timestamp DESC LIMIT :limit")
        List<Record> getHistory(int mid, int tid, int limit);

        @Query("SELECT * FROM mid_tid_records WHERE sessionId = :sessionId ORDER BY timestamp ASC")
        List<Record> getSessionRecords(long sessionId);

        @Query("SELECT DISTINCT mid, tid FROM mid_tid_records")
        List<MidTidPair> getDistinctMidTids();

        @Query("DELETE FROM mid_tid_records WHERE timestamp < :cutoff")
        void deleteOlderThan(long cutoff);
    }

    public static class MidTidPair {
        public int mid;
        public int tid;
    }

    @Database(entities = {Record.class}, version = 1, exportSchema = false)
    public abstract static class AppDatabase extends RoomDatabase {
        public abstract RecordDao recordDao();
    }

    public Mode06Store(Context context) {
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.db = Room.databaseBuilder(context.getApplicationContext(), AppDatabase.class, DB_NAME)
                .fallbackToDestructiveMigration()
                .build();
    }

    public void record(int mid, int tid, double value, double min, double max, String unit, long timestamp) {
        Record r = new Record();
        r.mid = mid;
        r.tid = tid;
        r.value = value;
        r.min = min;
        r.max = max;
        r.unit = unit;
        r.timestamp = timestamp;
        r.sessionId = ObdSession.get().sessionId();
        r.phase = DriveCycleDetector.getInstance().getCurrentPhase();

        ioExecutor.execute(() -> {
            try {
                db.recordDao().insert(r);
            } catch (Exception e) {
                Log.e(TAG, "Insert failed: " + e.getMessage());
            }
        });
    }

    /** Liefert Verlauf für MID/TID (für Graph). */
    public void getHistory(int mid, int tid, int limit, HistoryCallback callback) {
        ioExecutor.execute(() -> {
            try {
                List<Record> records = db.recordDao().getHistory(mid, tid, limit);
                callback.onResult(records);
            } catch (Exception e) {
                Log.e(TAG, "getHistory failed: " + e.getMessage());
                callback.onResult(null);
            }
        });
    }

    /** Liefert alle Records der aktuellen Session (für CSV-Export). */
    public void getSessionRecords(SessionCallback callback) {
        long sessionId = ObdSession.get().sessionId();
        ioExecutor.execute(() -> {
            try {
                List<Record> records = db.recordDao().getSessionRecords(sessionId);
                callback.onResult(records);
            } catch (Exception e) {
                Log.e(TAG, "getSessionRecords failed: " + e.getMessage());
                callback.onResult(null);
            }
        });
    }

    /** Liefert alle entdeckten MID/TID Paare. */
    public void getDistinctMidTids(DistinctCallback callback) {
        ioExecutor.execute(() -> {
            try {
                List<MidTidPair> pairs = db.recordDao().getDistinctMidTids();
                callback.onResult(pairs);
            } catch (Exception e) {
                Log.e(TAG, "getDistinctMidTids failed: " + e.getMessage());
                callback.onResult(null);
            }
        });
    }

    /** Löscht Records älter als cutoffMs (z.B. 30 Tage). */
    public void cleanupOldRecords(long cutoffMs) {
        ioExecutor.execute(() -> {
            try {
                db.recordDao().deleteOlderThan(cutoffMs);
            } catch (Exception e) {
                Log.e(TAG, "Cleanup failed: " + e.getMessage());
            }
        });
    }

    /** Exportiert Session als CSV-String. */
    public void exportSessionCsv(CsvCallback callback) {
        getSessionRecords(records -> {
            if (records == null || records.isEmpty()) {
                callback.onResult("");
                return;
            }
            StringBuilder sb = new StringBuilder();
            sb.append("timestamp;mid;tid;value;min;max;unit;phase\n");
            for (Record r : records) {
                sb.append(r.timestamp).append(';')
                  .append(String.format("%02X", r.mid)).append(';')
                  .append(String.format("%02X", r.tid)).append(';')
                  .append(r.value).append(';')
                  .append(r.min).append(';')
                  .append(r.max).append(';')
                  .append(r.unit).append(';')
                  .append(r.phase.name()).append('\n');
            }
            callback.onResult(sb.toString());
        });
    }

    public interface HistoryCallback { void onResult(List<Record> records); }
    public interface SessionCallback { void onResult(List<Record> records); }
    public interface DistinctCallback { void onResult(List<MidTidPair> pairs); }
    public interface CsvCallback { void onResult(String csv); }

    public void shutdown() {
        ioExecutor.shutdown();
        // db.close() nicht nötig bei App-Lebenszeit
    }
}
