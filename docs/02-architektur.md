# Architektur

Stand: 21.11.2026 · Entscheidungen im Einzelnen: [ADRs](adr/)

## 1. Überblick

Ein modularer Monolith in Spring Boot, eine Angular-Oberfläche und eine PostgreSQL-Datenbank. Alles läuft in Containern, ohne Verbindung nach außen.

```
┌──────────────── Fachsystem (MDconnect, MEDIKOS, …) ────────────────┐
└───────┬──────────────────────────────────────────────▲────────────┘
        │ Fall (REST/JSON, später Nachricht)            │ Ergebnis + Entscheidungspfad
┌───────▼──────────────────────────────────────────────┴────────────┐
│ NormaCase Backend (Spring Boot, ein Deployable)                    │
│                                                                    │
│  intake ──▶ assessment ──▶ workflow ──▶ outbound                   │
│    │            │             │             │                      │
│    │        knowledge      documents      audit ◀── alle Module    │
│    └──────── identity (Querschnitt: Rollen, fallbezogene Rechte) ──┘
│                                                                    │
└───────┬──────────────────────────────┬────────────────────────────┘
        │ JDBC                          │ OIDC
┌───────▼────────┐             ┌────────▼────────┐      ┌───────────────────┐
│ PostgreSQL     │             │ Keycloak (lokal)│      │ Angular-SPA       │
│ (Schemas je    │             │ oder Haus-IdP   │◀─────│ Prüfwerkstatt     │
│  Modul)        │             └─────────────────┘      └───────────────────┘
└────────────────┘
```

## 2. Module

Jedes Modul ist ein Java-Paket unter `de.normacase.<modul>` mit öffentlicher API im Wurzelpaket und Interna in `internal`. Spring Modulith prüft im Test, dass kein Modul in die Interna eines anderen greift und keine Zyklen entstehen. Module sprechen über ihre API oder über Anwendungsereignisse miteinander.

| Modul | Verantwortung | Eigene Daten |
|---|---|---|
| `intake` | Annahme, Schemaprüfung, Idempotenz, Normalisierung in das kanonische Fallmodell; Adapter je Eingangsweg | Eingangsquittung (Nachrichten-ID, Hash, Zeitpunkt) |
| `knowledge` | Laden, Prüfen und Aktivieren von Knowledge Releases; Abfrage „welche Regel galt am Stichtag“ | Releases, Packs, Regeln, Quellen (keine Fallbezüge) |
| `assessment` | Deterministische Regel-Engine; reine Funktion `(Fall, Release, Stichtag) → Ergebnis` | keine |
| `workflow` | Bearbeitungszustand, Arbeitskörbe, Bestätigung, Vier-Augen-Freigabe | Vorgänge in Bearbeitung (befristet), Review-Ereignisse |
| `grouping` | Gruppierung einer Kodierung über eine austauschbare Schnittstelle; ausgeliefert nur ein synthetischer Stub | Adapter für einen zertifizierten Grouper |
| `documents` | Dokumente eines Vorgangs für die Dauer der Bearbeitung bereitstellen (PDF-Leser); Aktensichtung nach Auftrag (`DossierTriage`) | befristeter Zwischenspeicher oder Durchreichen vom Fachsystem |
| `outbound` | Rückgabe an das Fachsystem, Wiederholung, Quittung | Ausgangsquittung |
| `audit` | Nachweis jeder fachlich relevanten Handlung, nur anfügend | Entscheidungsnachweise (ohne Fallinhalt) |
| `identity` | Abbildung der IdP-Rollen, Akteur, Sicherheitskonfiguration | keine |
| `system` | Plattformversion, Systemauskunft | keine |
| `common` | Striktes JSON, Problem Details, Uhr, Rate Limiting (offenes Modul ohne Fachbezug) | keine |

Die Regel-Engine (`assessment`) hängt weder von Spring noch von der Datenbank ab. Sie ist eine Bibliothek aus reinen Funktionen mit eigenen Unit- und Paritätstests.

## 3. Ablauf einer Bewertung

