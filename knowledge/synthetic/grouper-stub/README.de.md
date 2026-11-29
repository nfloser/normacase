# Synthetischer Grouper (Vorführung) — SYNTHETIC

Die Tabelle ist **kein Grouper** und enthält **keine Katalogwerte**. DRG-Kennungen (`SYN-…`), Bezeichnungen,
Relativgewichte und der Basisfallwert sind erfunden. Sie dienen nur dazu, die Vorführfälle und Tests durchzuspielen:
Wie wirkt sich eine Änderung der Kodierung aus, und wie zeigt NormaCase das an?

Ein Eintrag gilt genau für eine Kodierung: Hauptdiagnose, Menge der Nebendiagnosen und Menge der Prozeduren. Steht eine
Kodierung nicht in der Tabelle, meldet NormaCase „nicht gruppierbar“ und schätzt nichts. Es gibt keine Regeln, die aus
einzelnen Kodes eine DRG ableiten.

Die ICD- und OPS-Kodes sind im Format echter Kodes gewählt, damit die Vorführung lesbar ist. Ihre Zuordnung zu einer DRG
hat keine fachliche Bedeutung.

Ein echter Grouper (zertifiziert, mit Lizenz) wird über die Schnittstelle `Grouper` als eigener Adapter angebunden,
sobald Spezifikation und Zugang vorliegen. Diese Tabelle muss dann aus dem ausgelieferten Knowledge-Verzeichnis entfernt
werden; NormaCase lädt höchstens eine Grouper-Tabelle.
