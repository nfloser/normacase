# NormaCase vorführen – Schritt für Schritt

Die Demo läuft vollständig auf dem Rechner, ohne Internet nach dem Start. Einzige Voraussetzung ist **Docker Desktop** (kostenlos, einmal installieren). Ohne Docker geht es nicht, weil NormaCase aus Datenbank, Anmeldedienst, Backend und Oberfläche besteht.

## Mac

1. Docker Desktop installieren: https://www.docker.com/products/docker-desktop/ → „Download for Mac“ (Apple-Chip oder Intel, steht unter  → Über diesen Mac). Öffnen, Bedingungen bestätigen, Anmeldung überspringen.
2. **Terminal** öffnen (Cmd + Leertaste, „Terminal“ tippen, Enter).
3. Diese drei Zeilen einfügen, jeweils mit Enter:

```sh
curl -L https://github.com/nfloser/normacase/archive/refs/heads/main.zip -o normacase.zip
unzip -q normacase.zip && cd normacase-main
sh demo.sh
```

Beim ersten Start baut Docker alles selbst (5–10 Minuten). Danach öffnet sich der Browser mit http://localhost:4200.

## Windows

1. Docker Desktop installieren (wie oben, „Download for Windows“), einmal starten.
2. **PowerShell** öffnen und eingeben:

```powershell
Invoke-WebRequest https://github.com/nfloser/normacase/archive/refs/heads/main.zip -OutFile normacase.zip
Expand-Archive normacase.zip -DestinationPath . ; cd normacase-main
.\demo.cmd
```

## Anmelden und zeigen

- Gutachterin: `gutachterin.a` / `demo` · Freigabe (zweite Person): `freigabe.c` / `demo`
- Guter Ablauf: Arbeitsliste „Zur Freigabe vorbereitet“ → Gerda Lehmann doppelklicken → in der Begründung auf „Erhebungsbogen, S. 1“ klicken → Dokumente durchklicken (Fax, Foto, Scan) → Bestätigen → abmelden, als `freigabe.c` freigeben.
- Widerspruch zeigen: „Gegenprüfung erforderlich“ → Ulrich Hartmann.
- DRG-Prüfung zeigen: Arbeitsliste „Unterlagensichtung“, im Filter unter *Vorgangsnummer* `DRG` eingeben.
  - **Vogt, Ilse** (DRG-2026-300214, Folgeauftrag): Aktensichtung mit Unterlagen aus dem Vorauftrag, im Kodiervergleich T84.5 streichen, der synthetische Grouper zeigt neue DRG und Betrag, dann je Frage die Stellungnahme ausfüllen, bis keine offenen Punkte mehr da sind.
  - **Kessler, Ruth** (DRG-2026-300417, 3.000 Dokumente): Akte nach Fragen geordnet, Volltextsuche über alle Seiten.
- Abfrage-Editor: über der Fallliste eine Bedingung anlegen, „Als Abfrage speichern“, ab- und wieder anmelden, die Abfrage ist noch da.

Schneller Start ohne lokalen Build, mit den fertigen Images aus dem Release: `docker compose -f compose.yaml -f compose.release.yaml up --no-build` im NormaCase-Ordner.

## Beenden und aufräumen

- Beenden: `sh demo.sh --stop` (Mac) bzw. `.\demo.cmd -Stop` (Windows)
- Neu mit frischen Fällen: `sh demo.sh --reset` bzw. `.\demo.cmd -Reset`
- Alles entfernen: Ordner `normacase-main` löschen, in Docker Desktop unter „Images“ die NormaCase-Images löschen.

## Wenn etwas hakt

| Problem | Lösung |
|---|---|
| „Docker nicht gefunden“ | Docker Desktop installieren und einmal öffnen |
| Port belegt | Anderes Programm auf 4200, 8080 oder 8081 beenden |
| Hängt beim ersten Start | Internet nötig für den Download; Details mit `docker compose logs` |
| Anmeldung lädt nicht | 1 Minute warten (Anmeldedienst startet zuletzt), Seite neu laden |
