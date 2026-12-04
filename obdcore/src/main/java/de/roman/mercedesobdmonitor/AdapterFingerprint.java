package de.roman.mercedesobdmonitor;

import android.util.Log;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Adapter-Fingerprinting: identifiziert ELM327-Adapter beim Connect anhand von ATI/AT@1/AT@2.
 * Warnt vor unbekannten/klon-Adaptern mit fehlerhaftem ATSH-Verhalten.
 */
public final class AdapterFingerprint {

    private static final String TAG = "AdapterFingerprint";

    // Bekannte gute Adapter (Whitelist)
    private static final Map<String, AdapterInfo> KNOWN_ADAPTERS = new HashMap<>();

    static {
        // OBDLink MX+ / LX / SX
        KNOWN_ADAPTERS.put("OBDLINK", new AdapterInfo(
                "OBDLink", AdapterClass.OBDLINK,
                Set.of("ELM327 v1.5", "OBDLink MX", "OBDLink LX", "OBDLink SX"),
                true,  // ATSH reliable
                50     // typ. Latenz ms
        ));
        // Vgate v1.5 (original)
        KNOWN_ADAPTERS.put("VGATE", new AdapterInfo(
                "Vgate", AdapterClass.VGATE,
                Set.of("ELM327 v1.5", "Vgate v1.5", "VGATE"),
                true,
                80
        ));
        // ELM327 v1.5 Original (selten)
        KNOWN_ADAPTERS.put("ELM327_ORIG", new AdapterInfo(
                "ELM327 Original", AdapterClass.ELM327_ORIG,
                Set.of("ELM327 v1.5", "ELM327"),
                true,
                100
        ));
        // China-Klon (blau-transparent, BT/WLAN) - ATSH oft buggy
        KNOWN_ADAPTERS.put("CLONE_BLUE", new AdapterInfo(
                "China-Klon (blau)", AdapterClass.CLONE,
                Set.of("ELM327 v1.5", "ELM327", "WELCOME", "OK"),
                false,  // ATSH oft unzuverlässig
                150
        ));
        // Vgate iCar Pro BLE
        KNOWN_ADAPTERS.put("VGATE_BLE", new AdapterInfo(
                "Vgate iCar Pro BLE", AdapterClass.VGATE_BLE,
                Set.of("ELM327 v2.1", "Vgate BLE", "iCar Pro"),
                true,
                120
        ));
    }

    public enum AdapterClass { OBDLINK, VGATE, ELM327_ORIG, CLONE, VGATE_BLE, UNKNOWN }

    public record AdapterInfo(
            String displayName,
            AdapterClass adapterClass,
            Set<String> knownIdentifiers,
            boolean atshReliable,
            int typicalLatencyMs
    ) {}

    public record FingerprintResult(
            AdapterInfo matchedAdapter,
            String atiResponse,
            String atAt1Response,
            String atAt2Response,
            boolean isKnown,
            boolean atshLikelyReliable,
            String warning
    ) {}

    /**
     * Führt Fingerprinting durch: sendet ATI, AT@1, AT@2 und matcht gegen Whitelist.
     */
    public static FingerprintResult identify(Elm327Client client) {
        String ati = safeQuery(client, "ATI");
        String at1 = safeQuery(client, "AT@1");
        String at2 = safeQuery(client, "AT@2");

        Log.d(TAG, "Fingerprint: ATI=" + ati + " AT@1=" + at1 + " AT@2=" + at2);

        AdapterInfo matched = null;
        for (AdapterInfo info : KNOWN_ADAPTERS.values()) {
            for (String known : info.knownIdentifiers()) {
                if (matches(ati, known) || matches(at1, known) || matches(at2, known)) {
                    matched = info;
                    break;
                }
            }
            if (matched != null) break;
        }

        boolean isKnown = matched != null;
        AdapterInfo resultAdapter = isKnown ? matched : new AdapterInfo(
                "Unbekannter Adapter", AdapterClass.UNKNOWN, Set.of(), false, 200);

        String warning = buildWarning(resultAdapter, ati, at1, at2);

        return new FingerprintResult(resultAdapter, ati, at1, at2, isKnown, resultAdapter.atshReliable(), warning);
    }

    private static String safeQuery(Elm327Client client, String cmd) {
        try {
            return client.sendCommand(cmd, 1000); // 1 s Timeout
        } catch (Exception e) {
            return "ERROR: " + e.getMessage();
        }
    }

    private static boolean matches(String response, String pattern) {
        if (response == null || pattern == null) return false;
        String r = response.toUpperCase(java.util.Locale.US).trim();
        String p = pattern.toUpperCase(java.util.Locale.US).trim();
        return r.contains(p) || p.contains(r);
    }

    private static String buildWarning(AdapterInfo info, String ati, String at1, String at2) {
        if (info.adapterClass() == AdapterClass.CLONE) {
            return "⚠️ Bekannter China-Klon: ATSH (Header-Wechsel) kann fehlerhaft sein. " +
                   "ADR-001/003/004/008 (ATSH7E1/7DF) ggf. unzuverlässig. " +
                   "Empfohlen: OBDLink MX+ oder Vgate v1.5 Original.";
        }
        if (info.adapterClass() == AdapterClass.UNKNOWN) {
            return "❓ Unbekannter Adapter (ATI: " + ati + ", AT@1: " + at1 + ", AT@2: " + at2 + "). " +
                   "Keine Garantie für ATSH-Korrektheit. Teste ATF/Getriebe-Funktionen vorsichtig.";
        }
        if (!info.atshReliable()) {
            return "⚠️ Adapter bekannt, aber ATSH als unzuverlässig eingestuft.";
        }
        return "✅ Bekannter, zuverlässiger Adapter: " + info.displayName();
    }

    /** Whitelist für CommandSafety-Test: nur diese Adapter ohne Warnung bei ATSH. */
    public static Set<String> reliableAtshAdapters() {
        return Set.of("OBDLINK", "VGATE", "ELM327_ORIG", "VGATE_BLE");
    }
}
