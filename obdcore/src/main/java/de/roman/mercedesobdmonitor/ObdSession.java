package de.roman.mercedesobdmonitor;

import android.content.Context;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.net.SocketTimeoutException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * ELM327-Sitzung: Verbindung, Live-Polling, Reconnect und Read-Only-Diagnosen.
 *
 * Prozessweites Singleton, damit Verbindung und CSV-Log unabhängig von der Activity
 * weiterleben; der {@link ObdService} hält den Prozess im Vordergrund, solange
 * die Sitzung aktiv ist. Der Darstellungszustand ({@link State}) und alle
 * Listener-Aufrufe gehören dem Main-Thread; eine neu angebundene Activity
 * zeichnet sich daraus neu. Bewusst ohne gespeicherten Context.
 */
public final class ObdSession {
    /** LID_SCAN nur noch, damit gespeicherte Prüfplan-Einträge der verworfenen Kennungssuche (ADR-007) lesbar bleiben. */
    public enum Op { DTC, MISFIRE, INSPECTION, MONITOR_TESTS, PROFILE, ATF, STARTER, CAN_MONITOR, KWP, LID_SCAN }

    /** UI-Callbacks; alle Aufrufe im Main-Thread. */
    public interface Listener {
        /** Alles neu zeichnen (beim Anbinden und nach „Log leeren“). */
        void render(State state);
        void onStatus(String status);
        void onConsole(String text);
        void onPidValue(int pid, String text);
        void onLatency(long ms);
        void onStats(String text);
        void onPassive(State state);
        void onFuelTest(String button, String status);
        void onBusy(Op op, boolean busy);
        void onDialog(String title, String message);
        /**
         * Ergebnis einer Diagnose ({@code op} hat es erzeugt). Standard: wie ein Dialog, damit bestehende
         * Oberflächen unverändert bleiben; das Dashboard ordnet es damit eindeutig seiner Seite zu.
         */
        default void onResult(Op op, String title, String message) { onDialog(title, message); }
        void onToast(String message);
        /** Neuer gültiger Messwert als Zahl (für Zeiger und Verlaufskurven); Main-Thread. */
        default void onPidSample(int pid, double value) { }
        /**
         * Messwert nicht mehr gültig (NO DATA, Parser-/Linkfehler oder Verbindungsverlust). Der Text
         * steht danach auf {@link #INVALID_TEXT}; ein alter Wert darf nicht weiter angezeigt werden.
         */
        default void onPidInvalid(int pid) { }
        /**
         * Kühlmittel-/Bordnetzmeldung geändert ({@code null} = keine). {@code canMute}: „Ton aus“ anbieten.
         * Nur wenn {@link #setWarningsEnabled} an ist; Main-Thread.
         */
        default void onWarning(LiveWarnings.Warning warning, boolean canMute) { }
    }

    /** Anzeige für einen nicht (mehr) gültigen Messwert ({@link LiveValues#INVALID}). */
    public static final String INVALID_TEXT = LiveValues.INVALID;

    /** Für den Service: Sitzung aktiv (verbunden oder im Reconnect) plus Kurzstatus. Main-Thread. */
    public interface Observer {
        void onSessionChanged(boolean active, String status, String stats);
    }

    /** Darstellungszustand; nur im Main-Thread lesen und schreiben. */
    public static final class State {
        public String status = "Nicht verbunden";
        final StringBuilder console = new StringBuilder("Bereit.\n");
        public final Map<Integer, String> pidTexts = new HashMap<>();
        public final ArrayDeque<Long> latencies = new ArrayDeque<>();
        public String stats = "";
        public String operatingText = "Betriebszustand: –";
        public int operatingColor = Color.LTGRAY;
        public String voltageText = "Spannungsbewertung: –";
        public boolean koeo;
        public String fuelButton = FUEL_BUTTON;
        public String fuelStatus = FUEL_READY;
        public String warmupButton = WARMUP_BUTTON;
        public String warmupStatus = WARMUP_READY;
        /** Monitorstatus der laufenden Fahrt (01 41); null, solange nicht gelesen/unterstützt. */
        public String driveCycleText;
        /** Getriebe live (ADR-008): null = läuft oder nicht eingeschaltet, sonst „aus – Grund“. */
        public String transmissionNote;
        public final Set<Op> busy = EnumSet.noneOf(Op.class);

        public String console() {
            return console.toString();
        }
    }

    private static final String FUEL_BUTTON = FuelTrimTest.BUTTON;
    private static final String FUEL_READY = FuelTrimTest.READY;
    private static final String WARMUP_BUTTON = "Warmlauf-Check";
    private static final String WARMUP_READY = "Warmlauf-Check: bereit";
    /** 01 41 nur jeden n-ten Polling-Zyklus lesen (ändert sich langsam). */
    private static final int DRIVE_CYCLE_EVERY = 20;
    private static final int CONSOLE_MAX = 18000;
    private static final int CONSOLE_KEEP = 14000;
    /** Entspricht der Breite des SparklineView. */
    private static final int LATENCY_POINTS = 120;
    private static final int MAX_PENDING_DIALOGS = 10;

    private static ObdSession instance;

    /** Uhr und Hauptthread; in der App der Systemtakt und der Handler des Hauptthreads, in Tests ersetzbar. */
    private final SessionRuntime rt;
    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private final AtomicBoolean monitoring = new AtomicBoolean(false);
    private final AtomicBoolean exclusiveRequest = new AtomicBoolean(false);
    private final AtomicInteger sessionGeneration = new AtomicInteger(0);
    /** Herkunft einer laufenden Diagnose; -1 außerhalb eines exklusiven Auftrags. */
    private volatile int activeDiagnosisGeneration = -1;
    /** Monotone Kennung je Diagnose und nach Abbruch, damit verspätete UI-Callbacks keine Folgeaufträge verändern. */
    private final AtomicLong diagnosisToken = new AtomicLong();
    private volatile long activeDiagnosisToken;
    private volatile Op activeDiagnosisOp;
    private volatile Elm327Client activeDiagnosisClient;
    private volatile boolean dtcAbortRequested;
    /** Auftrag hat sein Ergebnis fertig (geschützt durch this); ein Abbruch danach verwirft es nicht mehr. */
    private boolean diagnosisFinished;
    private final AtomicLong telemetrySequence = new AtomicLong(0);

    /** Wird beim Verbinden neu befüllt und parallel vom Polling gelesen. */
    private final List<ObdPid> activePids = new CopyOnWriteArrayList<>();
    private final CsvLogger csv = new CsvLogger(this::append, this::clockNow);
    private final Map<Integer, Double> latestValues = new ConcurrentHashMap<>();
    private final Map<Integer, Long> latestSequences = new ConcurrentHashMap<>();
    /** Zeitpunkt (elapsedRealtime) des letzten frischen Werts je PID; Grundlage des Alterslimits. */
    private final Map<Integer, Long> latestAt = new ConcurrentHashMap<>();
    private final FuelTrimTest fuelTrimTest = new FuelTrimTest();
    private final PollSchedule.AgeLimit ageLimit = new PollSchedule.AgeLimit();
    private final WarmupCheck warmupCheck = new WarmupCheck();
    /** Warmlauf seit Verbindungsaufbau für den Mode-06-Bericht; nur aus den gepollten Live-Werten. */
    private final DriveCycleDetector driveCycle = new DriveCycleDetector(this::clockNow);
    /** Steuergerät meldet PID 41 (Monitorstatus dieser Fahrt) als unterstützt. */
    private volatile boolean driveCyclePid;

    private volatile Elm327Client client;
    private volatile boolean userDisconnect;
    /** true zwischen „Verbinden“ und „Trennen“/endgültigem Verbindungsfehler (auch im Reconnect). */
    private volatile boolean active;
    // Statistik: geschrieben von I/O-Threads, gelesen/zurückgesetzt im Main-Thread.
    private final AtomicLong samples = new AtomicLong();
    private final AtomicLong totalLatency = new AtomicLong();
    private final AtomicLong timeouts = new AtomicLong();
    private final AtomicLong noData = new AtomicLong();
    private final AtomicLong ioErrors = new AtomicLong();
    private final AtomicLong parserErrors = new AtomicLong();
    private final AtomicLong totalTxBytes = new AtomicLong();
    private final AtomicLong totalRxBytes = new AtomicLong();
    // Geschrieben im I/O-Thread, gelesen im Main-Thread.
    private volatile String elmId = "–";
    private volatile String protocol = "–";
    /** null = unbekannt (Parser erkennt automatisch), sonst CAN/Legacy laut ATDPN. */
    private volatile Boolean protocolIsCan = null;
    private volatile ConnectivityManager connectivity;
    /** ATDPN-Rohwert der Erstverbindung; beim Reconnect wird das Protokoll fest gesetzt. */
    private volatile String protocolNumber = null;
    private final LinkPolicy.TimeoutTracker pollTimeouts = new LinkPolicy.TimeoutTracker();
    /** Erste Fahrzeuganfrage nach Reconnect bekommt längeren Timeout (Protokollsuche). */
    private volatile boolean firstRequestAfterInit = false;
    private volatile String adapterVoltage = "–";

    // Nur Main-Thread.
    private final State state = new State();
    /** Dialog oder Diagnose-Ergebnis, das ohne angebundene UI eintraf ({@code op} null = Dialog). */
    private static final class Pending {
        final Op op; final String title; final String message;
        Pending(Op op, String title, String message) { this.op = op; this.title = title; this.message = message; }
    }
    private final List<Pending> pendingDialogs = new ArrayList<>();
    private Listener listener;
    private Observer observer;

    private ObdSession() { this(SessionRuntime.android()); }

    /** Für Tests mit eigener Uhr und eigenem Poster (kein Handler, kein Looper nötig). */
    ObdSession(SessionRuntime runtime) { this.rt = runtime; }

    private long clockNow() { return rt.now(); }

    // ---------------------------------------------------------------- Warnungen (Main-Thread)

    private volatile boolean transmissionLive;
    private android.media.ToneGenerator tone;
    private final WarningController warnings = new WarningController(new WarningController.Host() {
        @Override public void schedule(Runnable tick, long delayMs) { rt.postDelayed(tick, delayMs); }
        @Override public void cancel(Runnable tick) { rt.cancel(tick); }
        @Override public void beep() { ObdSession.this.beep(); }
        @Override public void releaseTone() {
            if (tone != null) {
                tone.release();
                tone = null;
            }
        }
        @Override public void show(LiveWarnings.Warning w, boolean canMute) {
            if (listener != null) listener.onWarning(w, canMute);
        }
        @Override public void log(String line) { append(line); }
        @Override public boolean sessionActive() { return active; }
        @Override public long now() { return clockNow(); }
    });

