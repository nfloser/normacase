# NormaCase

[![CI](https://github.com/nfloser/normacase/actions/workflows/ci.yml/badge.svg)](https://github.com/nfloser/normacase/actions/workflows/ci.yml)
[![Security](https://github.com/nfloser/normacase/actions/workflows/security.yml/badge.svg)](https://github.com/nfloser/normacase/actions/workflows/security.yml)
[![Release](https://img.shields.io/github/v/release/nfloser/normacase?label=Version)](https://github.com/nfloser/normacase/releases)
[![Lizenz](https://img.shields.io/badge/Lizenz-alle%20Rechte%20vorbehalten-lightgrey)](#lizenz)

**Nachvollziehbare Entscheidungsunterstützung für die sozialmedizinische Begutachtung.**
NormaCase prüft Anträge nach festen, versionierten Regeln und zeigt zu jedem Ergebnis den vollständigen Entscheidungspfad. Fehlen Angaben, entsteht eine gezielte Rückfrage; widersprechen sich Belege, entscheidet ein Mensch.

*In English:* NormaCase is a rule-based decision support platform for medical assessments. Every result shows its full decision trail; missing information leads to a targeted follow-up request, conflicting evidence goes to a human, and approval follows the four-eyes principle. Built with Java/Spring Boot, Angular and PostgreSQL.

**Angular · TypeScript · RxJS · Java 25 · Spring Boot 4.2 · PostgreSQL 17 · Docker · Kubernetes**

[Lokal starten](#lokal-starten) · [So arbeitet NormaCase](#so-arbeitet-normacase) · [API-Vertrag](backend/src/main/resources/static/api/v1/openapi.yaml) · [Dokumentation](#dokumentation)

![Prüfwerkstatt mit Fallakte: Arbeitslisten, Vorgänge und Begründung Modul für Modul](docs/screenshots/01-pruefung.png)

> Alle Personen, Befunde und Vorgänge in diesem Repository sind frei erfunden. Die Regeln bilden öffentliche Vorgaben vereinfacht nach und sind kein geprüftes Regelwerk eines Medizinischen Dienstes.

| | |
|---|---|
| 118 Paritätsfälle exakt wie die frühere .NET-Engine | 135 fiktive Demo-Vorgänge in allen Arbeitslisten |
| Bewertung p95 rund 5 ms (k6 in der CI) | Barrierefreiheit mit axe geprüft |

## Warum NormaCase

Sozialmedizinische Gutachten entscheiden über Pflegegrade, Hilfsmittel, Krankenfahrten oder darüber, ob eine Krankenhausrechnung stimmt. Heute heißt das oft: eine Akte mit hunderten oder tausenden Seiten, Vorgaben, die sich zum Stichtag ändern, Unterlagen, die fehlen oder sich widersprechen, und ein Ergebnis, das auch Jahre später noch nachvollziehbar sein muss. Viel Zeit geht dabei nicht in die eigentliche Beurteilung, sondern ins Suchen, Ordnen und Nachfragen.

NormaCase nimmt diese Arbeit ab, ohne dem Menschen die Entscheidung abzunehmen:

- **Regeln getrennt vom Code.** Vorgaben liegen als versionierte Regelwerke vor und gelten zum richtigen Stichtag. Eine neue Fassung ist ein neues Regelwerk, kein Software-Update.
- **Jedes Ergebnis begründet.** Die Bewertung ist deterministisch und zeigt den vollständigen Weg von der Angabe über die Regel bis zur Quelle, mit Verweis auf die Seite in der Akte.
- **Ausnahmen statt Stapel.** Eindeutige Fälle sind zur Bestätigung vorbereitet, fehlende Angaben werden gezielt nachgefordert, Widersprüche gehen an einen Menschen. Freigegeben wird immer nach dem Vier-Augen-Prinzip.
- **Akten, die sich ordnen.** Wo kein Regelwerk entscheidet, wie bei der Krankenhausabrechnungsprüfung, ordnet NormaCase die Akte nach den Fragen des Auftrags, findet Dubletten und durchsucht den Text. Die Stellungnahme prüft laufend, was noch fehlt.
- **Daten nur so lange wie nötig.** NormaCase hängt per API zwischen den bestehenden Fachsystemen und löscht Fallinhalte, sobald das Ergebnis übernommen ist. Es bleibt nur ein Nachweis ohne Fallinhalt.

NormaCase trifft keine Entscheidung mit KI und ersetzt keine Gutachterin. Es sorgt dafür, dass sie mit vollständigen, geordneten Unterlagen und einer nachvollziehbaren Begründung arbeitet.

NormaCase ist ein Neuaufbau: Die erste Fassung (.NET/React) liegt eingefroren unter [`legacy/`](legacy/). Die neue Java-Regel-Engine muss in der CI für alle 118 Prüffälle exakt dieselben Ergebnisse liefern wie die alte.

## Drei Wege eines Antrags

| Eindeutig | Unvollständig | Widersprüchlich |
|---|---|---|
| ![Befundbericht im Leser](docs/screenshots/02-befundbericht.png) | ![Fehlende Angabe Modul 4](docs/screenshots/03-rueckfrage.png) | ![Merkzeichen aG angegeben, Ausweis zeigt G](docs/screenshots/05-widerspruch.png) |
| Gerda Lehmann: 62,5 Punkte, Pflegegrad 3. Regel, Fassung und Quelle stehen am Ergebnis. | Werner Kowalski: Modul 4 fehlt. NormaCase fragt genau diesen Wert nach und bewertet dann neu. | Ulrich Hartmann: Angabe und Ausweis passen nicht zusammen. Ein Mensch entscheidet. |

| Angaben ergänzen | Vier-Augen-Freigabe | Nachweis ohne Fallinhalt |
|---|---|---|
| ![Rückfrageformular](docs/screenshots/04-angaben-ergaenzen.png) | ![Freigabe durch zweite Person](docs/screenshots/06-freigabe.png) | ![Entscheidungsnachweis](docs/screenshots/07-nachweis.png) |

## Fallakte und Dokumente

![Begründung mit Verweis auf die Fundstelle, Erhebungsbogen daneben hervorgehoben](docs/screenshots/16-fundstelle.png)

Jede Angabe in der Begründung verweist auf Dokument und Seite, aus der sie stammt; ein Klick öffnet die Seite und hebt sie hervor. Erfüllte Zweige sind zugeklappt, alles Offene oder Nicht-Erfüllte ist sichtbar. Die Akte ist nach Dokumentart gegliedert (Auftrag und Antrag, ärztliche Unterlagen, Pflege und Erhebung, Bescheide und Nachweise) und zeigt, was in die Bewertung eingeht und welche Nachweise fehlen. Der Leser kommt mit dem zurecht, was tatsächlich eingeht: PDF, gescannte Bild-PDFs, Handyfotos, mehrseitige Faxe (TIFF, Seiten erzeugt der Server) und Textexporte. Großansicht per F, eigenes Fenster für den zweiten Bildschirm.

| Fax (TIFF, 2 Seiten) | Eigenes Fenster | Spalten per Ziehen |
|---|---|---|
| ![Pflegetagebuch als Fax](docs/screenshots/18-fax.png) | ![Dokument im eigenen Fenster](docs/screenshots/17-eigenes-fenster.png) | ![Spaltenoptionen mit Griff zum Ziehen](docs/screenshots/19-spaltenoptionen.png) |

## Krankenhausabrechnungsprüfung: Akte sichten, Fragen beantworten

Bei der DRG-Prüfung gibt es kein Regelwerk, das entscheidet. NormaCase ordnet die Akte nach den Fragen des Auftrags (auch bei 3.000 Dokumenten), durchsucht den Text und führt dann zur Stellungnahme: Akte links, Fragen rechts. Je Frage wählt der Gutachter ein Ergebnis, schreibt die Stellungnahme und übernimmt das Blatt, das gerade im Leser steht, als Beleg. Was noch fehlt, steht laufend oben, und ein Klick springt zum Feld. „Nicht beurteilbar“ lässt sich nur abschließen, wenn für die Frage wirklich Unterlagen fehlen. Abgeschlossen wird erst ohne offene Angaben; danach gibt eine zweite Person frei.

Bringt der Auftrag die Kodierung des Krankenhauses mit, steht darüber der Kodiervergleich: Krankenhaus und Medizinischer Dienst nebeneinander, darüber die Auswirkung auf DRG, Relativgewicht und Betrag. Ersetzen, Hinzufügen und Streichen sind getrennte Handgriffe und bleiben als solche sichtbar. Gruppiert wird über eine austauschbare Schnittstelle; mitgeliefert ist nur ein **synthetischer Grouper** mit erfundenen Werten, der Unbekanntes „nicht gruppierbar“ nennt statt zu schätzen. Welche Bereiche der Kodierung die Fragen beauftragen, steht vor der Bearbeitung da; vor einer Änderung außerhalb fragt NormaCase nach, statt erst hinterher zu warnen. Beim Folgeauftrag nennt die Aktensichtung den Vorauftrag und blendet auf Wunsch aus, was dort schon begutachtet wurde.

![Kodiervergleich: Hauptdiagnose getauscht, SYN-E31 wird SYN-F32, −3.600 €](docs/screenshots/22-kodiervergleich.png)

| Aktensichtung (3.000 Dokumente) | Stellungnahme mit offenen Angaben |
|---|---|
| ![Akte nach Fragen geordnet, ein Dokumentpaar fast gleich](docs/screenshots/20-aktensichtung.png) | ![Offene Angabe: Beleg aus der Akte fehlt](docs/screenshots/21-stellungnahme.png) |
| **Prüfumfang vor der Änderung** | **Folgeauftrag** |
| ![Nebendiagnose außerhalb des Prüfumfangs: NormaCase fragt vor dem Streichen nach](docs/screenshots/23-kodiervergleich-pruefumfang.png) | ![Folgeauftrag mit Vorauftrag, 17 Dokumente lagen dort schon vor](docs/screenshots/24-aktensichtung-folgeauftrag.png) |

Ausprobieren: als `gutachterin.a` in der *Unterlagensichtung* den Vorgang DRG-2026-300214 öffnen, Reiter *Stellungnahme*, dort T84.5 streichen. Den ganzen Ablauf in fünf Minuten beschreibt die [Demo-Anleitung](demo/README.md).

## Arbeiten wie im Fallexplorer

![Fallliste mit Zeilenfärbung nach Bearbeitungsstand, Fallakte ausgeblendet](docs/screenshots/09-fallliste.png)

- **Arbeitslisten** nach Bearbeitungsstand: Zur Freigabe vorbereitet, Informationen nachfordern, Gegenprüfung erforderlich, Technische Klärung, Unterlagensichtung; dazu Bestätigt und Versendet.
- **Fallliste wie eine Abfrage in Azure DevOps**: Zeilenfärbung (abschaltbar), Spaltenoptionen mit Reihenfolge per Ziehen, Filter je Spalte, Sortierung, gespeicherte Abfragen. Dazu ein **Abfrage-Editor** mit Bedingungen, Und/Oder und Klammern, etwa „Frist in den nächsten 7 Tagen und Ergebnis ist Angaben unvollständig“. Abfragen liegen im Konto und lassen sich mit einer Rolle teilen. Vorschau unten oder rechts, Größe per Trenner, Fallakte per F4 aus- und einblenden, Doppelklick öffnet die Vollansicht.
- **Meine Ablage** je Konto: eigene Ordner mit Unterordnern und Farben, Lesezeichen, Farbmarkierung, Notizen, eigene Arbeitslistenfarben. Alles auch per Rechtsklick (oder Umschalt+F10).
- **Hell, dunkel oder wie das System**, mit einer gemeinsamen Farbfamilie für Arbeitslisten und Markierungen.

![Abfrage-Editor: fehlende Angaben größer 0 und (Frist in den nächsten 30 Tagen oder Arbeitsliste Unterlagensichtung)](docs/screenshots/25-abfrage-editor.png)

| Rechtsklick-Menü und Meine Ablage | Dunkelmodus |
|---|---|
| ![Kontextmenü mit Markieren, Verschieben, Lesezeichen, Notiz, Bestätigen](docs/screenshots/10-ablage-kontextmenue.png) | ![Fallliste im Dunkelmodus](docs/screenshots/13-dunkel.png) |

| Eigene Ordner, Lesezeichen, Notiz | Nachweise eines Vorgangs |
|---|---|
| ![Meine Ablage mit Unterordner, Lesezeichen, Farbmarkierung und Notiz](docs/screenshots/14-meine-ablage.png) | ![Entscheidungsnachweise ohne Fallinhalt](docs/screenshots/15-nachweise.png) |

## Extras

| Prüfwerkstatt | Referenzfälle |
|---|---|
| ![Regelwerk ausprobieren mit Entscheidungsweg](docs/screenshots/11-pruefwerkstatt.png) | ![13 von 13 Beispielen wie erwartet](docs/screenshots/12-referenzfaelle.png) |

- **Prüfwerkstatt**: Regelwerk wählen, Beispiel laden, Angaben ändern, prüfen; Ergebnis und Snapshot exportieren, Snapshot später gegen den gespeicherten Nachweis nachprüfen.
- **Referenzfälle**: alle Beispiele der Regelwerke neu bewerten und mit dem dokumentierten Ergebnis abgleichen.
- **Massenfälle**: Plattformfälle nach Arbeitsliste und Ergebnis.
- **Nachweise prüfen**: Entscheidungsnachweise eines Vorgangs, ohne Fallinhalt.

Die Screenshots entstehen bei jedem Build automatisch aus dem laufenden Stack (`frontend/e2e/zz-screenshots.spec.ts`).

## Lokal starten

### macOS – Erststart auf einem neuen Rechner

Voraussetzungen: Docker Desktop ist installiert und läuft, Git ist verfügbar (`git --version`) und eine Internetverbindung besteht. Auf dienstlichen Rechnern ist eine Freigabe für die Installation und Ausführung erforderlich. Git fehlt? `xcode-select --install` installiert die Apple Command Line Tools nach Bestätigung im Systemdialog.

Den gesamten folgenden Block einmal in das macOS-Terminal kopieren (kein vorheriger ZIP-Download, kein PowerShell nötig):

```bash
git clone --depth 1 https://github.com/nfloser/normacase.git "$HOME/Downloads/normacase" && \
cd "$HOME/Downloads/normacase" && \
docker compose up --build -d && \
docker compose wait demo-host && \
test "$(docker inspect --format '{{.State.ExitCode}}' "$(docker compose ps -aq demo-host)")" = 0 && \
curl --retry 30 --retry-connrefused --retry-delay 2 --max-time 5 -fsS http://localhost:4200/api/v1/system -o /dev/null && \
open http://localhost:4200
```

Der Befehl lädt den aktuellen Stand herunter, startet die Dienste, wartet auf die erfolgreiche Einlieferung der fiktiven Fälle und öffnet die Prüfwerkstatt. Der erste Build dauert einige Minuten. Anmeldung: `gutachterin.a` oder `freigabe.c`, Passwort jeweils `demo`. Nur synthetische Daten verwenden.

Der Download überschreibt keinen vorhandenen Ordner. Falls `~/Downloads/normacase` bereits existiert und die eigene NormaCase-Kopie enthält, dort erneut starten (ohne erneuten Download): `cd ~/Downloads/normacase && docker compose up --build -d && docker compose wait demo-host && open http://localhost:4200`. Beenden: `cd ~/Downloads/normacase && docker compose down`. Der Datenbankstand bleibt erhalten.

### Aus einem bereits heruntergeladenen Repository starten

Voraussetzung ist Docker (unter Windows Docker Desktop). Dann reicht ein Befehl:

| System | Befehl |
|---|---|
| Windows | Doppelklick auf `demo.cmd` oder in PowerShell `.\demo.ps1` |
| macOS, Linux | `pwsh ./demo.ps1` oder `docker compose up --build` |

Das Skript startet Docker Desktop bei Bedarf, baut und startet PostgreSQL, Keycloak, Backend, Oberfläche und eine Fachsystem-Attrappe, wartet, bis die 135 Demo-Vorgänge eingeliefert sind, und öffnet die Prüfwerkstatt unter <http://localhost:4200>. Der erste Start dauert einige Minuten.

| Aufruf | Wirkung |
|---|---|
| `.\demo.ps1 -Reset` | alles auf Anfang, alle Vorgänge wieder unbearbeitet |
| `.\demo.ps1 -Stop` | beenden, Stand bleibt erhalten |
| `.\demo.ps1 -Monitoring` | zusätzlich Prometheus und Grafana |

Konten: `gutachterin.a` (prüfen, bestätigen) und `freigabe.c` (freigeben), Passwort jeweils `demo`. Alle Konten stehen in [ops/keycloak](ops/keycloak/README.md).

Vier-Augen-Ablauf ausprobieren:

1. Als `gutachterin.a` anmelden, in „Zur Freigabe vorbereitet“ einen Vorgang per Doppelklick öffnen, Begründung und Dokumente ansehen, **Bestätigen**.
2. Abmelden, als `freigabe.c` anmelden, unter „Bestätigt“ **Freigeben**. Wer bestätigt hat, kann nicht selbst freigeben.
3. Fälle in „Informationen nachfordern“ lassen sich über **Angaben ergänzen** vervollständigen; NormaCase bewertet dann neu. Widersprüche landen in „Gegenprüfung erforderlich“, Vorgänge ohne Regelwerk in „Unterlagensichtung“.

Wer den Stack schon vor dem 21.11.2026 gestartet hatte, setzt die Datenbank einmal zurück (`.\demo.ps1 -Reset`), damit das eingeschränkte Laufzeitkonto angelegt wird.

Mit `docker compose --profile monitoring up --build` kommen Prometheus (<http://localhost:9090>) und Grafana (<http://localhost:3000>, Dashboard „NormaCase – Betrieb“) dazu. Entwicklung ohne Container: [backend/](backend/README.md) und [frontend/](frontend/README.md).

## Fertige Images

Jedes Release veröffentlicht Backend, Frontend und Knowledge als Images für amd64 und arm64 in der GitHub Container Registry, jeweils mit SBOM und signiertem Herkunftsnachweis:

```bash
docker pull ghcr.io/nfloser/normacase-backend:1.2.0
gh attestation verify oci://ghcr.io/nfloser/normacase-backend:1.2.0 --owner nfloser
kubectl apply -f normacase-1.2.0-kubernetes.yaml   # liegt am Release, Images mit festem Digest
```

Die Demo lässt sich auch mit den fertigen Images statt eines lokalen Builds starten:

```bash
docker compose -f compose.yaml -f compose.release.yaml up --no-build
```

## So arbeitet NormaCase

1. Ein Fachsystem liefert einen Vorgang über `POST /api/v1/intake` ein (oder bewertet nur, ohne Vorgang, über `POST /api/v1/assessments`).
2. Die Regel-Engine bewertet deterministisch gegen das angegebene Knowledge Release und schreibt einen Nachweis ohne Fallinhalt.
3. Unvollständige Fälle landen in „Informationen nachfordern“, widersprüchliche in „Gegenprüfung erforderlich“, eindeutige in „Zur Freigabe vorbereitet“.
4. Eine Gutachterin bestätigt, eine zweite Person gibt frei.
5. Das Fachsystem holt das Ergebnis ab und quittiert; NormaCase löscht Fall, Identifikationsdaten und Dokumente sofort.

Vertrag: [`openapi.yaml`](backend/src/main/resources/static/api/v1/openapi.yaml) (zur Laufzeit unter `/api/v1/openapi.yaml`).

## Dokumentation

- [System Design](docs/01-system-design.md) – Zweck, Rollen, Anwendungsfälle, Domänenmodell, Qualitätsziele
- [Architektur](docs/02-architektur.md) – Module, Schnittstellen, Datenfluss, Technik
- [Datenschutz und Datenhaltung](docs/03-datenschutz-und-datenhaltung.md) – Verarbeitung ohne Vorhaltung, Zuordnung zu SDM, BSI TR-03161, SGB V
- [Qualität und Betrieb](docs/04-qualitaet-und-betrieb.md) – Auth, Sicherheit, Rate Limiting, Caching, Logs, Monitoring, Tests, Skalierung, Hosting, CI/CD
- [Architekturentscheidungen (ADRs)](docs/adr/)
- [Roadmap](docs/ROADMAP.md) – Phasen und Stand
- [TR-03161-Checkliste](docs/sicherheit/tr-03161-checkliste.md)
- [Betrieb: Kubernetes](ops/k8s/), [Monitoring](ops/monitoring/), [Lasttest](ops/load/)
- [Entwicklungsregeln](AGENTS.md)

## Entwicklung

Jede Änderung läuft über Issue, Branch, Tests, Pull Request, CI und Review, bevor sie nach `main` kommt. Die CI baut Backend und Oberfläche, prüft die Regel-Engine gegen die alte .NET-Engine, startet den kompletten Stack mit Docker Compose, spielt die Demo im Browser durch und validiert die Kubernetes-Manifeste. Jeder Pull Request durchläuft außerdem CodeQL und Trivy. Ein Release-Tag baut die Images für amd64 und arm64, scannt sie, veröffentlicht sie mit SBOM und signiertem Herkunftsnachweis in der GitHub Container Registry und hängt die Kubernetes-Manifeste mit festen Digests ans Release. Regeln und Architekturvorgaben stehen in [AGENTS.md](AGENTS.md); Einstieg ohne Container über [backend/](backend/README.md) und [frontend/](frontend/README.md).

## Lizenz

© Nils Flöser. Alle Rechte vorbehalten. Der Quellcode ist zur Ansicht und Bewertung öffentlich; eine Nutzung, Weitergabe oder Veränderung bedarf der Zustimmung.
