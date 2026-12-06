# Changelog

## Unveröffentlicht

**Wartung**
- Dependabot schlägt keine Maven-Build-Images mehr vor; das Image folgt von Hand dem Java-LTS (ADR 0001)

**Behoben**
- Die Vorschau zeigt nach Filter, Suche oder Abfrage keinen herausgefilterten Vorgang mehr, sondern den ersten sichtbaren; bei leerer Liste bleibt sie leer

**Auftragsart in der Fallliste**
- Neue wählbare Spalte „Auftragsart“ (Erstauftrag, Folgeauftrag) mit Bezeichnung aus dem Aktenprofil, als Auswahl filterbar und im Abfrage-Editor nutzbar

**Sicherheit und Datenschutz**
- Anforderungsregister (`docs/sicherheit/anforderungsregister.md`): DSGVO, SGB I/V/X, SDM und BSI TR-03161 je Anforderung mit Zuständigkeit (NormaCase, Haus, Fachsystem), Umsetzung, Nachweis und Stand; keine Prüfbescheinigung
- Die CI prüft, dass jeder genannte Test und jede Datei existiert

**Auftragsart und Folgeauftrag**
- Auftragsarten im Aktenprofil (`orderTypes`), im DRG-Profil Erstauftrag und Folgeauftrag als Entwurf
- Folgeauftrag nennt den Vorauftrag mit Kennung, Abschlusstag und den Dokumenten, die schon dort vorlagen; unstimmige Angaben werden beim Eingang abgelehnt
- Aktensichtung zeigt Auftragsart und Vorauftrag, nennt Dokumente aus dem Vorauftrag als Grund und schränkt auf Wunsch auf das Neue ein
- Vorführfall 300214 als Folgeauftrag

**Prüfumfang**
- Fragen zur Kodierung nennen optional die beauftragten Bereiche (`codingScope`: Hauptdiagnose, Nebendiagnosen, Prozeduren); ohne Angabe gilt die ganze Kodierung
- Kodiervergleich zeigt je Bereich vorab „Frage 02“ oder „nicht beauftragt“ und fragt vor der ersten Änderung außerhalb nach, statt sie zu sperren
- Hinweis in der laufenden Vollständigkeit bei Änderungen außerhalb des Prüfumfangs; ein Tausch von Haupt- und Nebendiagnose zählt als Hauptdiagnose
- Prüfumfang an den Fragen in Aktensichtung und Stellungnahme; Vorführfälle 300214 und 300417 mit Prüfumfang

**Ansicht im Konto**
- Spalten, Sortierung, Zeilenfärbung, Vorschau, Dichte und Explorer liegen im Konto (`/api/v1/preferences/view`) statt im Browser; die Browser-Ansicht wird einmal übernommen und dann entfernt
- Im Browser bleibt nur das Farbschema

**Abfragen auf dem Server und im Team**
- Gespeicherte Abfragen liegen im Konto statt im Browser (`/api/v1/queries`), bis 50 je Konto
- Lesend teilen mit einer eigenen Rolle (Gutachter, Freigabe); ändern und löschen nur durch die anlegende Person; links „Geteilte Abfragen“ mit Besitzer
- Filter und Bedingungen auf Namen lehnt der Server ab; Abfragen aus dem Browser werden beim ersten Laden übernommen

**Abfrage-Editor**
- Bedingungen wie in Azure DevOps: Feld (alle Spalten und Arbeitsliste), Operator je Feldart, Wert, verknüpft mit Und/Oder, aufeinanderfolgende Zeilen in Klammern gruppierbar
- Text: enthält, ist, ist nicht (mit Auswahl der vorhandenen Werte); Zahl und Datum: =, <, >, zwischen; Fristen „in den nächsten N Tagen“ nach deutschem Kalendertag
- Klammern zuerst, Und vor Oder; halb ausgefüllte Zeilen zählen nicht
- Bedingungen werden mit der Abfrage gespeichert, Bedingungen auf Namen nur in der Sitzung; Auswertung im Browser auf den geladenen Vorgängen

**Wartung**
- Build-Image des Backends auf Maven 3.10 mit Java 25 (LTS); Dependabot schlägt keine Nicht-LTS-Images mehr vor
- CodeQL-Aktionen gemeinsam auf 4.39.5, Dependabot aktualisiert sie künftig als Gruppe
- `actions/checkout` in der CI auf v7

## 1.1.0 – 2026-11-30

