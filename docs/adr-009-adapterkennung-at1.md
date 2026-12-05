# ADR-009: Adapterkennung mit AT@1 bei der Erstverbindung

**Status:** Angenommen (05.12.2026), nachträglich zu 1.17.0
**Datum:** 05.12.2026
**Entscheidet:** Betreiber (mason)
**Bezug:** Version 1.17.0 (Adapterkennung), Review von PR #71, `AdapterFingerprint`

## Kontext

Seit 1.17.0 sendet die Sitzung bei der Erstverbindung nach `ATI` zusätzlich `AT@1` und ordnet beide Antworten ein
(STN-Chip, „ELM327 v1.5“ = Nachbau-Firmware, sonst nur die gemeldete Version). Das kam ohne ADR, obwohl das Projekt
für jeden zusätzlich gesendeten Befehl eine Entscheidung verlangt. Bis 1.16.7 wurde `AT@1` nie automatisch gesendet.

`AT@1` („display the device description“) ist ein reiner Adapterbefehl: Der ELM327 beantwortet ihn selbst, nichts
geht auf den Fahrzeugbus. Er steht seit dem Aufbau von `:obdcore` in der Freigabeliste von `CommandSafety`
(zusammen mit `AT@2`) und geht über denselben gesperrten Sendeweg wie die übrige Initialisierung.

Risiko: Nachbauten kennen `AT@1` oft nicht. Üblich ist „?“ (harmlos), manche schweigen aber ganz oder schicken den
Prompt erst spät. In 1.17.0 führte ein Timeout ohne erfolgreichen Resync zu einer `SocketTimeoutException` und damit
zum Abbruch der Erstverbindung – eine Regression gegenüber 1.16.7 für genau diese Adapter.

## Entscheidung

- `AT@1` bleibt Teil der Erstverbindung (nicht des Reconnects, der sendet nur `LinkPolicy.reconnectInit`).
- **Die Adapterkennung kippt nie die Verbindung** (`AdapterFingerprint.readAtConnect`): Ein Fehler bei `AT@1` wird als
  „Adapterkennung: keine Antwort auf AT@1“ protokolliert, danach wird noch einmal auf den verspäteten Prompt gewartet
  (Resync), und die Initialisierung läuft weiter. Ist der Adapter danach immer noch nicht synchron, bricht – wie bis
  1.16.7 – erst der nächste Pflicht-Befehl der Initialisierung ab.
- Die Einordnung ist reine Information im Protokoll; Header-Wechsel prüft der Client weiterhin einzeln.
- `AT@2` bleibt ungesendet (liefert nur eine mit `AT@3` gespeicherte Benutzerkennung). Keine weiteren Befehle.

## Konsequenzen

- Keine Änderung an `CommandSafety`; das Fahrzeug sieht keinen zusätzlichen Befehl.
- Adapter, die `AT@1` ignorieren, verbinden wie vor 1.17.0; die Erstverbindung dauert bei ihnen bis zu etwa 5 s länger
  (Wartezeit 1,8 s plus zwei Resync-Fenster).
- Getestet mit dem ELM327-Nachbau (`AdapterFingerprintTest`): stummer Adapter und sehr spät kommender Prompt – die
  folgende Abfrage `0100` bekommt jeweils ihre eigene Antwort.
