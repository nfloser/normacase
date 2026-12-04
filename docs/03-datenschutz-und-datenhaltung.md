# Datenschutz und Datenhaltung

Stand: 21.11.2026 · Dieses Dokument ist ein Umsetzungskonzept, keine Zertifizierung und keine Rechtsberatung. Es zeigt, an welchen anerkannten Kriterien sich NormaCase ausrichtet und wie jedes Kriterium technisch belegt wird.

## 1. Grundsatz: verarbeiten, nicht vorhalten

NormaCase ist als Baustein für ein führendes Fachsystem gedacht. Das Fachsystem besitzt die Fallakte und trägt die Aufbewahrungspflichten. NormaCase hält Gesundheitsdaten nur so lange, wie es sie zur Bearbeitung braucht, und behält danach ausschließlich den Nachweis, wie eine Bewertung zustande kam.

| Betriebsart | Fallinhalt in NormaCase | Wann sinnvoll |
|---|---|---|
| **Durchreichen** (Standard für headless) | nur im Arbeitsspeicher während des Aufrufs | Fachsystem fragt, NormaCase antwortet sofort |
| **Befristet** (Standard mit Prüfwerkstatt) | im Schema `workflow`, mit Ablaufzeit, gelöscht nach Rückgabe-Quittung | Rückfragen, Vier-Augen-Freigabe |
| **Aufbewahrung** (nur auf ausdrückliche Konfiguration) | nach Hausregel | nur wenn das Haus NormaCase bewusst als Ablage nutzt; nicht Ziel des Projekts |

## 2. Was dauerhaft bleibt

| Feld | Zweck | Personenbezug | Löschregel |
|---|---|---|---|
| Vorgangs-ID des Fachsystems | Zuordnung des Nachweises zum Vorgang dort | pseudonym (Schlüssel liegt beim Fachsystem) | mit Löschung im Fachsystem, spätestens nach konfigurierter Frist |
| SHA-256 der kanonischen Eingabe | Beweis, welche Eingabe bewertet wurde, ohne sie zu speichern | keiner aus sich heraus | wie oben |
| Plattformversion, Release-ID, Stichtag | Reproduzierbarkeit | keiner | wie oben |
| Regel-IDs und Teilergebnisse je Kriterium | Entscheidungspfad ohne Werte | keiner | wie oben |
| Ergebnis | Nachweis | im Zusammenhang mit Vorgangs-ID | wie oben |
| Handelnde Person (technische ID), Rolle, Zeitpunkt | Vier-Augen-Nachweis | Beschäftigtendaten | nach Hausregel |

Befristet im Vorgang liegt bei der technischen Klärung zusätzlich ein Fehlercode (`UNKNOWN_RELEASE`, `INVALID_CASE_INPUT`), ein technischer Bezeichner ohne Fallinhalt; er wird mit dem Vorgang gelöscht. Vorgänge der Unterlagensichtung haben weder Falldaten noch Bewertung, nur Dokumente und den Anzeigenamen.

Zu jedem Dokument speichert NormaCase zusätzlich die Dokumentart (`category`: Auftrag/Antrag, ärztliche Unterlagen, Pflege, Bescheide und Nachweise, Sonstiges), das Ausstellungsdatum (`issued_on`) und in `documents.reference` die Herkunft einzelner Angaben als Feld-ID und Seitenzahl. Zweck: die Fallakte geordnet anzeigen und jede bewertete Angabe bis zur Seite im Beleg zurückverfolgen. Löschung: mit dem Dokument, also mit den Fallinhalten bei der Quittung. TIFF-Scans werden beim Eingang in PNG-Seitenvorschauen umgewandelt (höchstens 50 Seiten, 40 Megapixel je Seite); das Original bleibt unverändert und wird ebenso gelöscht.

Für die Aktensichtung kommen je Dokument die Dokumentklasse (`document_class`, Code der KDL) und der Eingangszeitpunkt (`received_at`) hinzu, dazu der Auftrag des Vorgangs in `documents.dossier_order`, `documents.order_question` und `documents.requested_document`: Aktenprofil, Bezugszeitraum, Fragen mit Prüfgegenstand und Fragetext sowie angeforderte Dokumentklassen mit Anforderungsdatum und Frist. Zweck: die Akte nach dem Auftrag ordnen und den Stand angeforderter Unterlagen zeigen. Der Fragetext ist Fallinhalt. Löschung: mit den Dokumenten des Vorgangs (Quittung, Rückzug, Fristablauf). Die Sortierung selbst wird nicht gespeichert, sondern bei jedem Abruf aus diesen Angaben berechnet.

