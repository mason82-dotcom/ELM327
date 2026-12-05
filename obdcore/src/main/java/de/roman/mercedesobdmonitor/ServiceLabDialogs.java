package de.roman.mercedesobdmonitor;

import android.app.Activity;
import android.app.AlertDialog;
import java.util.List;

/**
 * Service-Labor beider Apps: Anzeige und Simulation, <b>kein</b> Fahrzeugzugriff. Öffnen des Menüs, die
 * Dach-Simulation und die Forschungsübersicht senden nichts an ELM327 oder Fahrzeug (ADR-010, ADR-011). Es gibt
 * hier weder eine Freigabe noch einen Sendeweg; Fehlerlöschen (Mode 04), Codierung, EEPROM und Stellglieder
 * bleiben gesperrt ({@link CommandSafety}).
 */
public final class ServiceLabDialogs {
    private ServiceLabDialogs() { }

    /** Zustand der Simulation für die laufende App; rein lokal. */
    private static final RoofLab ROOF = new RoofLab();

    private static AlertDialog.Builder dialog(Activity a, int theme) {
        return theme == 0 ? new AlertDialog.Builder(a) : new AlertDialog.Builder(a, theme);
    }

    public static void showMenu(Activity a, int theme) {
        String[] items = {ServiceLabTexts.ROOF_MENU, ServiceLabTexts.RESEARCH_MENU};
        dialog(a, theme).setTitle(ServiceLabTexts.TITLE)
                .setItems(items, (d, which) -> {
                    if (which == 0) showRoofSimulation(a, theme);
                    else showResearch(a, theme);
                })
                .setNegativeButton("Schließen", null).show();
    }

    private static void showRoofSimulation(Activity a, int theme) {
        dialog(a, theme).setTitle("Schiebedach – NUR SIMULATION")
                .setItems(ServiceLabTexts.roofActionLabels(), (d, which) -> {
                    String result;
                    if (which == 4) {
                        ROOF.setObstacle(!ROOF.isBlocked());
                        result = ServiceLabTexts.obstacleResult(ROOF.isBlocked());
                    } else {
                        result = ROOF.execute(RoofLab.Action.values()[which]);
                    }
                    dialog(a, theme).setTitle("Offline-Schiebedachmodell")
                            .setMessage(ServiceLabTexts.roofResult(result))
                            .setPositiveButton("OK", null).show();
                })
                .setNegativeButton("Zurück", null).show();
    }

    private static void showResearch(Activity a, int theme) {
        final List<ServiceActionLab.Proposal> catalog = ServiceActionLab.catalog();
        dialog(a, theme).setTitle(ServiceLabTexts.RESEARCH_MENU)
                .setItems(ServiceLabTexts.catalogLabels(catalog), (d, which) ->
                        dialog(a, theme).setTitle(catalog.get(which).label)
                                .setMessage(ServiceLabTexts.detail(catalog.get(which)))
                                .setPositiveButton("Verstanden", null).show())
                .setNegativeButton("Zurück", null).show();
    }
}