    /**
     * Kühlmittel-/Bordnetzwarnungen mit Ton einschalten (Dashboard). Die Auswertung läuft in der Sitzung und damit
     * auch, solange eine andere App (Navigation) im Vordergrund ist; der Ton kommt dann aus dem Dienst.
     */
    public void setWarningsEnabled(boolean enabled) {
        warnings.setEnabled(enabled);   // lief die Sitzung schon (z. B. vom Radiostart), startet der Takt sofort
    }

    /**
     * ADR-008: Gang und ATF-Temperatur im Live-Takt lesen (Dashboard). Die Monitor-App liest die ATF weiter auf
     * Knopfdruck. Wirkt ab der nächsten Live-Runde.
     */
    public void setTransmissionLiveEnabled(boolean enabled) {
        transmissionLive = enabled;
    }

    public boolean isTransmissionLiveEnabled() {
        return transmissionLive;
    }

    /** Letzter gültiger Live-Wert unter diesem Schlüssel (PID oder {@link TransmissionLive}), null ohne frischen Wert. */
    public synchronized Double latestValue(int key) {
        return LiveValues.fresh(latestValues, latestAt, key, clockNow(), this::maxAgeMs);
    }

    public LiveWarnings.Warning currentWarning() {
        return warnings.current();
    }

    public boolean warningCanMute() {
        return warnings.canMute();
    }

    /** „Ton aus“ für die aktuelle Meldung. */
    public void silenceWarning() {
        warnings.silence();
    }