Zum Auftrag gehören außerdem die Auftragsart (`order_type`) und beim Folgeauftrag die Kennung und der Abschlusstag des Vorauftrags (`previous_reference`, `previous_completed_on`) sowie in `documents.previous_order_document` die Kennungen der Dokumente, die schon im Vorauftrag vorlagen. Zweck: in der Aktensichtung zeigen, was seit dem Vorauftrag neu ist. Die Kennung des Vorauftrags ist eine technische Kennung des Fachsystems, kein Name. Löschung: mit dem Auftrag bzw. dem Dokument (`ON DELETE CASCADE`). Vom Vorauftrag selbst speichert NormaCase nichts.

Für die Volltextsuche liegt der Text je Seite in `documents.page_text` (mit Suchindex): bei Textdokumenten aus dem Inhalt, sonst aus dem vom Fachsystem mitgelieferten Text. Er ist Fallinhalt wie das Dokument und wird mit ihm gelöscht (Fremdschlüssel mit `ON DELETE CASCADE`). Suchbegriffe werden nicht gespeichert, nicht protokolliert und nicht in Metriken erfasst; die Antwort ist `Cache-Control: no-store`.

Je Dokument liegt außerdem ein Fingerabdruck des Seitentexts (`documents.document.text_fingerprint`, 64 MinHash-Werte). Zweck: fast gleiche Dokumente in der Aktensichtung nennen. Er ist aus dem Text abgeleitet, lässt ihn aber nicht wiederherstellen; gelöscht wird er mit dem Dokument.

Die Stellungnahme je Frage liegt in `documents.question_answer` (Ergebnis-ID, Text, wer zuletzt geändert hat und wann) und `documents.answer_evidence` (Dokument und Blatt je Beleg). Zweck: die Antwort des Gutachters bis zur Rückgabe an das Fachsystem halten und ihre Vollständigkeit prüfen. Der Text ist Fallinhalt; er steht nicht in Logs, Metriken, Fehlermeldungen oder im Nachweis, und abgelehnte Abschlüsse nennen nur Codes. Löschung: mit dem Auftrag bzw. dem Dokument (Fremdschlüssel mit `ON DELETE CASCADE`), also bei Quittung, Rückzug und Fristablauf. Nach der Freigabe steht die Stellungnahme bis zur Quittung zusätzlich im Ergebnis für das Fachsystem und wird dort mit der Quittung entfernt wie jedes andere Ergebnis.

Für den Kodiervergleich liegen die Kodierung des Krankenhauses (`documents.hospital_coding`, `documents.hospital_code`: abgerechnete DRG, Diagnose- und Prozedurkodes) und die Änderungen des Gutachters (`documents.coding_change`: Art, Ziel, alter und neuer Kode, wer und wann) vor. Diagnosekodes sind Gesundheitsdaten. Zweck: Gegenüberstellung und Rückgabe an das Fachsystem. Löschung: mit dem Auftrag (`ON DELETE CASCADE`), also bei Quittung, Rückzug und Fristablauf. Gruppierungsergebnisse werden nicht gespeichert.

Je Frage hält `documents.order_question.coding_scope` den Prüfumfang der Kodierung: welche Bereiche (Hauptdiagnose, Nebendiagnosen, Prozeduren) die Frage beauftragt, als technische Werte ohne Kodes. Zweck: den Prüfumfang vor der Bearbeitung zeigen und Änderungen außerhalb benennen. Löschung: mit der Frage, also mit dem Auftrag. Bestätigungen „Trotzdem ändern“ in der Oberfläche werden nicht gespeichert.

