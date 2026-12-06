# Changelog

## Unveröffentlicht

- `compose.release.yaml`: Demo mit den veröffentlichten Images starten, ohne lokalen Build

## 1.2.0 – 2026-12-06

DRG-Prüfung näher am Ablauf des Gutachters und Abfragen wie in Azure DevOps. Version 1.1.0 (Krankenhausabrechnungsprüfung mit Aktensichtung, Stellungnahme und Kodiervergleich) wurde nicht separat veröffentlicht und ist hier enthalten.

**Prüfumfang der Kodierung**
- Fragen zur Kodierung nennen optional die beauftragten Bereiche (`codingScope`: Hauptdiagnose, Nebendiagnosen, Prozeduren); ohne Angabe gilt die ganze Kodierung
- Der Kodiervergleich zeigt je Bereich vorab „Frage 02“ oder „nicht beauftragt“ und fragt vor der ersten Änderung außerhalb nach, statt erst hinterher zu warnen; gesperrt wird nichts
- Die laufende Vollständigkeitsprüfung nennt Änderungen außerhalb des Prüfumfangs; ein Tausch von Haupt- und Nebendiagnose zählt als Hauptdiagnose

**Auftragsart und Folgeauftrag**
- Auftragsarten im Aktenprofil (`orderTypes`), im DRG-Profil Erstauftrag und Folgeauftrag als Entwurf
- Ein Folgeauftrag nennt den Vorauftrag und die Unterlagen, die schon dort vorlagen; die Aktensichtung zeigt das am Dokument und blendet auf Wunsch alles aus, was schon begutachtet wurde
- Neue Spalte „Auftragsart“ in der Fallliste, als Auswahl filterbar und im Abfrage-Editor nutzbar
- Vorführfall 300214 ist ein Folgeauftrag, 300214 und 300417 haben einen Prüfumfang

**Abfragen und Ansicht**
- Abfrage-Editor über der Fallliste: Bedingungen aus Feld, Operator und Wert mit Und/Oder und Klammern; Fristen „in den nächsten N Tagen“
- Gespeicherte Abfragen liegen im Konto und lassen sich lesend mit einer eigenen Rolle teilen; ändern und löschen kann nur, wer sie angelegt hat
- Die Ansicht der Prüfwerkstatt (Spalten, Sortierung, Färbung, Vorschau, Dichte) liegt ebenfalls im Konto; im Browser bleibt nur das Farbschema
- Filter und Bedingungen auf Namen werden nie gespeichert; der Server lehnt sie ab

**Sicherheit und Datenschutz**
- Anforderungsregister (`docs/sicherheit/anforderungsregister.md`): DSGVO, SGB I/V/X, SDM und BSI TR-03161 je Anforderung mit Zuständigkeit, Umsetzung, Nachweis und Stand; die CI prüft, dass jeder genannte Nachweis existiert. Keine Prüfbescheinigung

**Behoben**
- Die Vorschau zeigt nach Filter, Suche oder Abfrage keinen herausgefilterten Vorgang mehr, sondern den ersten sichtbaren

**Wartung**
- Angular 22.3.2, vitest 5.1.2, eslint 10.16.0, Playwright 1.65.2, Prettier 3.10.2
- Build-Image Maven 3.10 auf Java 25 (LTS); Dependabot schlägt keine Build-Images mehr vor, sie folgen von Hand dem Java-LTS
- CodeQL-Aktionen gemeinsam auf 4.39.5, `actions/checkout` 7.0.1, `softprops/action-gh-release` 3.0.5
- Code-Kommentare einheitlich auf Englisch

**Hinweise zum Update**
- Datenbank: Flyway-Migrationen V13 bis V16 (Prüfumfang, Vorauftrag, gespeicherte Abfragen, Ansicht) laufen beim Start automatisch
- API: neue Endpunkte `/api/v1/queries` und `/api/v1/preferences/view`; neue optionale Felder `order.orderType`, `order.previousOrder` und `questions[].codingScope` im Eingang, `orderType` in der Vorgangsliste. Bestehende Aufrufer müssen nichts ändern
- Abfragen und Ansicht aus dem Browser werden beim ersten Anmelden ins Konto übernommen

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