    private void beep() {
        try {
            // STREAM_ALARM: auch bei „Nicht stören“ bzw. stummgeschalteten Benachrichtigungen hörbar
            if (tone == null) tone = new android.media.ToneGenerator(android.media.AudioManager.STREAM_ALARM, 90);
            tone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 600);
        } catch (RuntimeException e) {
            // ohne Tonausgabe bleibt die rote Leiste die Meldung
        }
    }

    public static synchronized ObdSession get() {
        if (instance == null) instance = new ObdSession();
        return instance;
    }

    // ---------------------------------------------------------------- Anbindung (Main-Thread)

    /** UI anbinden (zeichnet sofort neu und zeigt zwischenzeitliche Dialoge) oder mit null lösen. */
    public void setUiListener(Listener l) {
        listener = l;
        if (l == null) return;
        l.render(state);
        l.onWarning(warnings.current(), warnings.canMute());
        for (Pending d : pendingDialogs) {
            if (d.op != null) l.onResult(d.op, d.title, d.message);
            else l.onDialog(d.title, d.message);
        }
        pendingDialogs.clear();
    }

    /** Löst die UI nur, wenn sie noch die angebundene ist (Neuerzeugung der Activity). */
    public void clearUiListener(Listener l) {
        if (listener == l) listener = null;
    }

    public void setObserver(Observer o) {
        observer = o;
    }

    /** Erkannter Bus nach ATDPN: true = CAN, false = kein CAN, null = noch unbekannt. */
    public Boolean protocolIsCan() {
        return protocolIsCan;
    }

    public boolean isActive() {
        return active;
    }

    // ---------------------------------------------------------------- Verbindung

    /**
     * Startet eine neue Sitzung. Host/Port kommen als unveränderliche Werte aus dem UI-Thread.
     * @return false, wenn gerade eine Diagnose läuft und nicht verbunden wurde
     */
    public boolean connect(Context context, String host, int port) {
        return start(SessionHost.of(context), host, port, null);
    }

    /** Nur für Tests: Sitzung ohne Android-Context über einen frei gewählten Transport (z. B. {@code ElmFake}). */
    boolean startForTest(String host, int port, ElmLink.Opener transport) {
        return start(SessionHost.NONE, host, port, transport);
    }

    /** Nur für Tests: wie {@link #startForTest(String, int, ElmLink.Opener)}, aber mit eigenen Ordnern. */
    boolean startForTest(SessionHost env, String host, int port, ElmLink.Opener transport) {
        return start(env, host, port, transport);
    }

    /** @param transport Bluetooth-Öffner oder null für WLAN; gilt erst, wenn der Start angenommen ist (Review). */
    private boolean start(SessionHost env, String host, int port, ElmLink.Opener transport) {
        if (exclusiveRequest.get()) {
            toast("Diagnosevorgang läuft gerade");
            return false;
        }
        // Ab hier gehört der Transport zur neuen Sitzung; eine abgelehnte Anfrage ändert den laufenden nicht.
        // Ein noch laufender Aufbau der alten Sitzung (Bluetooth bis 8 s) endet sofort (Review).
        replaceTransport(transport);
        // Application-Context: ConnectivityManager hielt auf älteren Android-Versionen die Activity fest.
        connectivity = env.connectivity();
        File logDir = env.logDirectory();
        if (logDir != null) csv.setDirectory(logDir);
        // Sitzungswechsel und Live-Invalidierung teilen denselben kurzen Lock:
        // ein alter Poll-Thread darf keine Werte der neuen Sitzung leeren.
        final int session;
        synchronized (this) {
            session = sessionGeneration.incrementAndGet();
        }
        clearDiagnosisUiForSessionChange();
        userDisconnect = false;
        monitoring.set(false);
        // Neue Verbindung übernimmt niemals Livewerte oder Anzeigen aus dem Vorgänger.
        // Das neue Invalidierungsereignis bleibt gültig, selbst wenn das alte verworfen wurde.
        invalidateAllLive(session);
        fuelTrimTest.cancel();
        closeClient();
        state.driveCycleText = null;
        state.transmissionNote = null;
        if (listener != null) listener.onPassive(state);
        // Status vor „aktiv“ setzen, damit die Benachrichtigung nicht kurz „Getrennt“ zeigt.
        showStatusForConnection(session, "Verbinde mit " + target(host, port, transport) + " …");
        setActive(true);
        warnings.reset();
        warnings.evaluate();   // startet den Sekundentakt der Warnungen

        io.execute(() -> connectAndStart(session, host, port, transport));
        return true;
    }

    /**
     * ADR-005: Transport der aktuellen Sitzung (null = WLAN), nur um einen laufenden Aufbau beim Trennen oder bei
     * einer neuen Verbindung abzubrechen. Die Abläufe selbst bekommen ihren Transport als Parameter (Review: ein
     * gemeinsames Feld ließ eine ältere Sitzung den Transport der neuen lesen).
     */
    private final java.util.concurrent.atomic.AtomicReference<ElmLink.Opener> activeTransport =
            new java.util.concurrent.atomic.AtomicReference<>();

    private void replaceTransport(ElmLink.Opener next) {
        ElmLink.Opener old = activeTransport.getAndSet(next);
        if (old != null && old != next) old.cancel();
    }

    /**
     * Verbindet über einen gekoppelten Bluetooth-ELM327 (ADR-005). Der Aufrufer hat BLUETOOTH_CONNECT geprüft.
     * @return false, wenn nicht verbunden wurde (Diagnose läuft, Bluetooth aus, Berechtigung fehlt)
     */
    public boolean connectBluetooth(Context context, String address, String name) {
        ElmLink.Opener opener;
        try {
            opener = BluetoothLink.opener(context, address, name);
        } catch (IOException e) {
            toast(e.getMessage());
            return false;
        }
        return start(SessionHost.of(context), opener.describe(), 0, opener);
    }

    /** Kennung der aktuellen Sitzung; ändert sich mit jedem Verbinden und Trennen (Analyse erkennt neue Verbindungen). */
    public int sessionId() {
        return sessionGeneration.get();
    }

    /** true nach „Trennen“ durch den Benutzer – dann verbindet auch das automatische Verbinden nicht neu (ADR-006). */
    public boolean wasUserDisconnect() {
        return userDisconnect;
    }

    /** Vom Benutzer ausgelöstes Trennen (App oder Benachrichtigung). */
    public void disconnect() {
        disconnect(null);
    }

    /** @param reason optionaler Grund für die Konsole */
    public void disconnect(String reason) {
        final int session;
        synchronized (this) {
            session = sessionGeneration.incrementAndGet();
        }
        userDisconnect = true;
        clearDiagnosisUiForSessionChange();
        monitoring.set(false);
        protocolIsCan = null;
        clearLiveCache();
        fuelTrimTest.cancel();
        setFuel(FUEL_BUTTON, FUEL_READY);
        if (warmupCheck.isRunning()) finishWarmupCheck();
        showStatusForConnection(session, "Getrennt");
        invalidateAllLive(session);
        publishTransmissionNote(session, null);   // „aus – …“ gehört zur getrennten Verbindung (ADR-008)
        if (reason != null) append(reason);
        append("Verbindung getrennt");
        replaceTransport(null);   // laufenden Bluetooth-Aufbau abbrechen (Review)
        warnings.reset();
        closeClient();
        csv.flush();
        setActive(false);
    }

    private void connectAndStart(int session, String host, int port, ElmLink.Opener transport) {
        try {
            if (session != sessionGeneration.get()) return;
            // Protocol of a previous adapter/car must not be shown or used for this connection.
            protocolIsCan = null;
            driveCycle.reset();   // „seit Verbindungsaufbau“; der automatische Reconnect setzt nicht zurück
            showStatusForConnection(session, "Verbinde mit " + target(host, port, transport) + " …");
            long connectMs = connectWithFallback(host, port, session, transport);
            append((transport != null ? transport.describe() : "TCP") + " verbunden in " + connectMs + " ms");

            command(session, "ATZ", 3000);
            command(session, "ATE0", 1500);
            command(session, "ATL0", 1500);
            command(session, "ATS0", 1500);
            command(session, "ATH0", 1500);
            command(session, "ATAT1", 1500);
            command(session, "ATSP0", 1500);
            command(session, "ATST64", 1500);

            String atiRaw = command(session, "ATI", 1800).raw;
            elmId = ElmText.clean(atiRaw);
            adapterVoltage = ElmText.clean(command(session, "ATRV", 1800).raw);
            // Adapterkennung nur hier bei der Erstverbindung (der Reconnect sendet nur LinkPolicy.reconnectInit):
            // ATI von oben plus AT@1, beide über denselben gesperrten Sendeweg wie die übrige Initialisierung.
            // Die Kennung bricht die Verbindung nie ab: keine Antwort auf AT@1 wird nur protokolliert (ADR-009).
            append(AdapterFingerprint.readAtConnect(atiRaw, new InspectionReader.Transport() {
                @Override
                public String send(String cmd, int timeoutMs) throws IOException {
                    return command(session, cmd, timeoutMs).raw;
                }

                @Override
                public boolean resync() {
                    Elm327Client c = client;
                    return c != null && c.resync(1500);
                }
            }, this::append).logLine());

            detectPids(session);
            String dp = ElmText.clean(command(session, "ATDP", 1800).raw);
            String dpn = ElmText.clean(command(session, "ATDPN", 1800).raw);
            protocol = LinkPolicy.describeProtocol(dp, dpn);
            protocolIsCan = ObdParser.isCanProtocol(dpn);
            protocolNumber = dpn;
            // 11-bit-CAN: headers on, so the engine's answer (7E8) wins over the transmission's (7E9).
            String headers = LinkPolicy.liveHeaders(dpn);
            if (!"ATH0".equals(headers)) {
                command(session, headers, 1500);
                append("Live-Polling mit CAN-Header: Werte vom Motorsteuergerät (7E8) bevorzugt");
            }
            pollTimeouts.reset();
            showStatusForConnection(session, "Verbunden · " + elmId + " · " + protocol);
            append("Adapter: " + elmId);
            append("Protokoll: " + protocol);
            append("Versorgung: " + adapterVoltage);
            if (session != sessionGeneration.get()) return;
            monitoring.set(true);
            monitorLoop(session, host, port, transport);
        } catch (Exception e) {
            if (session != sessionGeneration.get()) return;
            ioErrors.incrementAndGet();
            append("Verbindungsfehler: " + e.getMessage());
            showStatusForConnection(session, "Verbindung fehlgeschlagen");
            invalidateAllLive(session);
            // Prüfen und Beenden unter demselben Lock wie der Sitzungswechsel in start(): verbindet der Benutzer
            // genau jetzt neu, darf dieser alte Thread den neuen Client nicht schließen und die neue Sitzung nicht
            // inaktiv setzen (Review 01.12.2026).
            synchronized (this) {
                if (session != sessionGeneration.get()) return;
                closeClient();
                setActive(false);
            }
            updateStats();
        }
    }

    private void detectPids(int session) throws IOException {
        Set<Integer> supported = new HashSet<>();
        Elm327Client.CommandResult p0 = command(session, "0100", 2500);
        supported.addAll(ObdParser.supportedPids(p0.raw, 0x00));
        if (supported.contains(0x20)) {
            Elm327Client.CommandResult p20 = command(session, "0120", 2500);
            supported.addAll(ObdParser.supportedPids(p20.raw, 0x20));
        }
        if (supported.contains(0x40)) {
            Elm327Client.CommandResult p40 = command(session, "0140", 2500);
            supported.addAll(ObdParser.supportedPids(p40.raw, 0x40));
        }

        driveCyclePid = supported.contains(0x41);
        activePids.clear();
        for (ObdPid pid : ObdPid.defaultPids()) {
            if (supported.isEmpty() ? ObdPid.isCore(pid.pid) : supported.contains(pid.pid)) activePids.add(pid);
        }
        append("Aktive Live-PIDs: " + activePids.size());
    }

    /**
     * Einen Messwert ungültig machen: kein alter Wert bleibt in Anzeige, Diagnosen oder Grafiken stehen.
     * Nur für die laufende Sitzung – ein abgelöster Poll-Thread darf den frischen Wert einer neuen Sitzung
     * nicht löschen (Review von #6).
     */
    private void invalidatePid(int session, int pid) {
        synchronized (this) {
            if (!SessionEpoch.matchesGeneration(session, sessionGeneration.get())) return;
            latestValues.remove(pid);
            latestSequences.remove(pid);
            latestAt.remove(pid);
        }
        rt.post(() -> {
            if (SessionEpoch.matchesGeneration(session, sessionGeneration.get())) markInvalid(pid);
        });
    }

    /** Live-Zwischenspeicher leeren (vorher an fünf Stellen kopiert). */
    private void clearLiveCache() {
        latestValues.clear();
        latestSequences.clear();
        latestAt.clear();
    }

    /** Alle Live-Werte ungültig – nur in der Sitzung des auslösenden Poll-/I/O-Vorgangs. */
    private void invalidateAllLive(int session) {
        synchronized (this) {
            if (!SessionEpoch.matchesGeneration(session, sessionGeneration.get())) return;
            clearLiveCache();
        }
        rt.post(() -> {
            if (!SessionEpoch.matchesGeneration(session, sessionGeneration.get())) return;
            for (Integer pid : LiveValues.markAllInvalid(state.pidTexts)) notifyInvalid(pid);
        });
    }

    /** Main-Thread. */
    private void markInvalid(int pid) {
        if (LiveValues.markInvalid(state.pidTexts, pid)) notifyInvalid(pid);
    }

    /** Main-Thread. */
    private void notifyInvalid(int pid) {
        warnings.onInvalid(pid);   // ungültige Daten nehmen eine Meldung sofort weg
        if (listener != null) {
            listener.onPidValue(pid, INVALID_TEXT);
            listener.onPidInvalid(pid);
        }
    }

    private long maxAgeMs(int key) {
        return ageLimit.of(key, fuelTrimTest.isRunning(), clockNow());
    }

    private void monitorLoop(int session, String host, int port, ElmLink.Opener transport) {
        int pollCycle = 0;
        // je Sitzung (ADR-008): gilt über automatische Neuverbindungen hinweg, eine Abschaltung also bis „Trennen“
        TransmissionLive.Schedule gearbox = new TransmissionLive.Schedule();
        publishTransmissionNote(session, null);
        while (monitoring.get() && !userDisconnect && session == sessionGeneration.get()) {
            // Age limit on every path (slow PIDs, paused polling during diagnoses, any future branch).
            for (Integer old : LiveValues.expired(latestAt, clockNow(), this::maxAgeMs)) {
                invalidatePid(session, old);
            }
            if (exclusiveRequest.get()) {
                ElmText.sleepQuiet(40);
                continue;
            }

            Elm327Client c = client;
            if (c == null || !c.isConnected()) {
                // Während des Reconnects kommen keine Messwerte, die den Puffer leeren würden.
                csv.flush();
                invalidateAllLive(session);
                reconnectAfterFailure(session, host, port, transport);
                continue;
            }

            int cycle = ++pollCycle;
            for (ObdPid pid : activePids) {
                if (!monitoring.get() || userDisconnect || exclusiveRequest.get()
                        || session != sessionGeneration.get()) break;
                if (!PollSchedule.shouldPoll(pid.pid, cycle, fuelTrimTest.isRunning())) continue;
                // ADR-008: Gang/ATF zwischen den PIDs, sobald fällig – nach einer ganzen Runde kamen sie am C350 nur
                // alle 3,8 s statt 2 s (22.11.2026). Verwarf der Block die Verbindung, endet die Runde.
                if (maybePollTransmission(session, gearbox)) {
                    if (!c.isConnected()) break;
                    ElmText.sleepQuiet(25);   // wie nach jeder PID: Abstand nach dem Header-Wechsel
                }

                // Freshness guard: a polled PID keeps a value only if THIS poll produced one. Every other way
                // out of the try block (NO DATA, link/parser error, timeout, I/O error, session change, a future
                // new branch) leaves it at "–" – the timeout branch once forgot this (review of #4).
                boolean fresh = false;
                long pollStart = eventClock();
                try {
                    int timeoutMs = firstRequestAfterInit ? LinkPolicy.FIRST_REQUEST_TIMEOUT_MS : LinkPolicy.POLL_TIMEOUT_MS;
                    Elm327Client.CommandResult r = command(session, pid.command(), timeoutMs);
                    firstRequestAfterInit = false;
                    pollTimeouts.onResponse();
                    PollOutcome.Result result = PollOutcome.classify(pid, r.raw);
                    if (!result.outcome.isValue()) {
                        if (result.outcome == PollOutcome.LINK_ERROR) ioErrors.incrementAndGet();
                        else if (result.outcome == PollOutcome.NO_DATA) noData.incrementAndGet();
                        else parserErrors.incrementAndGet();
                        logEvent(session, pid.pid, pid.label, r.elapsedMs, outcomeText(result.outcome) + " "
                                + ElmText.clean(r.raw));
                        continue;
                    }
                    if (!publishLive(session, pid, result.value, pid.format(result.value), r.elapsedMs, r.raw, true)) break;
                    fresh = true;
                    updateStats();
                } catch (SocketTimeoutException e) {
                    timeouts.incrementAndGet();
                    firstRequestAfterInit = false;
                    // No answer is not a value: "–" at once, not only after the resync wait below.
                    invalidatePid(session, pid.pid);
                    // Auf den verspäteten '>'-Prompt warten; erst bei wiederholtem
                    // Timeout oder fehlgeschlagener Resynchronisation neu verbinden.
                    boolean resynced = c.resync(1500);
                    logEvent(session, pid.pid, pid.label, eventClock() - pollStart,
                            "Timeout" + (resynced ? ", Prompt resynchronisiert" : ", kein Prompt"));
                    if (pollTimeouts.onTimeout(resynced)) {
                        append("Timeout bei " + pid.command() + " (" + pollTimeouts.consecutive()
                                + "× in Folge" + (resynced ? "" : ", kein Prompt") + ") · Verbindung wird neu aufgebaut");
                        pollTimeouts.reset();
                        cancelFuelTrimForConnectionLoss("Timeout");
                        closeClientIfCurrent(c);
                        updateStats();
                        break;
                    }
                    append("Timeout bei " + pid.command() + " · Prompt resynchronisiert, Verbindung bleibt");
                    updateStats();
                    continue;
                } catch (IOException e) {
                    // Nach „Trennen“/neuer Session ist der Socketabbruch erwartet, kein Fehler. Ebenso, wenn eine
                    // Diagnose die Verbindung verworfen hat, während dieser Thread an der Sperre des Clients wartete:
                    // sie hat den Grund schon gemeldet (Review 01.12.2026).
                    if (userDisconnect || session != sessionGeneration.get() || client != c) break;
                    ioErrors.incrementAndGet();
                    logEvent(session, pid.pid, pid.label, eventClock() - pollStart, "I/O-Fehler: " + e.getMessage());
                    append("I/O: " + e.getMessage());
                    cancelFuelTrimForConnectionLoss("Verbindungsfehler");
                    closeClientIfCurrent(c);
                    updateStats();
                    break;
                } finally {
                    if (!fresh) invalidatePid(session, pid.pid);
                }
                ElmText.sleepQuiet(25);
            }
            maybePollTransmission(session, gearbox);   // Rückfall, falls die Runde keine PID abfragte
            if (driveCyclePid && cycle % DRIVE_CYCLE_EVERY == 0 && monitoring.get() && !userDisconnect
                    && !exclusiveRequest.get() && session == sessionGeneration.get()) {
                Elm327Client current = client;
                if (current != null && current.isConnected()) pollDriveCycle(session, current);
            }
            updatePassiveDiagnostics(session);
            ElmText.sleepQuiet(70);
        }
    }

    /**
     * Gültigen Live-Wert veröffentlichen: Zwischenspeicher mit Alterslimit, CSV, Warnungen, Anzeige.
     * @param ownRequest true für den ersten Wert einer Anfrage: zählt in der Statistik und trägt die Rohantwort ins
     *                   CSV; weitere Werte derselben Antwort (Gang neben ATF) zählen nicht doppelt
     * @return false nach einem Sitzungswechsel (dann wurde nichts veröffentlicht)
     */
    boolean publishLive(int session, ObdPid pid, double value, String text, long latency, String raw,
            boolean ownRequest) {
        if (ownRequest) {
            samples.incrementAndGet();
            totalLatency.addAndGet(latency);
        }
        // Sessionwechsel und Veröffentlichung der drei Metadaten sind atomar:
        // eine verspätete Antwort darf die Live-Cachewerte der neuen Verbindung nicht überschreiben.
        synchronized (this) {
            if (!SessionEpoch.matchesGeneration(session, sessionGeneration.get())) return false;
            latestValues.put(pid.pid, value);
            latestSequences.put(pid.pid, telemetrySequence.incrementAndGet());
            latestAt.put(pid.pid, clockNow());
            // Unter demselben Lock wie die Generationsprüfung: ein später Wert der alten Verbindung darf nach
            // driveCycle.reset() (connectAndStart, nach dem Generationswechsel) nicht mehr ankommen (Review PR #71).
            driveCycle.onSample(pid.pid, value);   // wertet nur 01 03/05/0C/0D aus, sendet nichts, kein I/O
        }
        // CSV nicht unter dem Sitzungs-Lock schreiben (Dateisystem-I/O).
        if (!SessionEpoch.matchesGeneration(session, sessionGeneration.get())) return false;
        csv.record(System.currentTimeMillis(), pid, value, latency, ownRequest ? raw : "");
        rt.post(() -> {
            if (session != sessionGeneration.get()) return;
            state.pidTexts.put(pid.pid, text);
            if (ownRequest) {
                if (state.latencies.size() >= LATENCY_POINTS) state.latencies.removeFirst();
                state.latencies.addLast(latency);
            }
            warnings.onSample(pid.pid, value);
            if (listener != null) {
                listener.onPidValue(pid.pid, text);
                listener.onPidSample(pid.pid, value);
                if (ownRequest) listener.onLatency(latency);
            }
        });
        return true;
    }

    /**
     * Getriebe-live, wenn eingeschaltet, auf 11-bit-CAN und fällig (Live-Thread, ADR-008). Nicht als erste Anfrage
     * nach einem (Neu-)Aufbau: die erste Antwort darf lange dauern ({@link LinkPolicy#FIRST_REQUEST_TIMEOUT_MS}), die
     * kurzen Fristen der Getriebe-Sequenz würden sie als Fehlschlag zählen.
     * @return true, wenn die Sequenz lief
     */
    private boolean maybePollTransmission(int session, TransmissionLive.Schedule gearbox) {
        if (!transmissionLive || firstRequestAfterInit || !monitoring.get() || userDisconnect || exclusiveRequest.get()
                || session != sessionGeneration.get()) {
            return false;
        }
        if (!LinkPolicy.isCan11Bit(protocolNumber)) {
            if (gearbox.noteNoCanOnce()) publishTransmissionNote(session, "aus – nur über CAN 11 bit");
            return false;
        }
        if (!gearbox.due(clockNow())) return false;
        Elm327Client current = client;
        if (current == null || !current.isConnected()) return false;
        pollTransmission(session, current, gearbox);
        return true;
    }

    /**
     * ADR-008: Gang und ATF im Live-Thread (eigene Schlüssel, Alterslimit wie alle Live-Werte). Verbindung verloren
     * oder Header nicht zurück → Verbindung verworfen und Getriebe-live für die Sitzung aus; wiederholt keine gültige
     * Antwort → ebenfalls aus.
     */
    private void pollTransmission(int session, Elm327Client c, TransmissionLive.Schedule schedule) {
        schedule.started(clockNow());
        long start = eventClock();
        TransmissionLive.Sample s;
        try {
            s = TransmissionLive.poll(c, () -> closeClientIfCurrent(c));
        } catch (TransmissionLive.HeaderNotRestored e) {
            // Verbindung stand, aber der Header ist nicht sicher 7DF: Verbindung ist verworfen, Getriebe live aus
            if (userDisconnect || session != sessionGeneration.get()) return;
            logEvent(session, TransmissionLive.KEY_ATF, TransmissionLive.ATF_PID.label, eventClock() - start,
                    "Header-Rückweg gescheitert: " + e.getMessage());
            timeouts.incrementAndGet();
            schedule.onDropped(e.getMessage());
            invalidateTransmission(session);
            append("Getriebe live: " + schedule.offReason() + " · Verbindung wird neu aufgebaut, Getriebe live für "
                    + "diese Sitzung aus (ADR-008)");
            publishTransmissionNote(session, "aus – Header-Rückweg gescheitert");
            cancelFuelTrimForConnectionLoss("Verbindungsfehler");
            updateStats();
            return;
        } catch (IOException e) {
            // Verbindungsabriss mitten in der Sequenz: normaler Neuaufbau, Getriebe live bleibt an
            if (userDisconnect || session != sessionGeneration.get()) return;
            ioErrors.incrementAndGet();
            logEvent(session, TransmissionLive.KEY_ATF, TransmissionLive.ATF_PID.label, eventClock() - start,
                    "I/O-Fehler: " + e.getMessage());
            invalidateTransmission(session);
            append("I/O: " + e.getMessage());
            cancelFuelTrimForConnectionLoss("Verbindungsfehler");
            updateStats();
            return;
        }
        long sequenceMs = eventClock() - start;
        if (!s.valid()) {
            logEvent(session, TransmissionLive.KEY_ATF, TransmissionLive.ATF_PID.label, sequenceMs,
                    "keine gültige Antwort (" + s.problem + ")");
        } else if (sequenceMs - s.elapsedMs > TransmissionLive.SLOW_SEQUENCE_MS) {
            // latency_ms der ATF-Zeile misst nur 21 30; die Header-Wechsel davor und danach stehen hier
            logEvent(session, TransmissionLive.KEY_ATF, TransmissionLive.ATF_PID.label, sequenceMs,
                    "Sequenz ATSH7E1/21 30/ATSH7DF langsam (21 30: " + s.elapsedMs + " ms)");
        }
        if (s.timedOut) {
            // Gezählt, aber nicht im Verbindungszähler der PIDs: antwortet nur das Getriebe nicht, ist die Verbindung
            // in Ordnung – die Abschaltung nach MAX_FAILURES regelt das (Review: sonst setzte die nächste PID den
            // Zähler zurück, und eine Getriebe-Zeitüberschreitung sollte ohnehin keinen Neuaufbau auslösen).
            timeouts.incrementAndGet();
        } else {
            pollTimeouts.onResponse();
        }
        if (schedule.onResult(s.valid(), s.problem)) {
            append("Getriebe live: " + schedule.offReason() + " · für diese Sitzung aus (ADR-008)");
            publishTransmissionNote(session, "aus – Getriebe antwortet nicht");
        }
        // ATF trägt Statistik und Rohantwort, der Gang aus derselben Antwort nicht noch einmal
        boolean atfShown = s.celsius != null && publishLive(session, TransmissionLive.ATF_PID, s.celsius,
                TransmissionLive.ATF_PID.format(s.celsius), s.elapsedMs, s.raw, true);
        if (!atfShown) invalidatePid(session, TransmissionLive.KEY_ATF);
        if (s.gear == null || !publishLive(session, TransmissionLive.GEAR_PID, s.gearNumber, s.gear, s.elapsedMs,
                s.raw, !atfShown)) {
            invalidatePid(session, TransmissionLive.KEY_GEAR);
        }
        updateStats();
    }

    private void invalidateTransmission(int session) {
        invalidatePid(session, TransmissionLive.KEY_ATF);
        invalidatePid(session, TransmissionLive.KEY_GEAR);
    }

    /** Hinweis zu Getriebe-live für die Anzeige (null = läuft bzw. nicht eingeschaltet). */
    private void publishTransmissionNote(int session, String note) {
        rt.post(() -> {
            if (session != sessionGeneration.get()) return;
            state.transmissionNote = note;
            if (listener != null) listener.onPassive(state);
        });
    }

    /** 01 41 im langsamen Takt: welche Monitore in dieser Fahrt schon abgeschlossen sind. */
    private void pollDriveCycle(int session, Elm327Client c) {
        long start = eventClock();
        try {
            Elm327Client.CommandResult r = command(session, "0141", LinkPolicy.POLL_TIMEOUT_MS);
            pollTimeouts.onResponse();
            Readiness cycle = Readiness.parseDriveCycle(r.raw);
            if (cycle == null || cycle.monitors.isEmpty()) return;
            final String text = "Fahrzyklus (01 41): " + cycle.summary();
            rt.post(() -> {
                if (session != sessionGeneration.get() || userDisconnect) return;
                state.driveCycleText = text;
                if (listener != null) listener.onPassive(state);
            });
        } catch (SocketTimeoutException e) {
            timeouts.incrementAndGet();
            boolean resynced = c.resync(1500);
            logEvent(session, 0x41, "Fahrzyklus (01 41)", eventClock() - start,
                    "Timeout" + (resynced ? ", Prompt resynchronisiert" : ", kein Prompt"));
            if (pollTimeouts.onTimeout(resynced)) {
                append("Timeout bei 0141 · Verbindung wird neu aufgebaut");
                pollTimeouts.reset();
                cancelFuelTrimForConnectionLoss("Timeout");
                closeClientIfCurrent(c);
            }
            updateStats();
        } catch (IOException e) {
            if (userDisconnect || session != sessionGeneration.get()) return;
            ioErrors.incrementAndGet();
            append("I/O: " + e.getMessage());
            cancelFuelTrimForConnectionLoss("Verbindungsfehler");
            closeClientIfCurrent(c);
            updateStats();
        }
    }

    /** Diagnoseabläufe; greifen über diesen Host auf die Sitzung zu. */
    private final DiagnosticJobs jobs = new DiagnosticJobs(new DiagnosticJobs.Host() {
        @Override public void log(String line) { append(line); }
        @Override public Elm327Client.CommandResult diag(Elm327Client c, String cmd, int timeoutMs) throws IOException {
            return diagCommand(c, cmd, timeoutMs);
        }
        @Override public void drop(Elm327Client c) { closeClientIfCurrent(c); }
        @Override public String protocolNumber() { return protocolNumber; }
        @Override public String protocol() { return protocol; }
        @Override public Boolean protocolIsCan() { return protocolIsCan; }
        @Override public void countTimeouts(long n) { timeouts.addAndGet(n); }
        @Override public void countIoError() { ioErrors.incrementAndGet(); }
        @Override public void status(String text) {
            int generation = activeDiagnosisGeneration;
            long token = activeDiagnosisToken;
            if (generation >= 0) showStatusForDiagnosis(generation, token, text);
        }
        @Override public boolean starterCancelled() { return starterCancel; }
        @Override public boolean dtcCancelled() { return dtcAbortRequested; }
        @Override public String previousMixtureAdaptation() { return readStore(mixtureFile); }
        @Override public void saveMixtureAdaptation(String text) { writeStore(mixtureFile, text, "Gemischadaption"); }
        @Override public String previousCatalyst() { return readStore(catalystFile); }
        @Override public void saveCatalyst(String text) { writeStore(catalystFile, text, "Katalysator-Verlauf"); }
        @Override public String driveCycleSummary() { return driveCycle.summary(); }
        @Override public double liveCoolant() {
            Double v = LiveValues.fresh(latestValues, latestAt, 0x05, clockNow(), ObdSession.this::maxAgeMs);
            return v == null ? Double.NaN : v;
        }
        @Override public double recentAmbient() { return ObdSession.this.recentAmbient(); }
        @Override public boolean livePid(int pid) { return activePids.isEmpty() || containsPid(pid); }
        @Override public long now() { return clockNow(); }
    });

    private void reconnectAfterFailure(int session, String host, int port, ElmLink.Opener transport) {
        if (userDisconnect || !monitoring.get() || session != sessionGeneration.get()) return;
        showStatusForConnection(session, "Verbindung unterbrochen · Reconnect …");
        long start = eventClock();
        logEvent(session, -1, "Verbindung", 0, "unterbrochen, Neuaufbau beginnt");
        try {
            ElmText.sleepQuiet(2000);
            if (session != sessionGeneration.get()) return;
            connectWithFallback(host, port, session, transport);
            for (String init : LinkPolicy.reconnectInit(protocolNumber)) {
                command(session, init, 1500);
            }
            synchronized (this) {
                if (!SessionEpoch.matchesGeneration(session, sessionGeneration.get()) || userDisconnect) return;
                pollTimeouts.reset();
                firstRequestAfterInit = true;
                clearLiveCache();
            }
            showStatusForConnection(session, "Wieder verbunden · " + protocol);
            append("Auto-Reconnect erfolgreich");
            logEvent(session, -1, "Verbindung", eventClock() - start, "Neuaufbau erfolgreich");
        } catch (Exception e) {
            if (session != sessionGeneration.get()) return;
            logEvent(session, -1, "Verbindung", eventClock() - start, "Neuaufbau gescheitert: " + e.getMessage());
            ioErrors.incrementAndGet();
            closeClientForSession(session);
            updateStats();
        }
    }

    private Elm327Client.CommandResult command(int session, String cmd, int timeoutMs) throws IOException {
        final Elm327Client c;
        synchronized (this) {
            if (session != sessionGeneration.get()) throw new IOException("Veraltete Diagnose-Session");
            c = client;
        }
        if (c == null) throw new IOException("Nicht verbunden");
        return c.sendCommand(cmd, timeoutMs);
    }

    // ---------------------------------------------------------------- Diagnosen

    public void readDtcs() {
        runExclusiveDiagnosis(Op.DTC, "OBD-II Fehlercodes", jobs::readDtcReport);
    }

    /** True, solange ein DTC-Auftrag einschließlich seiner Abbruchphase exklusiv arbeitet. */
    public boolean isDtcScanBusy() {
        return exclusiveRequest.get() && activeDiagnosisOp == Op.DTC;
    }

    public boolean isDtcCancellationPending() {
        return isDtcScanBusy() && dtcAbortRequested;
    }

    /**
     * Stoppt genau den laufenden DTC-Scan. Anders als Trennen bleibt die Sitzung aktiv:
     * der Socket wird geschlossen, damit ein blockierender Read sofort endet; erst nach
     * Freigabe der exklusiven Sperre darf der Poll-Thread automatisch neu verbinden.
     * Keine ELM-Kommandos, keine Fahrzeug-Schreibbefehle und kein automatischer DTC-Neustart.
     */
    public boolean cancelDtcScan() {
        final Elm327Client toClose;
        final int acceptedSession;
        final long cancelToken;
        synchronized (this) {
            if (!isDtcScanBusy() || dtcAbortRequested || diagnosisFinished) return false;
            if (!diagnosisIsCurrent(activeDiagnosisGeneration)) return false;
            dtcAbortRequested = true;
            acceptedSession = activeDiagnosisGeneration;
            cancelToken = diagnosisToken.incrementAndGet();
            toClose = activeDiagnosisClient;
        }
        setBusyForDiagnosis(acceptedSession, cancelToken, Op.DTC, true);
        showStatusForDiagnosis(acceptedSession, cancelToken, "DTC-Scan wird abgebrochen …");
        append("DTC-Scan: Abbruch angefordert; Adapter wird neu verbunden");
        if (toClose != null) closeClientIfCurrent(toClose);
        return true;
    }

    public void runMisfireAnalysis() {
        runExclusiveDiagnosis(Op.MISFIRE, "Aussetzer-Analyse", jobs::readMisfires);
    }

    public void runMonitorTests() {
        runExclusiveDiagnosis(Op.MONITOR_TESTS, "Monitortests (Mode 06)", jobs::readMonitorTests);
    }

    public void runInspectionCheck() {
        runExclusiveDiagnosis(Op.INSPECTION, "HU/AU-Vorab-Check", jobs::readInspection);
    }

    /** Fahrzeugprofil: Unterstützungs-Bitmaps 01/06/09 je Steuergerät (nur Lesen). */
    public void runVehicleProfile() {
        runExclusiveDiagnosis(Op.PROFILE, "Fahrzeugprofil", jobs::readVehicleProfile);
    }

    /** ATF-Temperatur der 7G-Tronic auf Knopfdruck (ADR-001). */
    public void runAtfTemperature() {
        runExclusiveDiagnosis(Op.ATF, "ATF-Temperatur (7G-Tronic)", jobs::readAtfTemperature);
    }

    /** Außentemperatur aus dem Live-Polling nur, wenn sie frisch ist. */
    static final long STARTER_AMBIENT_MAX_AGE_MS = 120_000;
    private volatile boolean starterCancel;
    private volatile boolean starterRunning;

    /**
     * Starter- und Batterietest (nur ATRV, liest die Adapterspannung, nichts am Fahrzeug): Ruhespannung,
     * Einbruch beim Anlassen, Ladespannung. Läuft er schon, bricht ein zweiter Aufruf ihn ab.
     */
    public void toggleStarterTest() {
        if (starterRunning) {
            starterCancel = true;
            showStatus("Starttest wird abgebrochen …");
            return;
        }
        starterCancel = false;
        // Schon ab der Annahme als laufend gelten: ein zweiter Druck, während der Auftrag noch wartet (laufende
        // Abfrage, synchronized), bricht ab statt „läuft bereits“ zu melden.
        starterRunning = true;
        if (!runExclusiveDiagnosis(Op.STARTER, "Starttest", this::readStarterTest)) starterRunning = false;
    }

    public boolean isStarterTestRunning() {
        return starterRunning;
    }

    private double recentAmbient() {
        Double v = latestValues.get(0x46);
        Long at = latestAt.get(0x46);
        if (v == null || at == null || clockNow() - at > STARTER_AMBIENT_MAX_AGE_MS) return Double.NaN;
        return v;
    }

    private String readStarterTest(Elm327Client c) throws IOException {
        starterRunning = true;
        try {
            return jobs.readStarterTest(c);
        } finally {
            starterRunning = false;
            starterCancel = false;
        }
    }

    /** Bus-Botschaften am OBD-Port passiv mitlesen (ADR-002): sendet nichts an das Fahrzeug. */
    public void runCanMonitor() {
        runExclusiveDiagnosis(Op.CAN_MONITOR, "Bus mitlesen", jobs::readCanMonitor);
    }

    /** ADR-004: Testfreigabe, ausgeliefert aus; die Apps setzen sie aus ihren Einstellungen. */
    private volatile boolean adr004Enabled;

    public void setAdr004Enabled(boolean enabled) {
        adr004Enabled = enabled;
    }

    public boolean isAdr004Enabled() {
        return adr004Enabled;
    }

    /** Kennung von Motor und Getriebe und Getriebe-Fehlerspeicher (ADR-004, nur lesend, nur mit Testfreigabe). */
    public void runKwpIdentDtc() {
        if (!adr004Enabled) {
            toast("Herstellerabfragen (ADR-004) sind in den Einstellungen ausgeschaltet");
            return;
        }
        runExclusiveDiagnosis(Op.KWP, "Kennung + Getriebe-Fehler (ADR-004)", jobs::readKwpIdentDtc);
    }

    private java.io.File mixtureFile;
    private java.io.File catalystFile;

    /** Ablage im App-Speicher: Verlauf der Gemischadaption und des Katalysators (Mode 06). */
    public void attachStores(Context context) {
        attachStores(SessionHost.of(context));
    }

    void attachStores(SessionHost env) {
        java.io.File dir = env.filesDir();
        if (dir == null) return;
        mixtureFile = new java.io.File(dir, "gemischadaption.txt");
        catalystFile = new java.io.File(dir, "katalysator.txt");
        // Ablage der verworfenen Kennungssuche (ADR-007, bis 1.13.x) aufräumen
        java.io.File old = new java.io.File(dir, "kennungssuche.txt");
        if (old.isFile() && !old.delete()) append("Alte Datei kennungssuche.txt nicht gelöscht");
    }


    private static String readStore(java.io.File f) {
        if (f == null || !f.isFile()) return null;
        try {
            return new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private void writeStore(java.io.File f, String text, String what) {
        if (f == null) return;
        try {
            java.nio.file.Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            append(what + " nicht gespeichert: " + e.getMessage());
        }
    }

    private interface Diagnosis {
        String run(Elm327Client c) throws IOException;
    }

    /**
     * Führt eine Read-Only-Diagnose mit exklusivem Adapterzugriff aus (Live-Polling pausiert)
     * und zeigt das Ergebnis als Dialog. Timeouts werden wie beim DTC-Scan behandelt.
     */
    /** @return false, wenn der Auftrag nicht angenommen wurde (keine Verbindung, anderer Vorgang läuft) */
    private boolean runExclusiveDiagnosis(Op op, String title, Diagnosis job) {
        Elm327Client c = client;
        if (c == null || !c.isConnected()) {
            toast("Keine ELM327-Verbindung");
            return false;
        }
        if (fuelTrimTest.isRunning()) {
            toast("Fuel-Trim-Test läuft – bitte zuerst beenden");
            return false;
        }
        if (!exclusiveRequest.compareAndSet(false, true)) {
            toast("Diagnosevorgang läuft bereits");
            return false;
        }
        final int acceptedSession = sessionGeneration.get();
        final long acceptedToken = diagnosisToken.incrementAndGet();
        activeDiagnosisGeneration = acceptedSession;
        activeDiagnosisToken = acceptedToken;
        activeDiagnosisClient = c;
        activeDiagnosisOp = op;
        dtcAbortRequested = false;
        synchronized (this) {
            diagnosisFinished = false;
        }
        setBusyForDiagnosis(acceptedSession, acceptedToken, op, true);
        showStatusForDiagnosis(acceptedSession, acceptedToken, title + " läuft …");

        final long diagnosisStart = eventClock();
        logEvent(acceptedSession, -1, title, 0, "Diagnose beginnt, Live-Abfrage pausiert");
        io.execute(() -> {
            String report;
            boolean canceled;
            long completionToken;
            IOException restoreFailed = null;
            try {
                synchronized (c) {
                    enterDiagnosis(c);
                    try {
                        report = job.run(c);
                    } finally {
                        // Auch nach einem Parserfehler. Scheitert nur das Zurückstellen (ATH1, z. B. Unterspannung
                        // direkt nach dem Starttest), bleibt das fertige Ergebnis gültig; die Verbindung wird
                        // verworfen und beim Neuaufbau ohnehin richtig eingestellt (Review 01.12.2026).
                        if (c.isConnected()) {
                            try {
                                leaveDiagnosis(c);
                            } catch (IOException e) {
                                restoreFailed = e;
                            }
                        }
                    }
                }
                if (restoreFailed != null) {
                    if (!dtcAbortRequested) ioErrors.incrementAndGet();
                    append(title + ": Live-Einstellung nicht bestätigt (" + restoreFailed.getMessage()
                            + ") · Verbindung wird neu aufgebaut");
                    closeClientIfCurrent(c);
                }
                // Review #35–#37: Ab hier ist das Ergebnis vollständig; STOP kommt zu spät und verwirft es nicht.
                synchronized (ObdSession.this) {
                    diagnosisFinished = true;
                }
                if (!dtcAbortRequested) append(title + " abgeschlossen");
            } catch (SocketTimeoutException e) {
                if (!dtcAbortRequested) {
                    timeouts.incrementAndGet();
                    append(title + ": Timeout · Verbindung wird neu synchronisiert");
                }
                closeClientIfCurrent(c);
                report = title + " abgebrochen: Timeout.\nDie Verbindung wird neu aufgebaut.";
            } catch (IOException e) {
                if (!dtcAbortRequested) ioErrors.incrementAndGet();
                closeClientIfCurrent(c);
                report = title + " fehlgeschlagen:\n" + e.getMessage();
            } catch (RuntimeException e) {
                if (!dtcAbortRequested) parserErrors.incrementAndGet();
                report = title + " fehlgeschlagen (Auswertung):\n" + e;
                // Header nicht zurückgestellt: mit Diagnose-Headern weiterpollen hieße falsche Zuordnung → neu aufbauen
                if (restoreFailed != null) closeClientIfCurrent(c);
            } finally {
                // Synchronisation mit cancelDtcScan: kein Abbruch nach Abschluss und
                // keine neue Diagnose, bevor der alte Auftrag den Adapter freigegeben hat.
                synchronized (ObdSession.this) {
                    canceled = op == Op.DTC && dtcAbortRequested;
                    completionToken = canceled ? diagnosisToken.get() : acceptedToken;
                    activeDiagnosisGeneration = -1;
                    activeDiagnosisClient = null;
                    activeDiagnosisOp = null;
                    exclusiveRequest.set(false);
                    if (op == Op.STARTER) {
                        starterRunning = false;
                        starterCancel = false;
                    }
                }
                // nicht unter dem Sitzungs-Lock (Dateisystem-I/O)
                logEvent(acceptedSession, -1, title, eventClock() - diagnosisStart,
                        "Diagnose beendet, Live-Abfrage läuft weiter");
            }
            // Nur ein Sitzungswechsel verwirft das Ergebnis. Eine inzwischen angenommene neue Diagnose
            // (neues Token) verdrängt nur Spinner und Status, nicht das fertige Ergebnis (Review #35–#37).
            if (!diagnosisIsCurrent(acceptedSession)) return;
            setBusyForDiagnosis(acceptedSession, completionToken, op, false);
            if (canceled) {
                showStatusForDiagnosis(acceptedSession, completionToken,
                        "DTC-Scan abgebrochen · Verbindung wird neu aufgebaut …");
                updateStats();
                return; // kein Dialog, kein Prüfplaneintrag, kein Wiederholen von 03/07/0A
            }
            showStatusForDiagnosis(acceptedSession, completionToken,
                    statusAfterDiagnosis(title + " beendet · Reconnect läuft …"));
            updateStats();
            showResultForDiagnosis(acceptedSession, op, title, report);
        });
        return true;
    }

    /** Diagnose-Parser erwarten Antworten ohne Header; das Live-Polling auf 11-bit-CAN läuft mit ATH1. */
    private void enterDiagnosis(Elm327Client c) throws IOException {
        if (!LinkPolicy.DIAG_HEADERS.equals(LinkPolicy.liveHeaders(protocolNumber))) {
            c.sendCommand(LinkPolicy.DIAG_HEADERS, 1500);
        }
    }

    /**
     * Header-Zustand des Live-Pollings wiederherstellen. Schlägt das fehl, fliegt eine IOException und die
     * Verbindung wird verworfen; der Reconnect stellt den Zustand über {@link LinkPolicy#reconnectInit} her.
     */
    private void leaveDiagnosis(Elm327Client c) throws IOException {
        String live = LinkPolicy.liveHeaders(protocolNumber);
        if (!LinkPolicy.DIAG_HEADERS.equals(live)) c.sendCommand(live, 1500);
    }

    private String statusAfterDiagnosis(String reconnecting) {
        Elm327Client current = client;
        return current != null && current.isConnected()
                ? "Verbunden · " + elmId + " · " + protocol
                : reconnecting;
    }

    private Elm327Client.CommandResult diagCommand(Elm327Client c, String cmd, int timeoutMs) throws IOException {
        Elm327Client.CommandResult r = c.sendCommand(cmd, timeoutMs);
        append(cmd + " → " + ElmText.clean(r.raw));
        ElmText.sleepQuiet(60);
        return r;
    }

    private boolean containsPid(int pid) {
        for (ObdPid p : activePids) if (p.pid == pid) return true;
        return false;
    }

    // ---------------------------------------------------------------- Fuel-Trim-Test

    public void toggleFuelTrimTest() {
        if (fuelTrimTest.isRunning()) {
            fuelTrimTest.cancel();
            setFuel(FUEL_BUTTON, "Fuel-Trim-Test: abgebrochen");
            append("Fuel-Trim-Test abgebrochen");
            return;
        }

        Elm327Client c = client;
        if (c == null || !c.isConnected()) {
            toast("Keine ELM327-Verbindung");
            return;
        }

        Double rpm = latestValues.get(0x0C);
        if (rpm == null || rpm < 300.0) {
            showDialog("Fuel-Trim-Test", "Der Motor muss laufen. Bitte Motor starten und anschließend den Test erneut beginnen.");
            return;
        }

        if (latestValues.get(0x06) == null || latestValues.get(0x07) == null
                || latestValues.get(0x08) == null || latestValues.get(0x09) == null) {
            showDialog("Fuel-Trim-Test", "STFT/LTFT für beide Bänke sind noch nicht vollständig verfügbar. "
                    + "Bitte die Live-Daten kurz weiterlaufen lassen und den Test erneut starten.");
            return;
        }

        Double coolant = latestValues.get(0x05);
        if (coolant == null || coolant < 80.0) {
            String value = coolant == null ? "unbekannt" : String.format(Locale.GERMANY, "%.0f °C", coolant);
            showDialog("Motor noch nicht warm", "Kühlmittel aktuell: " + value
                    + "\n\nFür einen aussagekräftigen Fuel-Trim-Test werden mindestens etwa 80 °C empfohlen. "
                    + "Der Test wurde noch nicht gestartet.");
            return;
        }

        fuelTrimTest.start();
        setFuel("Test abbrechen", "Fuel-Trim-Test: Leerlauf stabilisieren …");
        append("Passiver Fuel-Trim-Test gestartet");
        showDialog("Fuel-Trim-Test gestartet", "1. Fahrzeug stehen lassen und stabilen Leerlauf halten.\n"
                + "2. Die App misst automatisch 20 Sekunden.\n"
                + "3. Danach wirst du aufgefordert, die Drehzahl manuell bei ca. 2500 U/min zu halten.\n\n"
                + "Die App steuert keinerlei Stellglieder und verändert keine Fahrzeugkonfiguration.");
    }

    private void updatePassiveDiagnostics(int session) {
        if (!SessionEpoch.matchesGeneration(session, sessionGeneration.get())) return;
        OperatingState op = OperatingState.of(latestValues.get(0x0C));
        final boolean koeo = op.koeo;
        final String stateText = op.text;
        final int stateColor = op.color;
        final String voltageText = op.voltageText(latestValues.get(0x42));

        FuelTrimTest.Update testUpdate = fuelTrimTest.tick(
                latestValues, latestSequences, clockNow());
        FuelTrimTest.Stage stage = fuelTrimTest.getStage();
        final boolean showTest = fuelTrimTest.isRunning()
                || stage == FuelTrimTest.Stage.DONE || stage == FuelTrimTest.Stage.FAILED;
        final String warmupText = warmupCheck.tick(latestValues, clockNow());

        rt.post(() -> {
            if (!SessionEpoch.matchesGeneration(session, sessionGeneration.get())) return;
            state.operatingText = stateText;
            state.operatingColor = stateColor;
            state.voltageText = voltageText;
            state.koeo = koeo;
            if (warmupText != null && warmupCheck.isRunning()) state.warmupStatus = warmupText;

            FuelTrimTest.Display fuel = FuelTrimTest.display(koeo, showTest, testUpdate);
            if (fuel.button != null) state.fuelButton = fuel.button;
            state.fuelStatus = fuel.status;
            if (listener != null) {
                listener.onPassive(state);
                listener.onFuelTest(state.fuelButton, state.fuelStatus);
            }
        });

        if (!SessionEpoch.matchesGeneration(session, sessionGeneration.get())) return;
        if (testUpdate.prompt2500) {
            showDialogForConnection(session, "Leerlaufmessung abgeschlossen", "Jetzt die Motordrehzahl manuell auf etwa 2300–2700 U/min anheben und konstant halten. "
                    + "Die zweite Messphase startet automatisch, sobald die Drehzahl stabil ist.");
        }
        if (testUpdate.failed) append("Fuel-Trim-Test " + testUpdate.status);
        if (testUpdate.completed && testUpdate.report != null) {
            append("Fuel-Trim-Test abgeschlossen");
            showDialogForConnection(session, "Fuel-Trim-Auswertung", testUpdate.report);
        }
    }

    // ---------------------------------------------------------------- Warmlauf-Check

    /** Startet den passiven Warmlauf-Check oder beendet ihn mit Bericht. Main-Thread. */
    public void toggleWarmupCheck() {
        if (warmupCheck.isRunning()) {
            finishWarmupCheck();
            return;
        }
        Elm327Client c = client;
        if (c == null || !c.isConnected()) {
            toast("Keine ELM327-Verbindung");
            return;
        }
        if (!activePids.isEmpty() && !containsPid(0x05)) {
            showDialog("Warmlauf-Check", "Das Steuergerät meldet keine Kühlmitteltemperatur (PID 05).");
            return;
        }
        warmupCheck.start(clockNow());
        state.warmupButton = "Warmlauf-Check beenden";
        state.warmupStatus = "Warmlauf: Start …";
        if (listener != null) listener.onPassive(state);
        append("Warmlauf-Check gestartet");
        showDialog("Warmlauf-Check gestartet", "Am aussagekräftigsten nach einem Kaltstart "
                + "(Kühlmittel unter 50 °C): normal losfahren, nach dem Warmlauf mindestens 5 Minuten "
                + "über 60 km/h. Die App wertet nur die ohnehin gelesenen Livewerte aus und läuft auch bei "
                + "ausgeschaltetem Bildschirm weiter.\n\nZum Auswerten „Warmlauf-Check beenden“ tippen.");
    }

    private void finishWarmupCheck() {
        String report = warmupCheck.finish(clockNow());
        state.warmupButton = WARMUP_BUTTON;
        state.warmupStatus = "Warmlauf-Check: ausgewertet";
        if (listener != null) listener.onPassive(state);
        if (report != null) {
            append("Warmlauf-Check beendet");
            showDialog("Warmlauf-Auswertung", report);
        }
    }

    private void cancelFuelTrimForConnectionLoss(String reason) {
        if (!fuelTrimTest.isRunning()) return;
        fuelTrimTest.cancel();
        clearLiveCache();
        setFuel(FUEL_BUTTON, "Fuel-Trim-Test: abgebrochen · " + reason);
        append("Fuel-Trim-Test wegen " + reason + " abgebrochen");
    }

    // ---------------------------------------------------------------- Terminal, Log

    public void sendTerminal(String input) {
        if (exclusiveRequest.get()) {
            toast("Diagnosevorgang läuft gerade");
            return;
        }
        final String cmd = input == null ? "" : input.trim();
        final int session = sessionGeneration.get();
        if (cmd.isEmpty()) return;
        if (!CommandSafety.isAllowedInTerminal(cmd)) {
            String reason = CommandSafety.terminalBlockedReason(cmd);
            append("BLOCKIERT > " + cmd + " · " + reason);
            toast("Read-Only-Schutz: " + reason);
            return;
        }
        // Formatändernde Befehle (ATZ, ATH1, …) laufen exklusiv; danach wird der
        // Polling-Zustand wiederhergestellt, damit Livewerte/DTC-Parser weiter stimmen.
        final List<String> restore = LinkPolicy.restoreAfterTerminal(cmd, protocolNumber);
        final boolean exclusive = !restore.isEmpty();
        if (exclusive && !exclusiveRequest.compareAndSet(false, true)) {
            toast("Diagnosevorgang läuft gerade");
            return;
        }
        final long terminalStart = eventClock();
        if (exclusive) logEvent(session, -1, "Terminal", 0, cmd + " beginnt, Live-Abfrage pausiert");
        io.execute(() -> {
            try {
                append("> " + cmd);
                append(command(session, cmd, 4000).raw);
                for (String r : restore) command(session, r, 1500);
                if (exclusive) {
                    if (CommandSafety.normalize(cmd).equals("ATZ")) firstRequestAfterInit = true;
                    append("Adapter-Format für Live-Polling wiederhergestellt: " + String.join(" ", restore));
                }
            } catch (IOException e) {
                append("Terminalfehler: " + e.getMessage());
            } finally {
                if (exclusive) {
                    exclusiveRequest.set(false);
                    logEvent(session, -1, "Terminal", eventClock() - terminalStart, cmd + " beendet");
                }
            }
        });
    }

    public void exportCsv(Context context) {
        final Context app = context.getApplicationContext();
        io.execute(() -> {
            try {
                String where = csv.export(app);
                toast("CSV exportiert: " + where);
            } catch (IOException e) {
                toast("CSV-Export fehlgeschlagen: " + e.getMessage());
            }
        });
    }

    /**
     * „Neues Log“: aktuelle CSV-Datei abschließen (sie bleibt im App-Speicher), Konsole,
     * Antwortzeiten und Zähler zurücksetzen. Main-Thread.
     */
    public void startNewLog() {
        csv.startNew();
        for (AtomicLong counter : new AtomicLong[] {samples, totalLatency, timeouts, noData,
                ioErrors, parserErrors, totalTxBytes, totalRxBytes}) counter.set(0);
        clearLiveCache();
        fuelTrimTest.cancel();
        state.console.setLength(0);
        state.console.append("Neues Log begonnen. Die bisherige CSV-Datei bleibt im App-Speicher erhalten.\n");
        state.latencies.clear();
        state.fuelButton = FUEL_BUTTON;
        state.fuelStatus = FUEL_READY;
        state.stats = statsText();
        if (listener != null) listener.render(state);
        notifyObserver();
    }

    // ---------------------------------------------------------------- Netzwerk

    /** Ziel für Status und Benachrichtigung: „192.168.0.10:35000“ oder „Bluetooth OBDII“. */
    private static String target(String host, int port, ElmLink.Opener transport) {
        return transport != null ? transport.describe() : host + ":" + port;
    }

    private long connectWithFallback(String host, int port, int session, ElmLink.Opener bt) throws IOException {
        if (bt != null) {
            // ADR-005: kein WLAN-Routing; RFCOMM-Aufbau dauert bei Nachbauten bis zu einigen Sekunden.
            if (session != sessionGeneration.get()) throw new IOException("Veraltete Diagnose-Session");
            Elm327Client c = new Elm327Client(bt);
            try {
                long ms = c.connect(8000);
                installClientForSession(c, session);
                return ms;
            } catch (IOException e) {
                c.close();
                throw e;
            }
        }
        IOException standardRouteError;

        // Auf dem OnePlus 13R routet Android die lokale 192.168.0.x-Strecke korrekt über WLAN.
        // Diese Variante vermeidet den auf OxygenOS beobachteten EPERM-Fehler beim Network-SocketFactory-Binding.
        if (session != sessionGeneration.get()) throw new IOException("Veraltete Diagnose-Session");
        Elm327Client direct = new Elm327Client(host, port, null);
        try {
            long ms = direct.connect(3500);
            installClientForSession(direct, session);
            append("Android-Standardroute verwendet");
            return ms;
        } catch (IOException e) {
            direct.close();
            standardRouteError = e;
            append("Standardroute fehlgeschlagen: " + e.getMessage());
        }

        IOException last = standardRouteError;
        for (Network network : findWifiNetworks()) {
            if (session != sessionGeneration.get()) throw new IOException("Veraltete Diagnose-Session");
            Elm327Client candidate = new Elm327Client(host, port, network);
            try {
                long ms = candidate.connect(3500);
                installClientForSession(candidate, session);
                append("Fallback über WLAN-Netz " + network);
                return ms;
            } catch (IOException e) {
                candidate.close();
                last = e;
                append("WLAN-Netz " + network + " verworfen: " + e.getMessage());
            }
        }

        throw last != null ? last : new IOException("Keine Route zum ELM327 verfügbar");
    }

    // getAllNetworks() ist ab API 31 deprecated, bleibt aber der einzige synchrone Weg,
    // alle WLAN-Netze ohne NetworkCallback-Registrierung aufzuzählen.
    @SuppressWarnings("deprecation")
    private List<Network> findWifiNetworks() {
        List<Network> out = new ArrayList<>();
        ConnectivityManager cm = connectivity;
        if (cm == null) return out;

        Network active = cm.getActiveNetwork();
        if (active != null) {
            NetworkCapabilities caps = cm.getNetworkCapabilities(active);
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                out.add(active);
            }
        }

        for (Network network : cm.getAllNetworks()) {
            NetworkCapabilities caps = cm.getNetworkCapabilities(network);
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && !out.contains(network)) {
                out.add(network);
            }
        }
        return out;
    }

    private synchronized void installClientForSession(Elm327Client candidate, int session) throws IOException {
        if (session != sessionGeneration.get()) {
            candidate.close();
            throw new IOException("Verbindungsversuch durch neuere Session ersetzt");
        }
        Elm327Client old = client;
        client = candidate;
        if (old != null && old != candidate) {
            totalTxBytes.addAndGet(old.getTxBytes());
            totalRxBytes.addAndGet(old.getRxBytes());
            old.close();
        }
    }

    private synchronized void closeClientIfCurrent(Elm327Client expected) {
        if (client != expected) return;
        client = null;
        if (expected != null) {
            totalTxBytes.addAndGet(expected.getTxBytes());
            totalRxBytes.addAndGet(expected.getRxBytes());
            expected.close();
        }
    }

    /** Schließt den Client nur, wenn die Session noch aktuell ist (kein Übergriff auf neue Session). */
    private synchronized void closeClientForSession(int session) {
        if (session != sessionGeneration.get()) return;
        closeClient();
    }

    private synchronized void closeClient() {
        Elm327Client c = client;
        client = null;
        if (c != null) {
            totalTxBytes.addAndGet(c.getTxBytes());
            totalRxBytes.addAndGet(c.getRxBytes());
            c.close();
        }
    }

    // ---------------------------------------------------------------- Main-Thread-Ausgabe

    private String statsText() {
        Elm327Client c = client;
        long n = samples.get();
        long avg = n == 0 ? 0 : totalLatency.get() / n;
        long tx = totalTxBytes.get() + (c == null ? 0 : c.getTxBytes());
        long rx = totalRxBytes.get() + (c == null ? 0 : c.getRxBytes());
        return String.format(Locale.GERMANY,
                "Ø %d ms · Samples %d · Timeouts %d · NO DATA %d · I/O %d · Parser %d · TX/RX %d/%d B · ELM %s",
                avg, n, timeouts.get(), noData.get(), ioErrors.get(), parserErrors.get(), tx, rx, adapterVoltage);
    }

    private void updateStats() {
        rt.post(() -> {
            state.stats = statsText();
            if (listener != null) listener.onStats(state.stats);
            notifyObserver();
        });
    }

    private void showStatus(String s) {
        showStatusForConnection(sessionGeneration.get(), s);
    }

    /** Status aus einem I/O-Thread gehört zur ursprünglichen Verbindungskennung. */
    private void showStatusForConnection(int session, String s) {
        rt.post(() -> {
            if (!SessionEpoch.matchesGeneration(session, sessionGeneration.get())) return;
            state.status = s;
            if (listener != null) listener.onStatus(s);
            notifyObserver();
        });
    }

    /**
     * Ereigniszeile ins CSV-Log (kein Messwert): erklärt Lücken – vorher standen dort nur gültige Werte, Timeouts,
     * NO DATA, Neuaufbau und Diagnosen fehlten (Log 18.12.2026, Lücken bis 15 s). Nur für die laufende Sitzung.
     * @param key PID bzw. Schlüssel, -1 für ein Ereignis der Verbindung
     */
    private void logEvent(int session, int key, String label, long durationMs, String note) {
        if (!SessionEpoch.matchesGeneration(session, sessionGeneration.get())) return;
        csv.recordEvent(System.currentTimeMillis(), key, label, Math.max(0, durationMs), note);
    }

    /** Uhr der Ereignisdauern: dieselbe wie latency_ms ({@link Elm327Client#clock}), damit beide vergleichbar sind. */
    private static long eventClock() {
        return Elm327Client.clock.getAsLong();
    }

    static String outcomeText(PollOutcome outcome) {
        return switch (outcome) {
            case NO_DATA -> "NO DATA";
            case LINK_ERROR -> "Busfehler";
            case PARSE_ERROR -> "nicht auswertbar";
            case VALUE -> "Wert";
        };
    }

    private void append(String s) {
        final String line = s == null ? "null" : s.replace('\r', ' ').trim();
        rt.post(() -> {
            state.console.append(line).append('\n');
            if (state.console.length() > CONSOLE_MAX) {
                state.console.delete(0, state.console.length() - CONSOLE_KEEP);
            }
            if (listener != null) listener.onConsole(state.console());
        });
    }

    private void setFuel(String button, String status) {
        rt.post(() -> {
            state.fuelButton = button;
            state.fuelStatus = status;
            if (listener != null) listener.onFuelTest(button, status);
        });
    }

    /** Sitzungswechsel dürfen weder alte Spinner erneut setzen noch neue Spinner entfernen. */
    private void setBusyForDiagnosis(int generation, long token, Op op, boolean busy) {
        rt.post(() -> {
            if (!diagnosisIsCurrent(generation, token)) return;
            if (busy) {
                // Kommt eine neue Diagnose schneller als die alte Abschluss-Meldung bei der UI an,
                // räumen wir hier den vorherigen Busy-Zustand auf, statt den alten Callback
                // (mit absichtlich ungültigem Token) wieder zuzulassen.
                for (Op old : new ArrayList<>(state.busy)) {
                    if (old != op) {
                        state.busy.remove(old);
                        if (listener != null) listener.onBusy(old, false);
                    }
                }
                state.busy.add(op);
            } else {
                state.busy.remove(op);
            }
            if (listener != null) listener.onBusy(op, busy);
        });
    }

    /** Wird ausschließlich vom Main-Thread bei Trennen/Neuverbinden aufgerufen. */
    private void clearDiagnosisUiForSessionChange() {
        for (Op op : new ArrayList<>(state.busy)) {
            state.busy.remove(op);
            if (listener != null) listener.onBusy(op, false);
        }
        // Bereits fertige, noch nicht gezeigte Ergebnisse bleiben erhalten (Review #35–#37): sie sind gültig
        // und stehen schon im Prüfplan; verworfen werden nur Ergebnisse, die erst nach dem Wechsel fertig werden.
    }

    private boolean diagnosisIsCurrent(int generation) {
        return SessionEpoch.matches(generation, sessionGeneration.get(), active, userDisconnect);
    }

    private boolean diagnosisIsCurrent(int generation, long token) {
        return DiagnosisToken.matches(generation, sessionGeneration.get(), token,
                diagnosisToken.get(), active, userDisconnect);
    }

    private void showStatusForDiagnosis(int generation, long token, String text) {
        rt.post(() -> {
            if (!diagnosisIsCurrent(generation, token)) return;
            state.status = text;
            if (listener != null) listener.onStatus(text);
            notifyObserver();
        });
    }

    private void setActive(boolean value) {
        active = value;
        rt.post(this::notifyObserver);
    }

    /** Dialoge, die ohne sichtbare UI eintreffen, werden beim nächsten Anbinden gezeigt. */
    private void showDialog(String title, String message) {
        deliver(null, title, message);
    }

    private void showDialogForConnection(int session, String title, String message) {
        rt.post(() -> {
            if (!SessionEpoch.matchesGeneration(session, sessionGeneration.get()) || userDisconnect) return;
            deliverNow(null, title, message);
        });
    }

    /**
     * Ergebnis einschließlich Prüfplaneintrag erst im UI-Thread übernehmen.
     * Der Guard läuft beim tatsächlichen Zustellen, nicht nur beim Beenden der I/O-Arbeit.
     */
    private void showResultForDiagnosis(int generation, Op op, String title, String message) {
        rt.post(() -> {
            if (!diagnosisIsCurrent(generation)) return;
            recordForPlan(op, message);
            deliverNow(op, title, message);
        });
    }

    // ------------------------------------------------------------------ Prüfplan

    private final TestPlanStore testPlan = new TestPlanStore(this::append);

    /** Prüfplan aus dem App-Speicher laden (einmal je App-Start); danach speichert jedes Ergebnis mit. */
    public void attachTestPlan(Context context) {
        attachTestPlan(SessionHost.of(context));
    }

    void attachTestPlan(SessionHost env) {
        java.io.File dir = env.filesDir();
        if (dir != null) testPlan.attach(dir);
    }

    private void recordForPlan(Op op, String message) {
        if (op == null) return;
        // nur frische Werte: eine Drehzahl von kurz vor dem Abstellen darf nicht „Motor läuft“ melden
        long now = clockNow();
        Double coolant = LiveValues.fresh(latestValues, latestAt, 0x05, now, this::maxAgeMs);
        Double rpm = LiveValues.fresh(latestValues, latestAt, 0x0C, now, this::maxAgeMs);
        testPlan.record(new TestPlan.Record(op, System.currentTimeMillis(), coolant == null ? Double.NaN : coolant,
                rpm == null ? Double.NaN : rpm, message));
    }

    public String testPlanChecklist() {
        return testPlan.checklist();
    }

    public int testPlanSize() {
        return testPlan.size();
    }

    public void clearTestPlan() {
        testPlan.clear();
    }

    /** Teilen-Dialog mit dem vollständigen Prüfplan-Bericht als Text. */
    public android.content.Intent testPlanShareIntent(String appVersion) {
        String text = testPlan.report(java.time.ZoneId.systemDefault(), appVersion);
        android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_SUBJECT, "Prüfplan C350 (OBD)")
                .putExtra(android.content.Intent.EXTRA_TEXT, text);
        return android.content.Intent.createChooser(send, "Prüfplan teilen");
    }

    private void deliver(Op op, String title, String message) {
        rt.post(() -> deliverNow(op, title, message));
    }

    /** Nur im UI-Thread: an die sichtbare Activity oder für das nächste Anbinden aufheben. */
    private void deliverNow(Op op, String title, String message) {
        if (listener != null) {
            if (op != null) listener.onResult(op, title, message);
            else listener.onDialog(title, message);
        } else if (pendingDialogs.size() < MAX_PENDING_DIALOGS) {
            pendingDialogs.add(new Pending(op, title, message));
        }
    }

    private void toast(String message) {
        rt.post(() -> {
            if (listener != null) listener.onToast(message);
        });
    }

    private void notifyObserver() {
        if (observer != null) observer.onSessionChanged(active, state.status, state.stats);
    }

}
