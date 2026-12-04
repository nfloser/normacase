-- Ansicht der Prüfwerkstatt je Konto: Spalten, Sortierung, Zeilenfärbung, Vorschau, Dichte. Keine Fallinhalte.
-- Ersetzt den Browserspeicher (#281, #402); gelöscht von der Person über „Ansicht zurücksetzen“ oder mit dem Konto.
CREATE TABLE workflow.view_preference (
    owner       text PRIMARY KEY,
    settings    jsonb       NOT NULL,
    updated_at  timestamptz NOT NULL
);
