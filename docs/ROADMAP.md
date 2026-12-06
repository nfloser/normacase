# Roadmap

Jede Phase endet mit lauffähigem, getestetem Stand und aktualisierter Dokumentation. Reihenfolge folgt dem kritischen Pfad: Eingang → Bewertung → Arbeitskorb → Freigabe → Rückgabe.

## Phase 1 – Konzept (erledigt)
System Design, Architektur, Datenschutz und Datenhaltung, Qualität und Betrieb, ADRs 0001–0008. Altstand nach `legacy/`.

## Phase 2 – Grundgerüst (erledigt: #361, #363, #365)
- `backend/`: Spring Boot, Module als Pakete mit Spring-Modulith-Test, Flyway-Schemas je Modul, Testcontainers, Actuator, strukturierte Logs, Problem Details, OpenAPI-Vertrag
- `frontend/`: Angular-Shell mit Astryx-Theme lokal, de-DE-Ressourcen, Anmeldung per OIDC
- `compose.yaml`: PostgreSQL, Keycloak mit Testrealm, Backend, Frontend
- CI: Build, Tests, Linting, Container-Build, SBOM
- Abnahme: `docker compose up`, anmelden, Health grün, leerer Arbeitskorb sichtbar

## Phase 3 – Regelwerk und Bewertung (erledigt: #367, #369)
- Knowledge-Pack-Format übernehmen, Releases laden und prüfen
- Regel-Engine in Java als reine Bibliothek
- Paritätstests gegen Golden Files aus `legacy/`
- `POST /api/v1/assessments` (Durchreichen), Entscheidungsnachweis

## Phase 4 – Arbeitskorb und Fallakte (erledigt: #371, #373)
- Befristete Vorgänge, Körbe, Bestätigen, Vier-Augen-Freigabe
- Prüfwerkstatt: Postfach × Explorer, Fallakte, PDF-Leser, Tastaturbedienung
- Rückgabe mit Quittung und Löschung; `RetentionTest`

## Phase 5 – Härtung und Betrieb (erledigt: #373)
- Generischer Eingangsvertrag (`/api/v1/intake`) mit synthetischem Fachsystem; konkrete Adapter erst mit verbindlicher Spezifikation
- Fallbezogene Rechte vollständig, TR-03161-Checkliste
- Rate Limiting, Metriken, Dashboards, Alarme
- Kubernetes-Manifeste, k6-Lasttest

## Version 1.0.0 (erledigt: #397, #399)
- Zehn realistische, frei erfundene Demo-Vorgänge mit Befunden und Belegen
- Fallliste wie im bisherigen Fallexplorer: Zeilenfärbung, Spaltenoptionen, Filterzeile, gespeicherte Abfragen, Fallakte per F4 ausblenden
- README und Screenshots aus dem laufenden System

## Version 1.0.0 – Funktionsumfang des bisherigen NormaCase (erledigt: #405–#417)
- Menüleiste, Arbeitslisten mit den bisherigen Namen und Farben, Vorschau unten/rechts, Vollansicht per Doppelklick
- 132 fiktive Vorgänge: eigene Demo-Fälle, alle Referenz- und Massenfälle der bisherigen Demo, technische Klärung und Unterlagensichtung
- Meine Ablage: Ordner mit Unterordnern, Lesezeichen, Farbmarkierung, Notizen, Arbeitslistenfarben, Rechtsklick-Menü, Versandpaket
- Extras: Prüfwerkstatt mit Snapshot-Nachprüfung, Referenzfälle mit Abgleich, Massenfälle, Nachweise
- Hell/dunkel mit abgestimmter Farbfamilie, graue Anmeldeseite, Start mit einem Befehl (`demo.ps1`)

## Version 1.1.0 – Krankenhausabrechnungsprüfung (erledigt: #449–#469)
- Aktensichtung für große Akten (3.000 Dokumente): Dokumentklassen, Auftrag mit Fragen, Nachlieferung, Dubletten, fast gleiche Dokumente, Volltextsuche
- Stellungnahme je Frage mit laufender Vollständigkeitsprüfung und Belegen aus dem Leser
- Kodiervergleich Krankenhaus gegen MD mit Grouper-Schnittstelle und synthetischem Stub
- Übersicht mit Fachbereichen

## Version 1.2.0 – DRG-Auftrag und Abfragen (erledigt: #478–#498)
- Prüfumfang der Kodierung je Frage, vorab sichtbar, Nachfrage vor Änderungen außerhalb
- Auftragsart und Folgeauftrag mit Unterlagen aus dem Vorauftrag
- Auftragsart als Spalte der Fallliste
- Anforderungsregister Sicherheit und Datenschutz

## Phase 6 – Abfragen wie in Azure DevOps (erledigt in 1.2.0)
- Spaltenbreiten per Ziehen anpassen (#400)
- Abfrage-Editor mit Bedingungen und Und/Oder (#401)
- Abfragen serverseitig speichern und im Team teilen (#402)
- Ansicht der Prüfwerkstatt im Konto statt im Browser

## Danach

- Sozialmedizinische Fallberatung (SFB) als eigenes Aktenprofil, sobald Kapitel und Ergebnisarten fachlich beschrieben sind
- Korrespondenz mit Versandstatus und Fehlerursache; Rückgabe von Änderungen außerhalb des Prüfumfangs an das Fachsystem (fachlich klären)
- Fallbezogene Rechte je Team oder Zuständigkeit (Anforderungsregister TZ-03)
- Verbindliche Schnittstellenbeschreibung eines Fachsystems einholen und den ersten echten Adapter hinter dem Eingangsvertrag bauen
- Regelwerk-Redaktion in der Oberfläche (Entwurf, Review, Aktivierung mit Vier-Augen-Prinzip)
- Asynchroner Eingang (Nachrichten) und Rückgabe per Push, wenn ein Fachsystem es verlangt
- Externe Sicherheitsprüfung