1. `intake` nimmt den Fall an, prüft Schema und Idempotenzschlüssel und erzeugt den kanonischen Fall. Der SHA-256-Hash der kanonischen Form wird festgehalten.
2. `knowledge` liefert das zum Stichtag gültige Release. Der Stichtag kommt aus dem Fall, nie aus der Systemuhr.
3. `assessment` bewertet und erzeugt Ergebnis und Entscheidungspfad.
4. `audit` schreibt den Entscheidungsnachweis: Vorgangs-ID, Eingabe-Hash, Plattform- und Release-Version, Regel-IDs, Ergebnis.
5. Eindeutig und nach Hausregel ohne Prüfung zulässig: direkt zu `outbound`. Sonst legt `workflow` einen befristeten Vorgang im passenden Korb an.

   Arbeitslisten (wie im bisherigen Fallexplorer): *Zur Freigabe vorbereitet* (eindeutig bewertet), *Informationen nachfordern* (`INCOMPLETE`), *Gegenprüfung erforderlich* (`HUMAN_REVIEW`), *Technische Klärung* (Fehler vor der Bewertung, nur mit `Prefer: handling=lenient` nach RFC 7240; sonst lehnt der Eingang ab) und *Unterlagensichtung* (Einlieferung ohne Regelwerk: nur Dokumente, keine Bewertung). Nach der Bestätigung folgen *Bestätigt* (wartet auf Freigabe) und *Versendet*.
6. Nach Freigabe gibt `outbound` das Ergebnis zurück. Mit der Quittung des Fachsystems löscht `workflow` den Fallinhalt; der Nachweis bleibt.

### Aktensichtung

Große Akten (bis 5.000 Dokumente je Vorgang) kommen über `POST /api/v1/intake/{processId}/documents` in Teilen an. `GET /api/v1/processes/{id}/dossier` ordnet sie nach dem Auftrag des Vorgangs: Dokumente, deren Klasse zu einem Prüfgegenstand einer Frage gehört, zuerst; dann der übrige Aufenthalt, Unterlagen außerhalb des Bezugszeitraums, Dokumente ohne Klasse und Datum und zuletzt exakte Dubletten. Jedes Dokument trägt den Grund seiner Einordnung. Welche Klassen zu welchem Prüfgegenstand gehören, steht in einem Aktenprofil (`dossier-profile.json`) im Knowledge-Verzeichnis, nicht im Code. Das Aktenprofil ist kein Regelwerk: Es bewertet nichts und blendet nichts aus.

Die Sichtung wertet keine Inhalte fachlich aus. **Fast gleiche Dokumente** (vorläufige und endgültige Fassung, erneuter Scan) erkennt sie über einen Fingerabdruck des Seitentexts: MinHash mit 64 festen Hashfunktionen über Wort-Dreiergruppen (`TextFingerprint`), beim Speichern berechnet. Zwei Dokumente gleicher Klasse gelten ab 40 von 64 gleichen Werten (Jaccard ≈ 0,62) als fast gleich; das spätere nennt das frühere als Bezug (`similarTo`, Grund `SIMILAR_CONTENT`). Die Stufe ändert sich dabei nicht, denn eine neuere Fassung kann gerade die Korrektur enthalten. Texte unter 24 Dreiergruppen bekommen keinen Fingerabdruck. Verworfen wurden ein Bild-Hash der Seite (Textseiten gleichen Layouts lagen zu nah beieinander) und SimHash (bei Texten von wenigen hundert Wörtern lagen zwei Fassungen und zwei Pflegekurven gleichen Aufbaus zu dicht beieinander für eine sichere Schwelle). Die Schwellen sind an synthetischen Texten geprüft, an echten Akten noch nicht.

**Auftragsart und Folgeauftrag.** Der Auftrag kann eine Auftragsart aus dem Aktenprofil tragen (`orderType`, im DRG-Profil Erstauftrag und Folgeauftrag). Bei einer Folgeart (`followUp: true`) nennt das Fachsystem unter `previousOrder` die Kennung des Vorauftrags, seinen Abschlusstag und welche Dokumente dieser Einlieferung schon dort vorlagen; ohne Folgeart wird `previousOrder` abgelehnt, ohne `previousOrder` eine Folgeart ebenso. NormaCase hält den Vorauftrag nicht vor (ADR 0003), das Fachsystem liefert seine Unterlagen erneut mit. Die Sichtung nennt sie mit dem Grund `PREVIOUS_ORDER`, ordnet sie aber nicht um; die Oberfläche kann auf das Neue seit dem Vorauftrag einschränken. Das Ergebnis des Vorauftrags kommt nicht mit; ob es gebraucht wird, ist im Aktenprofil als offene Fachfrage vermerkt.

