# Anforderungsregister Sicherheit und Datenschutz

Stand: 04.12.2026 · Arbeitsgrundlage, keine Prüfbescheinigung und keine Rechtsberatung (#301).

Das Register ordnet jeder Anforderung eine Quelle mit Fassung, eine Zuständigkeit, die Umsetzung und einen Nachweis
im Repository zu. Es ersetzt nicht die Prüfung durch Datenschutz, Informationssicherheit und Revision eines Hauses;
ob eine Vorschrift im Einsatz tatsächlich anwendbar ist, entscheidet der Betreiber.

**Zuständigkeit**

- **NormaCase**: im Code, in der Konfiguration oder in der Doku dieses Repositorys umgesetzt und geprüft
- **Haus**: Betreiber (Medizinischer Dienst oder Rechenzentrum): Infrastruktur, Organisation, Verträge
- **Fachsystem**: führendes System (z. B. Begutachtungssoftware), das NormaCase beauftragt und die Akte führt

**Stand**: *umgesetzt* (Nachweis vorhanden) · *teilweise* (Lücke benannt) · *beim Haus* (außerhalb von NormaCase) · *offen*

**Nachweise** stehen in Backticks: `Klasse.methode` für einen Test, sonst ein Pfad im Repository. Die CI prüft mit
`scripts/check_register.py`, dass jeder Nachweis existiert.

## Quellen

| Kürzel | Quelle | Fassung | Hinweis |
|---|---|---|---|
| DSGVO | Verordnung (EU) 2016/679 | geltende Fassung | Art. 5, 9, 25, 28, 30, 32, 35 |
| SGB I | § 35 Sozialgeheimnis | geltende Fassung | gilt für den Medizinischen Dienst entsprechend (§ 276 Abs. 2 SGB V) |
| SGB X | §§ 67 ff. Schutz der Sozialdaten, § 80 Verarbeitung im Auftrag, § 84 Löschung | geltende Fassung | Sicherheit der Verarbeitung über Art. 32 DSGVO |
| SGB V | § 276 Abs. 2 Zusammenarbeit, Datenverarbeitung des Medizinischen Dienstes | Stand 24.07.2026 (BGBl. 2026 I Nr. 228) | getrennte Speicherung, Löschung nach fünf Jahren |
| SDM | Standard-Datenschutzmodell der Datenschutzkonferenz | Version des Hauses | Gewährleistungsziele |
| TR-03161-2 | BSI TR-03161 Teil 2 Webanwendungen | vor einer Prüfung abgleichen | Prüfbereiche siehe [Checkliste](tr-03161-checkliste.md) |
| TR-03161-3 | BSI TR-03161 Teil 3 Hintergrundsysteme | Version 2.0 vom 09.10.2024 | |

## Register

### Datenminimierung und Speicherbegrenzung

| ID | Quelle | Anforderung (eigene Kurzfassung) | Zuständig | Umsetzung | Nachweis | Stand |
|---|---|---|---|---|---|---|
| DM-01 | DSGVO Art. 5 Abs. 1 c, Art. 25 | Nur so viele Daten wie nötig; datensparsame Voreinstellung | NormaCase | Durchreichen als Standard, Nachweis nur mit Hashes, Versionen und Kennungen (ADR 0003) | `AssessmentApiIntegrationTest.auditTableHasNoColumnsForCaseContent`, `docs/adr/0003-verarbeitung-ohne-vorhaltung.md` | umgesetzt |
| DM-02 | DSGVO Art. 5 Abs. 1 e, SGB X § 84 | Daten löschen, sobald sie nicht mehr gebraucht werden | NormaCase | Fallinhalte gehen bei Quittung, Rückzug und Fristablauf vollständig | `WorkflowIntegrationTest.clearCaseGoesThroughReviewFourEyesApprovalAndIsDeletedAfterAcknowledgement`, `WorkflowIntegrationTest.expiredProcessesAreDeletedCompletely`, `WorkflowIntegrationTest.hostCanWithdrawItsOwnProcessAndEverythingIsDeleted` | umgesetzt |
| DM-03 | SGB V § 276 Abs. 2 | Sozialdaten nach fünf Jahren löschen | Fachsystem | NormaCase hält keine Akte über den Vorgang hinaus; die Frist läuft im Fachsystem | `docs/03-datenschutz-und-datenhaltung.md` | beim Haus |
| DM-04 | DSGVO Art. 5 Abs. 1 b, c | Keine Fallinhalte in Logs, Metriken, Fehlermeldungen | NormaCase | Strukturierte Logs mit technischen Kennungen; Fehlermeldungen nennen Codes, keine Kodes oder Texte | `AssessmentApiIntegrationTest.caseValuesNeverReachTheLog`, `OperationsIntegrationTest.exposesBusinessMetricsWithoutCaseReferences`, `CodingChangesTest.messagesNameTheChangeButNeverTheCode` | umgesetzt |
| DM-05 | DSGVO Art. 25 | Keine Namen in gespeicherten Einstellungen | NormaCase | Abfragen und Ansicht im Konto ohne Namensfelder; Server lehnt sie ab | `QueryIntegrationTest.namesAreNeverStoredAndInvalidDefinitionsAreRejected`, `ViewPreferenceIntegrationTest.onlyKnownDisplaySettingsAreAccepted` | umgesetzt |
| DM-06 | DSGVO Art. 5 Abs. 2, Art. 30 | Für jedes gespeicherte Feld Zweck und Löschregel dokumentieren | NormaCase | Tabelle je Feld in docs/03; Verzeichnis der Verarbeitungstätigkeiten führt das Haus | `docs/03-datenschutz-und-datenhaltung.md` | teilweise |

### Trennung und Zweckbindung

| ID | Quelle | Anforderung (eigene Kurzfassung) | Zuständig | Umsetzung | Nachweis | Stand |
|---|---|---|---|---|---|---|
| TZ-01 | SGB V § 276 Abs. 2 | Identifikationsdaten getrennt von medizinischen Daten speichern | NormaCase, Fachsystem | Anzeigename in eigener Tabelle, nie im Nachweis oder in Metriken; dauerhafte Trennung im Fachsystem | `AssessmentApiIntegrationTest.auditTableHasNoColumnsForCaseContent`, `OperationsIntegrationTest.exposesBusinessMetricsWithoutCaseReferences`, `docs/03-datenschutz-und-datenhaltung.md` | umgesetzt |
| TZ-02 | SDM Nichtverkettung, DSGVO Art. 5 Abs. 1 b | Verarbeitungszwecke technisch trennen | NormaCase | Schema je Modul, Modulgrenzen erzwungen | `SystemIntegrationTest.migrationCreatesOneSchemaPerModule`, `ModularityTest.modulesRespectTheirBoundaries` | umgesetzt |
| TZ-03 | SGB V § 276 Abs. 2, SGB I § 35 | Sozialdaten nur Personen zugänglich, die sie für ihre Aufgabe brauchen | NormaCase, Haus | Rollen je Aktion; ohne Rolle sind Vorgänge nicht unterscheidbar (404); Rollenvergabe beim IdP des Hauses | `WorkflowIntegrationTest.processesAreInvisibleWithoutAWorkbenchRole`, `AssessmentApiIntegrationTest.rolesAreEnforced` | teilweise (fallbezogene Rechte je Team noch nicht) |
| TZ-04 | DSGVO Art. 28, SGB X § 80 | Verarbeitung im Auftrag nur auf Weisung, keine Weitergabe an Dritte | Haus | Betrieb im Haus, keine Cloud-Abhängigkeit, keine Telemetrie (ADR 0007) | `docs/adr/0007-betrieb-im-haus.md` | beim Haus |

### Sicherheit der Verarbeitung (DSGVO Art. 32)

| ID | Quelle | Anforderung (eigene Kurzfassung) | Zuständig | Umsetzung | Nachweis | Stand |
|---|---|---|---|---|---|---|
| SV-01 | DSGVO Art. 32, TR-03161-3 | Authentisierung nach Stand der Technik | NormaCase, Haus | OIDC mit PKCE, Prüfung von Aussteller, Audience, Signatur; Passwortregeln beim IdP | `AuthenticationIntegrationTest.invalidBearerTokenIsRejected`, `AuthenticationIntegrationTest.apiRequiresAuthenticationAndAnswersWithProblemDetails`, `frontend/src/app/auth/pkce.ts` | umgesetzt |
| SV-02 | DSGVO Art. 32, TR-03161-3 | Vier-Augen-Prinzip bei Freigaben | NormaCase | Bestätigende Person darf nicht freigeben | `WorkflowIntegrationTest.clearCaseGoesThroughReviewFourEyesApprovalAndIsDeletedAfterAcknowledgement`, `StatementIntegrationTest.answersAreCheckedWhileWritingAndCompletionLeadsToFourEyesApproval` | umgesetzt |
| SV-03 | DSGVO Art. 32 Abs. 1 b | Integrität: Nachweise unveränderlich, Regelwerke nicht still austauschbar | NormaCase | Nachweis nur anfügend, Laufzeitkonto ohne Änderungsrechte; Release mit Hash, geänderter Inhalt wird nicht geladen | `AssessmentApiIntegrationTest.evidenceIsAppendOnly`, `RuntimeRoleIntegrationTest.mayNotChangeEvidenceOrRegistersOrSchema`, `KnowledgeReleaseImmutabilityTest.refusesToLoadAReleaseWhoseContentChanged` | umgesetzt |
| SV-04 | TR-03161-2 | Eingaben streng prüfen, Dokumente gegen ihren Typ | NormaCase | Strikte JSON-Prüfung, Schema-Grenzen, Typprüfung für PDF und TIFF | `WorkflowIntegrationTest.documentsMustMatchTheirType`, `DocumentIntakeIntegrationTest.rejectsInvalidMetadataAndForgedTiff`, `RuleEngineTest.rejectsUndeclaredFieldsAndWrongTypes` | umgesetzt |
| SV-05 | TR-03161-2 | Sicherheitsheader und keine Fremdquellen im Browser | NormaCase | CSP nur eigene Herkunft und IdP, `frame-ancestors 'none'`, Dokumente in Sandbox; keine Tokens im Browserspeicher | `frontend/nginx.conf.template`, `frontend/src/app/auth/auth.service.ts` | umgesetzt |
| SV-06 | DSGVO Art. 32 Abs. 1 b, TR-03161-3 | Belastbarkeit und Schutz vor Überlast | NormaCase, Haus | Ratenbegrenzung je Konto, Health-Probes, Alarme | `OperationsIntegrationTest.writesAreRateLimitedPerAccountWithRetryAfter`, `SystemIntegrationTest.healthIsUpIncludingDatabase`, `ops/monitoring/alerts.yml` | umgesetzt |
| SV-07 | DSGVO Art. 32 Abs. 1 a | Transportverschlüsselung und Verschlüsselung ruhender Daten | Haus | TLS am Ingress, Netzwerkregeln mit Standard-Verbot; Datenbank- und Backup-Verschlüsselung in der Infrastruktur | `ops/k8s/base/ingress.yaml`, `ops/k8s/base/network-policies.yaml` | teilweise (ruhende Daten beim Haus) |
| SV-08 | DSGVO Art. 32 Abs. 1 d | Wirksamkeit regelmäßig überprüfen | NormaCase, Haus | Tests, CodeQL, Trivy und SBOM bei jedem Pull Request; Penetrationstest und externe Prüfung fehlen | `.github/workflows/ci.yml`, `.github/workflows/security.yml` | teilweise |
| SV-09 | TR-03161-3 | Fehlermeldungen ohne interne Details | NormaCase | Problem Details (RFC 9457) ohne Stacktrace | `SystemIntegrationTest.unknownRoutesAnswerWithProblemDetails` | umgesetzt |

### Transparenz, Nachvollziehbarkeit, menschliche Entscheidung

| ID | Quelle | Anforderung (eigene Kurzfassung) | Zuständig | Umsetzung | Nachweis | Stand |
|---|---|---|---|---|---|---|
| NV-01 | SDM Transparenz, DSGVO Art. 5 Abs. 2 | Jede Bewertung nachvollziehbar und wiederholbar | NormaCase | Entscheidungspfad je Kriterium; gleiche Eingabe, gleiches Release, gleicher Stichtag ergeben dasselbe Ergebnis | `RuleEngineTest.sameInputGivesTheSameDocument`, `AssessmentApiIntegrationTest.verificationConfirmsTheOriginalInputAndDetectsChanges`, `LegacyParityTest.javaEngineReproducesTheReferenceAssessment` | umgesetzt |
| NV-02 | SDM Intervenierbarkeit | Unklares geht an Menschen, nichts wird geraten | NormaCase | Unbekanntes wird nie zu Nein; Widersprüche gehen in die Gegenprüfung | `RuleEngineTest.unknownIsNeverCoercedToNo`, `RuleEngineTest.conflictingEvidenceAlwaysGoesToHumanReview`, `WorkflowIntegrationTest.contradictoryEvidenceGoesToConflictReviewAndCanBeClarified` | umgesetzt |
| NV-03 | Projektgrundsatz (AGENTS.md) | Keine KI und kein Zufall in der Entscheidung | NormaCase | Deterministische Regel-Engine, Hilfen nur als Hinweis ohne Einfluss auf Ergebnisse | `AGENTS.md`, `CodingScopeTest.changesOutsideTheScopeAreNamedInFixedOrder` | umgesetzt |
| NV-04 | DSGVO Art. 35 | Datenschutz-Folgenabschätzung vor dem Einsatz | Haus | NormaCase liefert Systembeschreibung, Datenhaltung und dieses Register als Grundlage | `docs/01-system-design.md`, `docs/03-datenschutz-und-datenhaltung.md` | beim Haus |

## Offene Punkte

- Fallbezogene Rechte je Team oder Zuständigkeit (TZ-03); heute entscheidet die Rolle.
- Penetrationstest, externe Prüfung, Abgleich mit dem Prüfschema des Hauses (SV-08).
- Fassungen von TR-03161 Teil 2 und SDM vor einer Prüfung festschreiben; Paragrafen gegen die dann geltende Fassung prüfen.
- Verzeichnis der Verarbeitungstätigkeiten und Folgenabschätzung gemeinsam mit dem Haus (DM-06, NV-04).
