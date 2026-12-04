package de.roman.mercedesobdmonitor;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Fuzzing-Test für CommandSafety: prüft alle 65.536 Byte-Kombinationen gegen die Whitelist.
 * Läuft in CI (nicht auf Gerät) und erzeugt Report.
 */
public final class CommandSafetyFuzzing {

    private CommandSafetyFuzzing() {}

    /** Führt den vollständigen Fuzzing-Test aus. */
    public static FuzzReport runFullFuzz(CommandSafety safety) {
        List<String> falsePositives = new ArrayList<>();   // Erlaubt, aber nicht in Whitelist
        List<String> falseNegatives = new ArrayList<>();   // In Whitelist, aber abgelehnt
        List<String> terminalOnly = new ArrayList<>();     // Nur im Terminal erlaubt
        int totalTested = 0;
        int allowed = 0;

        for (int b1 = 0; b1 < 256; b1++) {
            for (int b2 = 0; b2 < 256; b2++) {
                String cmd = String.format(java.util.Locale.US, "%02X%02X", b1, b2);
                totalTested++;

                // Test ohne Header (Standard)
                boolean std = safety.isAllowed(cmd, false, "7DF");
                // Test mit Header 7E1 (Getriebe)
                boolean hdr7E1 = safety.isAllowed(cmd, false, "7E1");
                // Test im Terminal
                boolean term = safety.isAllowedInTerminal(cmd);

                if (std || hdr7E1) {
                    allowed++;
                    // Prüfen ob in offizieller Whitelist
                    if (!isInOfficialWhitelist(cmd) && !isHeaderDependentAllowed(cmd, hdr7E1)) {
                        falsePositives.add(cmd + (hdr7E1 ? " (7E1)" : ""));
                    }
                }
                if (isInOfficialWhitelist(cmd) && !std && !hdr7E1) {
                    falseNegatives.add(cmd);
                }
                if (term && !std && !hdr7E1) {
                    terminalOnly.add(cmd);
                }
            }
        }

        return new FuzzReport(totalTested, allowed, falsePositives, falseNegatives, terminalOnly);
    }

    /** Prüft ob Befehl in der offiziellen Whitelist ist (aus CommandSafety.WHITELIST). */
    private static boolean isInOfficialWhitelist(String cmd) {
        return CommandSafety.WHITELIST.contains(cmd);
    }

    /** Header-abhängige erlaubte Befehle (ADR-001, 002, 004, 008). */
    private static boolean isHeaderDependentAllowed(String cmd, boolean hdr7E1) {
        if (!hdr7E1) return false;
        // ADR-001: ATF
        if (cmd.equals("2130") || cmd.equals("ATSH7E1") || cmd.equals("ATSH7DF")) return true;
        // ADR-002: CAN Monitor
        if (cmd.equals("ATMA") || cmd.equals("ATCAF0") || cmd.equals("ATCAF1")) return true;
        if (cmd.startsWith("ATCRA")) return true; // ATCRA30D, ATCRA105, etc.
        // ADR-004: Getriebe-Kennung/Fehler
        if (cmd.equals("1A86") || cmd.equals("1802FF00")) return true;
        // ADR-008: Getriebe live (nutzt ADR-001 Befehle)
        return false;
    }

    /** Report-Klasse für Testergebnisse. */
    public static final class FuzzReport {
        public final int totalTested;
        public final int allowed;
        public final List<String> falsePositives;
        public final List<String> falseNegatives;
        public final List<String> terminalOnly;

        public FuzzReport(int totalTested, int allowed,
                          List<String> falsePositives, List<String> falseNegatives,
                          List<String> terminalOnly) {
            this.totalTested = totalTested;
            this.allowed = allowed;
            this.falsePositives = falsePositives;
            this.falseNegatives = falseNegatives;
            this.terminalOnly = terminalOnly;
        }

        public boolean isClean() {
            return falsePositives.isEmpty() && falseNegatives.isEmpty();
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            sb.append("=== CommandSafety Fuzzing Report ===\n");
            sb.append(String.format("Total tested: %d (all 65536 byte pairs)\n", totalTested));
            sb.append(String.format("Allowed by safety: %d (%.2f%%)\n", allowed, allowed * 100.0 / totalTested));
            sb.append(String.format("False positives (allowed but not whitelisted): %d\n", falsePositives.size()));
            sb.append(String.format("False negatives (whitelisted but rejected): %d\n", falseNegatives.size()));
            sb.append(String.format("Terminal-only (allowed in terminal but not normal): %d\n", terminalOnly.size()));
            sb.append("Status: ").append(isClean() ? "CLEAN ✓" : "ISSUES FOUND ✗").append("\n");

            if (!falsePositives.isEmpty()) {
                sb.append("\n--- FALSE POSITIVES ---\n");
                for (String s : falsePositives) sb.append("  ").append(s).append("\n");
            }
            if (!falseNegatives.isEmpty()) {
                sb.append("\n--- FALSE NEGATIVES ---\n");
                for (String s : falseNegatives) sb.append("  ").append(s).append("\n");
            }
            if (!terminalOnly.isEmpty()) {
                sb.append("\n--- TERMINAL ONLY ---\n");
                for (String s : terminalOnly) sb.append("  ").append(s).append("\n");
            }
            return sb.toString();
        }
    }
}
