# Hinweise für Claude

## Lange Sitzungen: Kontext kompaktieren, bei Bedarf neue Sitzung

- Vor dem Kontextlimit kompaktieren: an einem sinnvollen Punkt (Teilaufgabe fertig, Stand committet) `/compact` mit
  einer Zusammenfassung des Stands auslösen bzw. dazu auffordern, statt bis zur automatischen Kompaktierung mitten in
  einer Änderung zu laufen.
- Reicht das nicht (Kontext nach dem Kompaktieren schon wieder knapp, Aufgabe noch lang): in einer neuen Sitzung
  weitermachen. Vorher alles committen und pushen und eine Übergabe schreiben – Ziel, erledigte Schritte, offene
  Punkte, Branch und PR-Nummern, nächste Befehle. In Cloud-Sitzungen die neue Sitzung mit dieser Übergabe als erster
  Nachricht anlegen, sonst die Übergabe dem Benutzer zum Einfügen geben.

## Projekt in Kürze

- Zwei Android-Apps (`:app` Monitor, `:dashboard`) auf dem gemeinsamen Kern `:obdcore`, ELM327 am Mercedes C350 S204.
- **Nur lesen:** Jeder Befehl läuft durch `CommandSafety`. Keine neuen Befehle ohne eigene ADR in `docs/`; Fehler
  löschen (Mode 04), Codierung, Stellglieder, Security Access, Schreiben und Flashen bleiben gesperrt.
- Sprache: Oberfläche, Doku, CHANGELOG und Commit-Nachrichten auf Deutsch.
- Prüfen vor jedem Push (wie die CI bei Pull Requests, ohne APKs – die baut die CI erst auf `main`):
  `./gradlew :obdcore:testDebugUnitTest :app:testDebugUnitTest :dashboard:testDebugUnitTest :obdcore:lintDebug :app:lintDebug :dashboard:lintDebug :app:compileDebugAndroidTestJavaWithJavac :dashboard:compileDebugAndroidTestJavaWithJavac`
  APKs (`assembleDebug`) nur bauen, wenn sie gebraucht werden (Installation, Emulator).
- Jede Änderung für Benutzer: Version in `app/build.gradle` und `dashboard/build.gradle` erhöhen (`versionCode` und
  `versionName`) und einen Eintrag oben in `CHANGELOG.md`. Laufen mehrere PRs parallel, Versionsnummern abstimmen.
- Ohne Fahrzeug testen: ELM327-Simulator und `proxy.py` (`tools/elm327-emulator/README.md`), Kern direkt mit
  `ELM_SIM=… ./gradlew :obdcore:testDebugUnitTest --rerun --tests '*SimulatorIntegrationTest'`.
