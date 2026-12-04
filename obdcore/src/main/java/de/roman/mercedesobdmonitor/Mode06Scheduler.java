package de.roman.mercedesobdmonitor;

import android.util.Log;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Mode 06 Scheduler: liest periodisch alle unterstützten MIDs/TIDs aus.
 * Ablauf:
 * 1. 0600 abfragen → unterstützte MIDs (01-20, 21-40, 41-60, 61-80, 81-A0, A1-C0, C1-E0, E1-FF)
 * 2. Für jede MID: 06xx abfragen → unterstützte TIDs
 * 3. Zyklisch alle TIDs abfragen (intervall-basiert, nur im OPERATING-Phase)
 */
public final class Mode06Scheduler {

    private static final String TAG = "Mode06Scheduler";

    // Standard-Mode-06-Intervalle (ms)
    private static final long DISCOVERY_INTERVAL_MS = 60_000;   // MID/TID-Discovery alle 60s
    private static final long POLL_INTERVAL_MS = 30_000;        // Werte-Poll alle 30s im OPERATING

    private final ObdSession session;
    private final DriveCycleDetector driveCycleDetector;
    private final Mode06Store store;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "Mode06Scheduler");
        t.setDaemon(true);
        return t;
    });

    // Entdeckte MIDs/TIDs
    private final Map<Integer, Set<Integer>> midToTids = new HashMap<>();
    private volatile boolean discoveryDone = false;

    // Listener für neue Werte
    public interface Mode06Listener {
        void onMidTidValue(int mid, int tid, double value, double min, double max, String unit);
    }

    private Mode06Listener listener;

    public Mode06Scheduler(ObdSession session, DriveCycleDetector detector, Mode06Store store) {
        this.session = session;
        this.driveCycleDetector = detector;
        this.store = store;
    }

    public void setListener(Mode06Listener listener) {
        this.listener = listener;
    }

    public void start() {
        // Discovery sofort, dann periodisch
        executor.schedule(this::runDiscovery, 5, TimeUnit.SECONDS);
        executor.scheduleAtFixedRate(this::runDiscovery, DISCOVERY_INTERVAL_MS, DISCOVERY_INTERVAL_MS, TimeUnit.MILLISECONDS);

        // Polling nur in OPERATING-Phase
        executor.scheduleAtFixedRate(this::pollActiveTids, POLL_INTERVAL_MS, POLL_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    public void stop() {
        executor.shutdownNow();
    }

    private void runDiscovery() {
        if (session.getClient() == null || !session.isActive()) {
            return;
        }

        try {
            // 0600: Unterstützte MIDs 01-20
            String resp = session.getClient().sendCommand("0600", 3000);
            if (resp == null || !resp.contains("46")) return;

            // Parse Bitmap für MIDs 01-20
            parseMidBitmap(resp, 0x01);
            // Weitere MID-Bereiche: 0620, 0640, 0660, 0680, 06A0, 06C0, 06E0
            for (int base = 0x20; base <= 0xE0; base += 0x20) {
                String cmd = String.format("06%02X", base);
                String r = session.getClient().sendCommand(cmd, 3000);
                if (r != null && r.contains("46")) {
                    parseMidBitmap(r, base);
                }
            }

            // Für jede MID: TIDs entdecken
            for (Integer mid : new ArrayList<>(midToTids.keySet())) {
                discoverTids(mid);
            }

            discoveryDone = true;
            Log.d(TAG, "Mode 06 Discovery complete: " + midToTids.size() + " MIDs found");

        } catch (Exception e) {
            Log.w(TAG, "Discovery error: " + e.getMessage());
        }
    }

    private void parseMidBitmap(String response, int baseMid) {
        // Response format: "46 00 FF FF FF FF" (4 Bytes Bitmap = 32 MIDs)
        String[] parts = response.trim().split("\\s+");
        if (parts.length < 6) return; // 46 + 4 data bytes

        try {
            int b1 = Integer.parseInt(parts[2], 16);
            int b2 = Integer.parseInt(parts[3], 16);
            int b3 = Integer.parseInt(parts[4], 16);
            int b4 = Integer.parseInt(parts[5], 16);

            for (int i = 0; i < 32; i++) {
                int byteIdx = i / 8;
                int bitIdx = 7 - (i % 8);
                int val = 0;
                switch (byteIdx) {
                    case 0: val = b1; break;
                    case 1: val = b2; break;
                    case 2: val = b3; break;
                    case 3: val = b4; break;
                }
                if ((val & (1 << bitIdx)) != 0) {
                    int mid = baseMid + i;
                    midToTids.putIfAbsent(mid, java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>()));
                }
            }
        } catch (NumberFormatException e) {
            Log.w(TAG, "Parse MID bitmap error: " + e.getMessage());
        }
    }

    private void discoverTids(int mid) {
        try {
            String cmd = String.format("06%02X00", mid); // TID 00 = supported TIDs
            String resp = session.getClient().sendCommand(cmd, 3000);
            if (resp == null || !resp.contains("46")) return;

            String[] parts = resp.trim().split("\\s+");
            if (parts.length < 6) return;

            int b1 = Integer.parseInt(parts[2], 16);
            int b2 = Integer.parseInt(parts[3], 16);
            int b3 = Integer.parseInt(parts[4], 16);
            int b4 = Integer.parseInt(parts[5], 16);

            Set<Integer> tids = midToTids.get(mid);
            for (int i = 0; i < 32; i++) {
                int byteIdx = i / 8;
                int bitIdx = 7 - (i % 8);
                int val = 0;
                switch (byteIdx) {
                    case 0: val = b1; break;
                    case 1: val = b2; break;
                    case 2: val = b3; break;
                    case 3: val = b4; break;
                }
                if ((val & (1 << bitIdx)) != 0) {
                    int tid = i + 1; // TIDs sind 1-basiert
                    tids.add(tid);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Discover TIDs for MID " + String.format("%02X", mid) + " error: " + e.getMessage());
        }
    }

    private void pollActiveTids() {
        if (!discoveryDone || session.getClient() == null || !session.isActive()) return;
        if (driveCycleDetector.getCurrentPhase() != DriveCycleDetector.Phase.OPERATING) return;

        for (Map.Entry<Integer, Set<Integer>> entry : midToTids.entrySet()) {
            int mid = entry.getKey();
            for (int tid : entry.getValue()) {
                pollMidTid(mid, tid);
            }
        }
    }

    private void pollMidTid(int mid, int tid) {
        try {
            String cmd = String.format("06%02X%02X", mid, tid);
            String resp = session.getClient().sendCommand(cmd, 3000);
            if (resp == null) return;

            // Parse: "46 05 01 00 1A F5 00 64 00 C8"
            // 46 = Mode 6 response, MID, TID, dann 4 Bytes Wert (min, max, current, unit-coded)
            String[] parts = resp.trim().split("\\s+");
            if (parts.length < 10) return; // mindestens 46 MID TID + 4 data bytes + min/max

            int respMid = Integer.parseInt(parts[1], 16);
            int respTid = Integer.parseInt(parts[2], 16);
            if (respMid != mid || respTid != tid) return;

            // Data bytes: parts[3]..parts[6] = value (big endian, signed/unsigned je nach TID)
            // parts[7]..parts[10] = min, max (oft in gleichen Einheiten)
            int rawValue = (Integer.parseInt(parts[3], 16) << 24) |
                           (Integer.parseInt(parts[4], 16) << 16) |
                           (Integer.parseInt(parts[5], 16) << 8) |
                            Integer.parseInt(parts[6], 16);

            double value = decodeValue(mid, tid, rawValue);
            double min = 0, max = 0;
            String unit = getUnit(mid, tid);

            // Min/Max falls vorhanden
            if (parts.length >= 14) {
                int rawMin = (Integer.parseInt(parts[7], 16) << 24) |
                             (Integer.parseInt(parts[8], 16) << 16) |
                             (Integer.parseInt(parts[9], 16) << 8) |
                              Integer.parseInt(parts[10], 16);
                int rawMax = (Integer.parseInt(parts[11], 16) << 24) |
                             (Integer.parseInt(parts[12], 16) << 16) |
                             (Integer.parseInt(parts[13], 16) << 8) |
                              Integer.parseInt(parts[14], 16);
                min = decodeValue(mid, tid, rawMin);
                max = decodeValue(mid, tid, rawMax);
            }

            // Speichern
            store.record(mid, tid, value, min, max, unit, System.currentTimeMillis());

            // Callback
            if (listener != null) {
                listener.onMidTidValue(mid, tid, value, min, max, unit);
            }

        } catch (Exception e) {
            Log.w(TAG, "Poll MID " + String.format("%02X", mid) + " TID " + String.format("%02X", tid) + " error: " + e.getMessage());
        }
    }

    private double decodeValue(int mid, int tid, int raw) {
        // M272-spezifische Dekodierung (vereinfacht: unsigned, Skalierung 1/128 für viele)
        // Für echte Werte: SAE J1979 / OEM-Dokumentation
        switch (mid) {
            case 0x81: case 0x82: // Cat Monitor
            case 0x83: case 0x84: // EVAP
            case 0x85: case 0x86: // O2 Sensor
                return raw / 128.0; // häufige Skalierung
            default:
                return raw; // roh
        }
    }

    private String getUnit(int mid, int tid) {
        switch (mid) {
            case 0x81: case 0x82: return "ratio";      // Kat-Wirkungsgrad
            case 0x83: case 0x84: return "Pa";         // EVAP Druck
            case 0x85: case 0x86: return "V";          // O2 Spannung
            default: return "";
        }
    }

    /** Gibt entdeckte MIDs zurück (für UI/Debug). */
    public Map<Integer, Set<Integer>> getDiscoveredMids() {
        return new HashMap<>(midToTids);
    }
}
