package de.roman.mercedesobdmonitor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

/** Das Service-Labor zeigt an und simuliert; die Texte sagen das jedes Mal. */
public class ServiceLabTextsTest {
    @Test
    public void roofResultsNeverClaimAVehicleAction() {
        RoofLab roof = new RoofLab();
        String r = ServiceLabTexts.roofResult(roof.execute(RoofLab.Action.OEFFNEN));
        assertTrue(r.contains("SIMULATION"));
        assertTrue(r.endsWith("KEIN Befehl an ELM327 oder Fahrzeug."));
        assertEquals(5, ServiceLabTexts.roofActionLabels().length);
        for (String l : ServiceLabTexts.roofActionLabels()) assertTrue(l, l.contains("SIMULATION") || l.contains("simulieren"));
    }

    @Test
    public void obstacleTextNamesTheState() {
        assertTrue(ServiceLabTexts.obstacleResult(true).contains("gesetzt"));
        assertTrue(ServiceLabTexts.obstacleResult(false).contains("entfernt"));
    }

    @Test
    public void catalogListsEveryActionWithItsReadiness() {
        List<ServiceActionLab.Proposal> catalog = ServiceActionLab.catalog();
        String[] labels = ServiceLabTexts.catalogLabels(catalog);
        assertEquals(ServiceActionLab.Action.values().length, labels.length);
        assertTrue(labels[0], labels[0].equals("Emissions-DTC löschen – Am Fahrzeug zu verifizieren"));
        for (String l : labels) assertTrue(l, l.contains("Nur Recherche") || l.contains("Am Fahrzeug zu verifizieren"));
    }

    @Test
    public void detailListsPrerequisitesLimitAndStatesNothingIsSent() {
        for (ServiceActionLab.Proposal p : ServiceActionLab.catalog()) {
            String d = ServiceLabTexts.detail(p);
            assertTrue(d.startsWith("Stand: "));
            for (String pre : p.prerequisites) assertTrue(pre, d.contains("• " + pre));
            assertTrue(d.contains("Grenze: " + p.limitation));
            assertTrue(d.contains("Keine Fahrzeugaktion"));
            assertFalse(ServiceActionLab.canExecuteOnVehicle(p.action));
        }
    }

    @Test
    public void titleStatesDisplayOnly() {
        assertTrue(ServiceLabTexts.TITLE.contains("NUR ANZEIGE"));
    }
}