Krankenhausabrechnungsprüfung (DRG): Akte sichten, Fragen beantworten, Kodierung vergleichen. Ausgerichtet an einer Vorführung der Begutachtungssoftware in einer Testumgebung; Aktenprofil, Ergebnisarten und Grouper sind öffentliche Referenz bzw. synthetisch und fachlich nicht freigegeben.

**Aktensichtung**
- Dokumentklasse je Dokument als KDL-Code, Auftrag mit Fragen, Prüfgegenstand, Bezugszeitraum und angeforderten Unterlagen
- Nachlieferung von Unterlagen zu einem offenen Vorgang; bis 5.000 Dokumente je Vorgang
- `GET /api/v1/processes/{id}/dossier`: Akte nach Bezug zur Frage geordnet, mit Grund je Dokument, exakten Dubletten und dem Stand angeforderter Unterlagen (eingegangen, verspätet, fehlt)
- Aktenprofil Krankenhausabrechnungsprüfung (DRG) als öffentliche Referenz, fachlich nicht freigegeben
- Reiter „Aktensichtung“ in der Fallakte: Fragen, fehlende Dokumentklassen, angeforderte Unterlagen mit Frist, Gruppen mit Grund je Dokument, Filter; Unterlagensichtung beginnt dort
- Drei DRG-Vorführfälle, darunter eine große Akte mit 3.000 Dokumenten in 30 Lieferungen

**Fast gleiche Dokumente**
- Wort-Dreiergruppen des Seitentexts beim Speichern; verglichen wird ohne Vordruck (was in mehr als zwei Dokumenten des Vorgangs steht)
- Aktensichtung nennt bei fast gleichen Dokumenten gleicher Klasse das frühere als Bezug („fast gleich wie …“), ohne umzusortieren; Zahl oben an der Akte
- Vorführfall DRG-2026-300417 mit vorläufigem und endgültigem Entlassungsbericht

**Volltextsuche in der Akte**
- Text je Seite aus Textdokumenten oder aus `textPages` bei der Einreichung, Suchindex mit deutschen Wortstämmen
- `GET /api/v1/processes/{id}/dossier/search`: bis 50 Fundstellen mit Ausschnitt, Dokument und Seite
- Suche in der Aktensichtung; die Fundstelle öffnet das Dokument auf der Seite

**Stellungnahme je Frage**
- Reiter „Stellungnahme“ bei Vorgängen mit Auftrag: Akte links, Fragen rechts; je Frage Ergebnis, Stellungnahme und Belege
- Offene Angaben stehen laufend oben und springen zum Feld; Hinweise, wenn Unterlagen fehlen oder ein Beleg außerhalb des Zeitraums liegt oder eine Dublette ist
- „Nicht beurteilbar“ nur, wenn für die Frage tatsächlich Unterlagen fehlen; Ergebnisse und Bedingungen stehen im Aktenprofil
- „Blatt als Beleg übernehmen“ aus dem Leser
- Abschließen nur ohne offene Angaben, danach Vier-Augen-Freigabe; Zurückweisen führt in die Sichtung zurück
- Rückgabe an das Fachsystem enthält die Antworten; gelöscht wird mit der Quittung
- `GET /api/v1/processes/{id}/statement`, `PUT …/statement/questions/{questionId}`, `POST …/statement/completion`

**Kodiervergleich**
- Kodierung des Krankenhauses im Auftrag (`order.hospitalCoding`): abgerechnete DRG, Haupt- und Nebendiagnosen, Prozeduren; Prüfung nur im Format
- Änderungen des Gutachters getrennt als Ersetzen, Hinzufügen, Streichen; die Kodierung des MD folgt daraus, Unstimmiges wird abgelehnt
- Schnittstelle `Grouper` (Modul `grouping`), mitgeliefert nur ein synthetischer Stub mit erfundenen Werten; Unbekanntes heißt „nicht gruppierbar“
- Gegenüberstellung Krankenhaus | MD mit DRG, Relativgewicht, Betrag und Differenz im Reiter Stellungnahme
- Änderungen gehen mit der Stellungnahme zurück; `GET /api/v1/processes/{id}/coding`, `PUT …/coding/changes`
- Haupt- und Nebendiagnose in einem Schritt tauschen („Als Hauptdiagnose“); Rückgängig nimmt den Tausch ganz zurück
- Vorführfälle DRG-2026-300214 und DRG-2026-300417 mit Kodierung
- Hinweise, wenn Kodierung und Antwort zur Kodierprüfung nicht zusammenpassen oder die Kodierung des MD nicht gruppierbar ist; Aktenprofil kennzeichnet dafür `coding` und `agreesWithHospital`

