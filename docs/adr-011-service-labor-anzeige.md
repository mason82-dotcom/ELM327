# ADR-011 – Service-Labor: nur Anzeige und Simulation, kein Sendeweg

**Status:** Angenommen (05.12.2026), neu aufgesetzt aus PR #44 vom 20.11.2026. Der dortige einmalige Mode-04-Weg ist
**nicht** übernommen (siehe Abschnitt 3). **Keine neuen Befehle; `CommandSafety` unverändert.**
**Fahrzeug:** Mercedes C350 S204, M272, 2008. Recherche und Voraussetzungen: [ADR-010](adr-010-service-aktionen-lab.md).

## 1. Entscheidung

Beide Apps bekommen einen Einstieg „Service-Labor“ (Monitor: Hauptseite unter dem DTC-Scan; Dashboard: INFO). Er zeigt
und simuliert, er sendet nichts:

1. **Schiebedach – nur Simulation** (`RoofLab`): Öffnen, Schließen, Kippen, Stopp und ein simuliertes Hindernis
   verändern ausschließlich einen lokalen Modellzustand. `supportsVehicleActuation()` ist `false`. Jede Meldung
   enthält „SIMULATION“, das Ergebnis den Hinweis „KEIN Befehl an ELM327 oder Fahrzeug“.
2. **Serviceaktionen – Forschungsstand** (`ServiceActionLab`, ADR-010): Fehlerlöschen, Schiebedach, Codierung, EEPROM
   und Stellglieder mit Voraussetzungen und Grenzen. Keine Aktion lässt sich ausführen (`canExecuteOnVehicle` ist
   immer `false`).

Das Labor hat keine Verbindung zu `ObdSession`, `Elm327Client` oder `CommandSafety`. Es gibt keine Freigabe, keinen
Schalter und keine Bestätigung, die etwas senden könnte.

## 2. Bedienung (Vertrag)

- Der Einstieg trägt „NUR ANZEIGE“ (Monitor) bzw. „SERVICE-LABOR“ (Dashboard) und im Vorlesetext den Satz, dass
  keine Befehle gesendet werden; Knopfhöhe mindestens 48 dp wie die übrigen Knöpfe.
- Alle Aktionen stehen in der Liste des Dialogs (native Android-Liste, TalkBack-tauglich), Warntexte im jeweiligen
  Ergebnis. Statusmeldungen sind Klartext; die Farbe trägt nie allein eine Bedeutung.
- Der Zustand der Simulation gilt nur für die laufende App und wird nicht gespeichert. Öffnen des Menüs, Autostart,
  Reconnect, Drehen des Bildschirms oder Neustart der Activity lösen nichts am Fahrzeug aus.
- Kein „Löschen“ im Terminal, keine versteckte Langdruck-Funktion.

## 3. Nicht übernommen: einmaliger Mode-04-Weg aus PR #44

PR #44 enthielt einen Sendeweg `Elm327Client.clearEmissionsOnce`, der den Dienst `04` (Emissionsdaten löschen,
`CommandSafety` umgangen) einmal senden konnte, abgesichert durch Einmalfreigabe je Verbindung, höchstens fünf Minuten
alten Fehlerbericht (Mode 03/07/0A), frische Prüfung Zündung an/Motor aus mit Belegen aus Antworten von 7E8,
zweistufige Bestätigung durch Eingabe von „LÖSCHEN“ und kein automatisches Wiederholen. Das widerspricht dem
Grundsatz des Projekts („Fehler löschen (Mode 04), Codierung, Stellglieder, Security Access, Schreiben und Flashen
bleiben gesperrt“) und der Regel, dass jeder neue Befehl eine eigene ADR braucht. Gründe gegen eine Übernahme jetzt:

- Mode 04 löscht Fehlercodes, Freeze-Frames und Testergebnisse und setzt die Bereitschaft zurück; genau diese Belege
  braucht die laufende Untersuchung der Gemischdifferenz an Bank 1 (siehe Wiki „Mercedes C350/Befunde“).
- Das Löschen ist nicht rückgängig zu machen; bei Timeout bleibt unklar, ob es ausgeführt wurde.
- Die Ursache bleibt bestehen.

Wer das später will, braucht eine eigene ADR, die den Grundsatz bewusst ändert (Befehle, Bedingungen, Tests am
Fahrzeug) – der Entwurf im PR #44 (Branch `feature/w204-service-lab-mode04-roof-coding-20261120`) bleibt als
Vorlage auf GitHub erhalten, solange der PR nicht gelöscht wird.

## 4. Prüfung

- `RoofLabTest` (Zustände, Blockade, kein Fahrzeug-Backend), `ServiceLabTextsTest` (Texte nennen immer Simulation und
  „kein Befehl“, Katalog vollständig), `ServiceActionLabTest` (ADR-010; Mode 04, 14, 2E, 2F, 31, 27, 34, 36, 3D, 08
  und Header-Wechsel bleiben gesperrt).
- Am Fahrzeug nichts zu prüfen: es wird nichts gesendet.