„Meine Ablage“ (Schema `workflow`, Tabellen `personal_folder`, `personal_mark`, `personal_queue_color`) ordnet Vorgänge je Konto: eigene Ordner mit Name und Farbe, je Vorgang Ordner, Farbmarkierung, Lesezeichen und eine Notiz (höchstens 1000 Zeichen), dazu eigene Farben der Arbeitslisten. Zweck: persönliche Arbeitsorganisation; andere Konten sehen nichts davon. Die Notiz ist Freitext und kann Fallbezug haben; sie wird deshalb wie ein Fallinhalt behandelt und bei der Rückgabe-Quittung gelöscht. Markierungen hängen am Vorgang und werden mit ihm gelöscht (`ON DELETE CASCADE`), Ordner bleiben, bis die Person sie löscht. Ordnernamen sind für Arbeitsbegriffe gedacht („Rückfragen diese Woche“), nicht für Personennamen; die Oberfläche weist darauf hin.

Im Browser der Nutzerin oder des Nutzers (`localStorage`, je Konto) liegt nur noch das Farbschema (hell, dunkel, wie das System). Ansicht und Abfragen aus älteren Ständen, die noch im Browser liegen, übernimmt die Oberfläche beim ersten Laden ins Konto und entfernt sie dann aus dem Browser. Nur ein älterer Server ohne Kontospeicher führt dazu, dass die Ansicht weiter im Browser bleibt.

Die Ansicht der Prüfwerkstatt liegt je Konto in `workflow.view_preference`: Spalten und Reihenfolge, Sortierung, Zeilenfärbung, Filterzeile, Vorschau (Lage und Größe), Zeilendichte, Explorer und Plattformfälle ein/aus. Zweck: dieselbe Ansicht auf jedem Gerät, ohne Browserspeicher. Keine Filterwerte, keine Fallinhalte. Löschung: mit dem Konto oder über `DELETE /api/v1/preferences/view`.

Gespeicherte Abfragen liegen je Konto in `workflow.saved_query`: Name, Anlegende Person (Anmeldename), optional eine Rolle, mit der sie lesend geteilt ist, und die Ansicht als JSON (Arbeitsliste, Spalten, Sortierung, Filter je Spalte, Bedingungen des Abfrage-Editors mit Feld, Operator, Wert, Und/Oder, Klammer). Zweck: Abfragen auf jedem Gerät und im Team nutzen. Filter und Bedingungen auf die Spalte „Fall / Auftrag“ können Namen enthalten; die Oberfläche lässt sie beim Speichern weg, der Server lehnt sie ab. Die übrigen Werte sind Anzeigewerte der Liste (Bearbeitungsstand, Frist, Ordnername u. Ä.), keine Fallinhalte. Löschung: durch die anlegende Person; wird ein Konto aufgelöst, löscht der Betrieb dessen Abfragen mit. Fallinhalte, Tokens und Dokumente landen nie im Browserspeicher. Löschregel: durch die Nutzerin oder den Nutzer (Abfrage löschen, Browserdaten löschen).

Nicht gespeichert werden: Namen, Geburtsdaten, Versichertennummern, Freitexte, Befunde, Dokumente, konkrete Kriterienwerte. Eine Revision kann das Ergebnis trotzdem nachprüfen, indem das Fachsystem die Originaleingabe erneut einreicht: gleicher Hash, gleiches Release, gleicher Stichtag ergeben das gleiche Ergebnis.

## 3. Zuordnung zu Kriterien

### 3.1 Standard-Datenschutzmodell (DSK, SDM)

| Gewährleistungsziel | Umsetzung in NormaCase | Beleg |
|---|---|---|
| Datenminimierung | Durchreichen als Standard; Nachweis ohne Inhalte | Test: nach Abschluss keine Fallinhalte in der DB |
| Verfügbarkeit | Zustandsloser Kern, Wiederanlauf ohne Datenverlust offener Vorgänge, Health-Checks | Readiness-Probe, Wiederanlauftest |
| Integrität | Hash der Eingabe, unveränderliche Releases, nur anfügendes Audit | DB-Rechte ohne UPDATE/DELETE auf Audit, Paritätstest |
| Vertraulichkeit | OIDC, Rollen, fallbezogene Rechte, TLS, keine Inhalte in Logs | Sicherheitstests, Log-Prüfung im CI |
| Nichtverkettung | Getrennte Schemas und DB-Rollen je Modul; Identifikationsdaten nie im Audit oder in Metriken | ArchUnit-/Schema-Test |
| Transparenz | Entscheidungspfad zu jeder Bewertung; dokumentierte Felder und Löschregeln (diese Tabelle) | API-Vertrag, Doku |
| Intervenierbarkeit | Menschliche Prüfung bei `INCOMPLETE`/`HUMAN_REVIEW`; Zurückweisen jederzeit; Rückzug und sofortige Löschung auf Anforderung des Fachsystems (`DELETE /api/v1/intake/{id}`) | `WorkflowIntegrationTest` |