**Volltextsuche.** `GET /api/v1/processes/{id}/dossier/search?q=` sucht über den Text der Seiten mit deutschen Wortstämmen (PostgreSQL `websearch_to_tsquery`, GIN-Index) und liefert höchstens 50 Fundstellen mit Ausschnitt, Dokument und Seite. Text kommt bei Textdokumenten aus dem Inhalt, bei PDF und Scans aus `textPages`, die das Fachsystem mitliefert (etwa aus der Texterkennung seines Scanners). NormaCase erkennt Text selbst noch nicht: eine eigene OCR braucht ein Modell, Rechenzeit je Seite und eine Prüfung der Erkennungsqualität, die zuerst mit echten Akten zu klären ist. Der Suchbegriff wird weder gespeichert noch protokolliert. Die Suche ordnet oder bewertet nichts, sie findet nur.

### Stellungnahme je Frage

Vorgänge mit Auftrag, aber ohne Regelwerk (etwa die DRG-Prüfung) enden nicht in einer Bewertung, sondern in der Stellungnahme des Gutachters. Je Frage des Auftrags gibt es ein Ergebnis, eine Stellungnahme als Text und Belege (Dokument und Blatt der Akte). Welche Ergebnisse es gibt, steht als `findings` im Aktenprofil, zusammen mit zwei Bedingungen: `requiresEvidence` (ohne Beleg nicht abschließbar) und `onlyWhenDocumentsMissing` (nur wählbar, wenn für den Prüfgegenstand der Frage Unterlagen fehlen).

`StatementCheck` im Modul `documents` prüft bei jeder Änderung, ob die Stellungnahme vollständig und stimmig ist, und gibt die Punkte als Codes zurück: blockierend (Ergebnis, Stellungnahme oder Beleg fehlt; Ergebnis passt nicht zum Stand der Unterlagen) oder als Hinweis (für die Frage fehlen Unterlagen, Beleg außerhalb des Zeitraums oder Dublette, angeforderte Unterlagen fehlen). Die Prüfung liest keinen Text und entscheidet nichts; sie verhindert nur das Abschließen, solange blockierende Punkte offen sind. Die Oberfläche zeigt sie laufend und springt per Klick zum Feld, statt erst beim Abschließen pauschal „weitere Angaben erforderlich“ zu melden.

`PUT /api/v1/processes/{id}/statement/questions/{questionId}` speichert eine Antwort und liefert den neuen Stand. `POST …/statement/completion` schließt ab und führt den Vorgang in die Vier-Augen-Freigabe; wer abschließt, gilt als bestätigende Person. Zurückweisen führt zurück in die Unterlagensichtung, wo die Antworten wieder änderbar sind. Nach der Freigabe enthält das Ergebnis für das Fachsystem unter `statement` die Antworten mit Ergebnis-ID, Text und Belegen.

### Kodiervergleich

Der Auftrag kann unter `order.hospitalCoding` die Kodierung des Krankenhauses mitbringen: abgerechnete DRG, Hauptdiagnose, Nebendiagnosen (ICD-10-GM) und Prozeduren (OPS). NormaCase prüft nur das Format, nicht gegen einen Katalog. Der Gutachter erfasst Änderungen als Liste mit getrennter Art (`REPLACE`, `ADD`, `REMOVE`) und Ziel (Haupt-, Nebendiagnose, Prozedur); `CodingChanges` leitet daraus deterministisch die Kodierung des MD ab und lehnt Unstimmiges ab (Kode nicht kodiert, doppelt geändert, Hauptdiagnose gestrichen, zugleich Haupt- und Nebendiagnose). `PUT /api/v1/processes/{id}/coding/changes` ersetzt die Liste, `GET …/coding` liefert beide Seiten gruppiert und die Differenz.

