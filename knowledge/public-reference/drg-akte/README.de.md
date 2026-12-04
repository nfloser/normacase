# Aktenprofil Krankenhausabrechnungsprüfung (DRG) — PUBLIC_REFERENCE

Status: `PUBLIC_REFERENCE`, Review `NEEDS_DOMAIN_REVIEW`.

Das Profil ist **kein Regelwerk**. Es bewertet nichts und entscheidet nichts. Es sagt der Aktensichtung nur, welche
Dokumentklassen bei welchem Prüfgegenstand zuerst gezeigt werden. Die Gutachterin sieht trotzdem die ganze Akte.

## Dokumentklassen

Codes und Bezeichnungen stammen aus der Klinischen Dokumentenklassen-Liste (KDL) des DVMD e. V., Konsolidierte
Dokumentenliste Version 2019 (FHIR-Package `rs/dvmd.kdl.r4.2019`, Version 2019.1.0, CodeSystem
`http://dvmd.de/fhir/CodeSystem/kdl`), abgerufen am 28.11.2026. Die KDL ist auch in der gematik-Spezifikation ISiK
(Dokumentenaustausch) als Dokumenttyp vorgesehen. Übernommen sind nur die Klassen, die in den Vorführfällen vorkommen.

Fachsysteme verwenden zum Teil eigene Bezeichnungen für dieselben Codes (z. B. „Fieberkurve/Tageskurve“ statt
„Pflegekurve“). NormaCase zeigt die Bezeichnung aus der KDL.

## Zuordnung Prüfgegenstand → Dokumentklassen

Die Zuordnung ist ein Entwurf von NormaCase (`NC-DRG-AKTE-ENTWURF-1`). Sie beruht auf der Frage, welche Unterlagen
den jeweiligen Prüfgegenstand am direktesten belegen, und ist **nicht** durch Gutachterinnen, den Medizinischen
Dienst oder eine andere Stelle bestätigt.

| Prüfgegenstand | Zuerst gezeigt |
|---|---|
| Primäre Fehlbelegung | Verordnung von Krankenhausbehandlung, Einsatzprotokoll, Notaufnahmebericht, Aufnahmebogen, Anamnesebogen, Entlassungsbericht intern |
| Sekundäre Fehlbelegung | Pflegekurve, Pflegebericht, Verlegungsbericht intern, Entlassungsbericht intern |
| Kodierprüfung | Entlassungsbericht intern, OP-Bericht, Röntgen- und Sonographiebefund, Laborbefunde |

Offene Fragen für die fachliche Prüfung:

- Welche Unterlagen sichten Gutachterinnen je Prüfgegenstand tatsächlich zuerst?
- Nutzt Anhang 1 der technischen Anlage zur Prüfverfahrensvereinbarung (Benennung angeforderter Unterlagen) dieselben
  Codes wie die KDL?
- Braucht die Kodierprüfung eine feinere Zuordnung je Diagnose- oder Prozedurbereich?

## Ergebnisse je Frage

Auch die Ergebnisse, die der Gutachter je Frage wählt, sind ein Entwurf von NormaCase (`NC-DRG-AKTE-ENTWURF-1`).
Sie geben nur die Form der Stellungnahme vor; was im Einzelfall zutrifft, entscheidet der Gutachter.

| Ergebnis | Beleg aus der Akte | Wählbar |
|---|---|---|
| Angaben des Krankenhauses bestätigt | erforderlich | immer |
| Angaben des Krankenhauses nicht bestätigt | erforderlich | immer |
| Nicht beurteilbar, Unterlagen fehlen | nicht erforderlich | nur wenn für den Prüfgegenstand der Frage Unterlagen fehlen |

Die Bedingung „nur wenn Unterlagen fehlen“ entspricht der Beobachtung, dass eine Antwortoption für fehlende
Unterlagen nicht zu einer vollständigen Akte passen darf. Ob die echte Gutachtenmaske weitere Ergebnisse kennt
(z. B. teilweise bestätigt) und wie sie benannt sind, ist offen.

## Auftragsarten

Das Profil kennt zwei Auftragsarten, ebenfalls als Entwurf (`NC-DRG-AKTE-ENTWURF-1`): Erstauftrag und Folgeauftrag.
Beim Folgeauftrag (`followUp: true`) nennt das Fachsystem den Vorauftrag mit seiner Kennung und seinem Abschlusstag
und kennzeichnet, welche der eingelieferten Unterlagen schon dort vorlagen. Die Aktensichtung zeigt das als Grund am
Dokument und kann auf das Neue seit dem Vorauftrag einschränken; an der Einordnung ändert sich nichts.

Offen für die fachliche Prüfung:

- Welche Arten von Folgeaufträgen gibt es (z. B. mit oder ohne Datenkorrektur), und unterscheidet sich ihre
  Bearbeitung so, dass das Profil sie trennen muss?
- Soll das Ergebnis des Vorauftrags je Frage mitkommen, damit der Gutachter es neben der neuen Frage sieht?

## Prüfumfang

Der Prüfumfang kommt mit dem Auftrag, nicht aus dem Profil: Eine Frage zur Kodierung nennt unter `codingScope`, nach
welchen Bereichen sie fragt (Hauptdiagnose, Nebendiagnosen, Prozeduren). Anlass ist die Beobachtung in der
Sandbox-Vorführung, dass die Begutachtungssoftware erst nach einer Änderung meldet, zur Hauptdiagnose liege keine
Fragestellung vor. NormaCase zeigt den Umfang vorher und fragt vor der ersten Änderung eines nicht beauftragten
Bereichs nach. Offen für die fachliche Prüfung:

- Benennt der Auftrag der Krankenkasse den Prüfumfang je Frage in diesen drei Bereichen, oder feiner (einzelne Kodes,
  Zusatzentgelte, Beatmungsstunden)?
- Wie läuft eine Prüferweiterung ab, und muss NormaCase sie als eigenen Schritt mit Genehmigung abbilden?

## Abgleich mit der Kodierung

Der Prüfgegenstand „Kodierprüfung“ ist mit `coding: true` gekennzeichnet, das Ergebnis „bestätigt“ mit
`agreesWithHospital: true`. Damit meldet NormaCase einen Hinweis, wenn bei der Kodierprüfung „bestätigt“ gewählt, die
Kodierung aber geändert wurde, oder „nicht bestätigt“ ohne Änderung. Es sind Hinweise, keine Sperren: Eine Frage nach
der Hauptdiagnose kann zu Recht bestätigt sein, während eine Nebendiagnose gestrichen wird.