**README und Vorführung**
- Screenshots von Aktensichtung, Stellungnahme und Kodiervergleich; Vorführablauf in fünf Minuten in `demo/README.md`

**Durchsicht vor dem Release**
- Meldungen zu unstimmigen Kodieränderungen nennen die Nummer der Änderung, nicht den Kode (keine Gesundheitsdaten in Fehlermeldungen)
- Speichern und Abholen der Stellungnahme laden die Dreiergruppen der Dokumente nicht mehr; Belege werden nur gegen die genannten Dokumente geprüft
- Neuprüfung nach einer Kodieränderung bricht das erste Laden der Stellungnahme nicht mehr ab
- Eindeutige Namen für Screenreader an den Knöpfen der Kodiertabelle und an „Beleg entfernen“
- Lint prüft auch die Ende-zu-Ende-Tests

**Abhängigkeiten**
- Spring Boot 4.2.0, Spring Modulith 2.2.0, typescript-eslint 8.74.0, @axe-core/playwright 4.14.1

**Übersicht**
- Fachbereiche als Kacheln: offene Vorgänge je Arbeitsliste, Prüfstand des Regelwerks oder Aktenprofils; ein Klick öffnet den Bereich gefiltert
- Spalte „Auftrag“ nennt bei Vorgängen mit Auftrag das Aktenprofil
- `GET /api/v1/knowledge/dossier-profiles`; die Vorgangsliste enthält `dossierProfile`

## 1.0.0 – 2026-11-24

Erste vollständige Fassung auf dem Pflicht-Stack (Angular, Spring Boot, PostgreSQL) mit dem Funktionsumfang des bisherigen NormaCase.

**Plattform**
- Deterministische Regel-Engine, 118 Paritätsfälle exakt wie die frühere .NET-Engine
- Versionierte Knowledge Packs mit Prüfsumme; öffentliche Referenzregelwerke als `PUBLIC_REFERENCE` gekennzeichnet
- Dokumente mit Art, Ausstellungsdatum und Fundstellen der Angaben; mehrseitige TIFF-Faxe werden serverseitig in Seiten umgewandelt
- Eingang über `POST /api/v1/intake` mit Idempotenz, nachsichtiger Modus (`Prefer: handling=lenient`) für technische Klärung
- Entscheidungsnachweis ohne Fallinhalt, Nachprüfung durch erneute Einreichung
- Zero Retention: Fallinhalte, Identifikationsdaten, Dokumente und Notizen werden bei der Quittung gelöscht
- Vier-Augen-Freigabe, Rollen über Keycloak (OIDC), Problem Details nach RFC 9457, OpenAPI-Vertrag mit Vertragstest

**Prüfwerkstatt (Oberfläche)**
- Arbeitslisten: Zur Freigabe vorbereitet, Informationen nachfordern, Gegenprüfung erforderlich, Technische Klärung, Unterlagensichtung, Bestätigt, Versendet
- Fallliste mit Zeilenfärbung, Spaltenoptionen, Filtern, Sortierung, gespeicherten Abfragen, Mehrfachauswahl und Sammelbestätigung
- Vorschau unten oder rechts, Vollansicht mit Dokumentenleser, Entscheidungsweg, Verlauf und Nachweis
- Begründung zum Auf- und Zuklappen; jede Angabe verweist auf Dokument und Seite, aus der sie stammt
- Fallakte nach Dokumentart mit Ausstellungsdatum, Kennzeichnung „in Bewertung verwendet“ und fehlenden Nachweisen; Leser mit Großansicht, eigenem Fenster, Seitenbreite und ganzer Seite; PDF, Scans, Fotos, Faxe (TIFF) und Textexporte
- Spaltenreihenfolge per Ziehen (Maus, Touch, Tastatur)
- Meine Ablage: Ordner, Lesezeichen, Farbmarkierung, Notizen, Arbeitslistenfarben, Rechtsklick-Menü, Versandpaket
- Extras: Prüfwerkstatt, Referenzfälle, Massenfälle, Nachweise
- Hell, dunkel oder wie das System; Tastaturbedienung; Barrierefreiheit mit axe geprüft

**Betrieb**
- Start mit einem Befehl (`demo.ps1` / `demo.cmd`), Docker Compose, Kubernetes-Manifeste
- Prometheus und Grafana optional, k6-Lasttest in der CI
- Auslieferung per Release-Tag: Images für amd64/arm64 in der GitHub Container Registry, mit SBOM und signiertem Herkunftsnachweis; Kubernetes-Manifeste mit festen Digests am Release
- CodeQL und Trivy bei jedem Pull Request; fremde Actions auf Commit-SHAs festgelegt