Fragen mit einem Prüfgegenstand zur Kodierung können unter `codingScope` nennen, nach welchen Bereichen sie fragen (`MAIN_DIAGNOSIS`, `SECONDARY_DIAGNOSIS`, `PROCEDURE`). Fehlt die Angabe, gilt die ganze Kodierung als beauftragt; bei anderen Prüfgegenständen wird sie abgelehnt. `CodingScope` berechnet daraus je Bereich die beauftragenden Fragen (`scope` im Kodiervergleich) und die geänderten Bereiche ohne Frage dazu (`outsideScope`). Ein Tausch von Haupt- und Nebendiagnose zählt als Änderung der Hauptdiagnose. Der Prüfumfang sperrt nichts: Die Oberfläche zeigt ihn vor der Bearbeitung und fragt vor der ersten Änderung eines nicht beauftragten Bereichs nach, die Vollständigkeitsprüfung nennt Änderungen außerhalb als Hinweis. Ob eine Prüferweiterung zulässig ist, entscheidet der Gutachter bzw. das führende Fachsystem.

Gruppiert wird über die Schnittstelle `Grouper` im Modul `grouping`. Die einzige Umsetzung liest eine Tabelle `grouper-table.json` aus dem Knowledge-Verzeichnis, die ganze Kodierungen exakt einer DRG zuordnet. Die Tabelle muss `SYNTHETIC` sein; im Repository liegt nur `knowledge/synthetic/grouper-stub` mit erfundenen Kennungen (`SYN-…`) und Werten. Kennt die Tabelle eine Kodierung nicht, ist das Ergebnis `UNKNOWN`, ohne Betrag. Ein echter, zertifizierter Grouper wird als eigener Adapter hinter derselben Schnittstelle angebunden, wenn Spezifikation und Lizenz vorliegen. Gruppierungsergebnisse werden nicht gespeichert, sondern bei jedem Abruf berechnet; die Rückgabe an das Fachsystem nennt Änderungen, Kodierung des MD und Stand des Groupers.

Die Vollständigkeitsprüfung gleicht den Kodiervergleich mit den Antworten ab, soweit das Aktenprofil es beschreibt: Prüfgegenstände mit `coding: true` betreffen die Kodierung, Ergebnisse mit `agreesWithHospital: true` stimmen dem Krankenhaus zu. Daraus entstehen nur Hinweise (Zustimmung trotz Änderung, Widerspruch ohne Änderung, Kodierung des MD nicht gruppierbar, Änderung außerhalb des Prüfumfangs). Nach jeder Änderung am Kodiervergleich prüft die Oberfläche neu, ohne Entwürfe zu verwerfen.

## 4. Schnittstellen

- **REST, versioniert** unter `/api/v1`. Vertrag als OpenAPI-Datei im Repository (`backend/src/main/resources/openapi/`), Abgleich zwischen Vertrag und Implementierung im Test.
- **Fehler** als RFC 9457 Problem Details mit stabilem `type` und Korrelations-ID; nie mit Fallinhalten.
- **Idempotenz** über `Idempotency-Key` beim Einliefern; gleiche Nachricht ergibt gleiche Antwort.
- **Headless und Prüfwerkstatt** nutzen dieselben Anwendungsfälle. Die Oberfläche bekommt keine eigene Fachlogik.
- **Asynchron** (Nachrichten) erst, wenn ein Fachsystem es verlangt; der Adapter-Rand ist dafür vorbereitet.

## 5. Frontend

Angular mit Standalone-Komponenten, Signals für Oberflächenzustand und RxJS für HTTP und Ereignisströme. Gestaltung nach dem bewährten Konzept der Prüfwerkstatt: links Körbe wie Ordner, in der Mitte die Fallliste wie ein Postfach, rechts die Fallakte mit Kriterien, Belegen und PDF-Leser. Die Begründung lässt sich auf- und zuklappen (voreingestellt offen: alles, was nicht erfüllt oder offen ist); jede Angabe verweist über die Fundstellen des Fachsystems auf Dokument und Seite. Der Leser gruppiert die Akte nach Dokumentart, zeigt fehlende Nachweise, hat eine Großansicht und öffnet ein Dokument in einem eigenen Fenster. Das Fenster wird aus der Anwendung heraus aufgebaut (gleiche Herkunft und CSP, keine Skripte im Fenster, Text nur über `textContent`), lädt seine Seiten selbst und schließt mit dem Vorgang; Blob-URLs werden beim Schließen freigegeben. Das Astryx-Theme (MIT) wird lokal eingebunden, nicht per CDN. Texte liegen in Übersetzungsressourcen (de-DE).

