package de.roman.mercedesobdmonitor;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Set;

/**
 * Fuzzing-Test für CommandSafety: prüft alle 65.536 Byte-Kombinationen gegen die Whitelist.
 * Läuft in CI bei jedem PR; fehlschlägt bei false positives/negatives.
 */
@RunWith(JUnit4.class)
public final class CommandSafetyFuzzingTest {

    @Test
    public void fullFuzzTest() {
        CommandSafety safety = new CommandSafety();
        CommandSafetyFuzzing.FuzzReport report = CommandSafetyFuzzing.runFullFuzz(safety);

        System.out.println(report);

        // False positives: erlaubt aber nicht in Whitelist (außer header-abhängige ADR-Befehle)
        if (!report.falsePositives.isEmpty()) {
            throw new AssertionError("FALSE POSITIVES gefunden (erlaubt aber nicht whitelisted): " + report.falsePositives);
        }
        // False negatives: in Whitelist aber abgelehnt
        if (!report.falseNegatives.isEmpty()) {
            throw new AssertionError("FALSE NEGATIVES gefunden (whitelisted aber abgelehnt): " + report.falseNegatives);
        }
        // Terminal-only ist OK (gewollt), aber wir loggen es
        if (!report.terminalOnly.isEmpty()) {
            System.out.println("INFO: Terminal-only commands: " + report.terminalOnly);
        }

        // Mindestabdeckung: alle Kern-Befehle müssen erlaubt sein
        Set<String> core = Set.of("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATH1", "ATSP0", "ATDP", "ATDPN",
                "ATRV", "ATI", "0100", "010C", "010D", "0105", "0106", "0107", "0108", "0109",
                "010B", "010F", "0110", "0111", "0133", "0142", "0144", "0146",
                "03", "07", "0A", "020200", "0902");
        for (String c : core) {
            if (!safety.isAllowed(c, false, "7DF")) {
                throw new AssertionError("Kern-Befehl nicht erlaubt: " + c);
            }
        }
    }

    @Test
    public void headerDependentCommands() {
        CommandSafety safety = new CommandSafety();
        // ADR-001/003/008: ATF/ATSH nur bei Header 7E1
        assert safety.isAllowed("ATSH7E1", false, "7DF");
        assert safety.isAllowed("2130", false, "7E1");
        assert safety.isAllowed("ATSH7DF", false, "7E1");
        assert !safety.isAllowed("2130", false, "7DF"); // nicht bei Default-Header

        // ADR-002: CAN Monitor nur bei Header 7DF (Standard)
        assert safety.isAllowed("ATMA", false, "7DF");
        assert safety.isAllowed("ATCAF0", false, "7DF");
        assert safety.isAllowed("ATCAF1", false, "7DF");
        assert safety.isAllowed("ATCRA30D", false, "7DF");

        // ADR-004: Getriebe-Kennung/Fehler nur bei 7E1
        assert safety.isAllowed("1A86", false, "7E1");
        assert safety.isAllowed("1802FF00", false, "7E1");
        assert !safety.isAllowed("1A86", false, "7DF");
    }

    @Test
    public void blockedCommands() {
        CommandSafety safety = new CommandSafety();
        // Schreibbefehle müssen gesperrt sein
        assert !safety.isAllowed("1001", false, "7DF"); // Session control
        assert !safety.isAllowed("2701", false, "7DF"); // Security Access
        assert !safety.isAllowed("2E", false, "7DF");   // WriteDataByIdentifier
        assert !safety.isAllowed("31", false, "7DF");   // RoutineControl
        assert !safety.isAllowed("3B", false, "7DF");   // WriteDataByIdentifierPeriodic
        assert !safety.isAllowed("22", false, "7DF");   // ReadDataByIdentifier (nicht in Whitelist)
        assert !safety.isAllowed("14", false, "7DF");   // ClearDTCs
        assert !safety.isAllowed("ATSH7E0", false, "7DF"); // Header auf Motor (nicht freigegeben)
    }
}