### 3.2 DSGVO

- **Art. 25 (Datenschutz durch Technikgestaltung und Voreinstellungen):** Die datensparsamste Betriebsart ist die Voreinstellung; mehr Speicherung erfordert bewusste Konfiguration.
- **Art. 32 (Sicherheit der Verarbeitung):** Verschlüsselung im Transport, Zugriffskontrolle, Wiederherstellbarkeit, regelmäßige Prüfung durch automatisierte Tests im CI.
- **Art. 28 (Auftragsverarbeitung):** Im Zielbild verarbeitet NormaCase im Auftrag des Hauses auf dessen Infrastruktur; es gibt keine Übermittlung an Dritte.

### 3.3 § 276 SGB V (Medizinischer Dienst)

Die Vorschrift verlangt unter anderem, dass der Medizinische Dienst Identifikationsdaten getrennt von medizinischen Daten speichert und Sozialdaten nach fünf Jahren löscht. Beides liegt beim führenden Fachsystem. NormaCase unterstützt es, indem es

- Identifikationsdaten gar nicht dauerhaft hält,
- im befristeten Betrieb Identifikations- und Fachdaten in getrennten Tabellen führt,
- Löschfristen als Konfiguration mit Höchstwert umsetzt und die Löschung selbst protokolliert.

Alle Anforderungen aus DSGVO, SGB und BSI stehen mit Zuständigkeit, Nachweis und Stand im
[Anforderungsregister](sicherheit/anforderungsregister.md).

### 3.4 BSI TR-03161 (Teil 2 Webanwendungen, Teil 3 Hintergrundsysteme)

Die Richtlinie richtet sich an Anwendungen im Gesundheitswesen. NormaCase nutzt ihre Prüfaspekte als Checkliste. Die Zuordnung steht in [`docs/sicherheit/tr-03161-checkliste.md`](sicherheit/tr-03161-checkliste.md), jeweils mit Verweis auf Test oder Konfiguration. Schwerpunkte:

- Authentisierung und Sitzungsverwaltung über OIDC, kurze Token-Laufzeiten, Abmeldung serverseitig wirksam
- Autorisierung serverseitig, fallbezogen, nicht unterscheidbare Antwort bei fehlendem Recht
- Eingabeprüfung gegen Schema, Ausgabekodierung, Content Security Policy ohne externe Quellen
- Protokollierung ohne sensible Inhalte, Integrität der Protokolle
- Abhängigkeitsprüfung und SBOM im CI

## 4. Prüfbarkeit im Code

Jede Zusage oben ist durch einen automatischen Test belegt:

- `WorkflowIntegrationTest`: Nach der Quittung sind Fall, Identifikationsdaten, Dokumente und Rückgabeinhalt gelöscht; Fristablauf und Rückzug durch das Fachsystem löschen vollständig.
- `AssessmentApiIntegrationTest.auditTableHasNoColumnsForCaseContent`: Die Nachweistabelle hat nur die Spalten der Positivliste.
- `AssessmentApiIntegrationTest.caseValuesNeverReachTheLog`: Ein markierter Fallwert erscheint nach einem vollständigen Ablauf nicht im Log.
- `OperationsIntegrationTest`: Metriken enthalten keine Vorgangskennungen oder Felder.
- `ModularityTest`: Spring Modulith verhindert Zugriffe über Modulgrenzen.

## 5. Offene Punkte

- Abstimmung der Nachweisfelder mit Datenschutz und Revision eines echten Hauses.
- Rechtsgrundlage und Vertragsform hängen vom Einsatzort ab und sind nicht Teil dieses Repositorys.
