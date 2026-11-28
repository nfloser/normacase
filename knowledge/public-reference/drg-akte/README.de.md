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