„Meine Ablage“ ordnet Vorgänge je Konto wie im bisherigen Fallexplorer: eigene Ordner mit bis zu fünf Ebenen und Farben, Lesezeichen, Farbmarkierung, Notizen und eigene Arbeitslistenfarben; bedient über Befehlsleiste, Menü „Fälle“ und Rechtsklick (auch Umschalt+F10). „Alle Vorgänge“ zeigt, was nicht in einem eigenen Ordner liegt, die Arbeitslisten zeigen weiterhin alles ihres Bearbeitungsstands. Die Ablage liegt serverseitig (`/api/v1/workspace`, `WorkspaceController`), damit sie auf jedem Gerät gleich ist; sie ändert weder Bearbeitungsstand noch Ergebnis. Freigabe und Versandpaket laufen über dieselben Anwendungsfälle wie in der Fallakte.

Die **Übersicht** zeigt je Fachbereich (Regelwerk oder Aktenprofil des Auftrags) die offenen Vorgänge je Arbeitsliste und öffnet den Bereich gefiltert. Fachbereiche sind keine eigenen Module: Arbeitslisten, Fallakte, Leser und Nachweis sind für alle gleich; was sich unterscheidet, steht im Regelwerk oder Aktenprofil.

Unter „Extras“ liegen die Werkzeuge des bisherigen NormaCase: die **Prüfwerkstatt** (Regelwerk wählen, Beispiel laden, Angaben ändern, über `POST /api/v1/assessments` prüfen, Ergebnis und Snapshot exportieren, Snapshot über `POST /api/v1/evidence/{id}/verification` nachprüfen), die **Referenzfälle** (alle Beispiele der Regelwerke mit dokumentiertem Ergebnis neu bewerten und abgleichen; dieselben Erwartungen prüft `KnowledgeExamplesTest`), die **Massenfälle** (Plattformfälle nach Arbeitsliste und Ergebnis) und **Nachweise prüfen** (Entscheidungsnachweise eines Vorgangs ohne Fallinhalt). Beispiele sind synthetische Falleingaben im Knowledge Pack (`knowledge/<pack>/examples/`) und werden über `GET /api/v1/knowledge/releases/{id}/examples/{exampleId}` geladen; sie gehören nicht zum Release-Hash.

Aus `legacy/angular-pilot` übernommen sind das exakte Dezimal-Parsing, die Darstellung des Entscheidungspfads und das Stylesheet. Die Anmeldung läuft über einen eigenen PKCE-Ablauf ohne Fremdbibliothek; Tokens liegen nur im Arbeitsspeicher.

## 6. Datenhaltung

PostgreSQL mit einem Schema je Modul. Migrationen laufen mit dem Eigentümerkonto, die Anwendung mit dem Laufzeitkonto `normacase_app`: nur Datenzugriff, keine Schemaänderung, Nachweise, Eingangsquittungen und Release-Register nur lesen und anfügen (`V4__runtime_role.sql`, `RuntimeRoleIntegrationTest`). Getrennte Konten je Modul würden getrennte Verbindungspools verlangen; das lohnt erst bei einer Aufteilung in mehrere Dienste. Migrationen mit Flyway, nur vorwärts. Fallinhalte liegen ausschließlich im Schema `workflow`, haben eine Ablaufzeit und werden nach Rückgabe gelöscht. Was dauerhaft bleibt, steht in [Datenschutz und Datenhaltung](03-datenschutz-und-datenhaltung.md).

## 7. Technik und Versionen

| Bereich | Wahl |
|---|---|
| Backend | Java 25 (LTS), Spring Boot 4.1, Spring Modulith 2.1, Spring Security (Resource Server), Jackson 3 |
| Persistenz | PostgreSQL 17, Flyway, `JdbcClient` (kein ORM: jede Spalte ist bewusst gewählt) |
| API | OpenAPI 3.1 als eingecheckte Datei, `OpenApiContractTest` gleicht sie mit den Endpunkten ab |
| Frontend | Angular 22, TypeScript strict, RxJS, Signals, Vitest, angular-eslint |
| Tests | JUnit 5, AssertJ, ArchUnit, Testcontainers, Playwright, axe |
| Betrieb | Docker Compose lokal, Kubernetes-Manifeste, Actuator, Micrometer/Prometheus |

Konkrete Versionsnummern stehen in `pom.xml` und `package.json` und werden dort gepflegt, nicht hier.
